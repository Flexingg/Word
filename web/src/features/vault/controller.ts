/**
 * The web vault: a folder chosen with the File System Access API (`showDirectoryPicker`, Chromium desktop), kept in step with
 * the notes in both directions. One instance per page; `start(uid)` is called by the app shell once signed in.
 *
 * Reconciles on open, when the window gets focus or becomes visible, every few minutes while open, shortly after notes
 * change, and on "Sync now". The directory handle, settings and per-note tracking live in IndexedDB (lib/vault/store.ts).
 * Permission to a stored handle must be re-requested from a user gesture after a reload: until then the state is
 * `permission: 'prompt'` and the settings show "Reconnect folder".
 */
import { createStore } from '../../lib/stores';
import { HandleVaultFs } from '../../lib/vault/fs';
import { VaultDb, DEFAULT_CONFIG, type VaultConfig } from '../../lib/vault/store';
import { exported, runSync, summary } from '../../lib/vault/syncer';
import { FirestoreSource } from './firestoreSource';

type Permission = 'granted' | 'prompt' | 'denied';

interface PermissionHandle {
  queryPermission?(d: { mode: 'readwrite' }): Promise<Permission>;
  requestPermission?(d: { mode: 'readwrite' }): Promise<Permission>;
  isSameEntry?(other: FileSystemHandle): Promise<boolean>;
}

type Picker = (o?: { mode?: 'read' | 'readwrite'; id?: string }) => Promise<FileSystemDirectoryHandle>;
const picker = (): Picker | undefined => (typeof window === 'undefined' ? undefined : (window as unknown as { showDirectoryPicker?: Picker }).showDirectoryPicker?.bind(window));

/** True where live folder sync can work: the File System Access directory picker. */
export const vaultSupported = (): boolean => typeof window !== 'undefined' && 'showDirectoryPicker' in window;

export interface VaultState {
  supported: boolean;
  /** Settings were read from IndexedDB. */
  loaded: boolean;
  configured: boolean;
  permission: Permission;
  syncing: boolean;
  config: VaultConfig;
  /** A problem that stopped the sync altogether (permission, folder gone, ...). */
  error: string;
}

export const vaultStore = createStore<VaultState>({
  supported: vaultSupported(),
  loaded: false,
  configured: false,
  permission: 'prompt',
  syncing: false,
  config: DEFAULT_CONFIG,
  error: '',
});

const PERIODIC_MS = 3 * 60_000;
const FOCUS_MIN_MS = 20_000;
const CHANGE_DEBOUNCE_MS = 10_000;

class VaultController {
  private uid: string | null = null;
  private db: VaultDb | null = null;
  private handle: FileSystemDirectoryHandle | null = null;
  private source: FirestoreSource | null = null;
  private timers: (() => void)[] = [];
  private queue: Promise<unknown> = Promise.resolve();
  private lastRun = 0;
  private changeTimer: ReturnType<typeof setTimeout> | undefined;
  private runId = 0;

  /** Opens the vault of `uid` and starts the background reconciliation. Idempotent. */
  async start(uid: string): Promise<void> {
    if (this.uid === uid) return;
    this.stop();
    this.uid = uid;
    const id = ++this.runId;
    if (!vaultSupported() || typeof indexedDB === 'undefined') {
      vaultStore.set({ loaded: true });
      return;
    }
    try {
      const db = await VaultDb.open(uid);
      if (id !== this.runId) return db.close();
      this.db = db;
      this.handle = (await db.handle()) ?? null;
      const config = await db.config();
      vaultStore.set({ loaded: true, configured: !!this.handle, config, error: '' });
      if (!this.handle) return;
      await this.refreshPermission();
      this.attach();
      if (vaultStore.get().permission === 'granted') void this.sync('open');
    } catch (e) {
      vaultStore.set({ loaded: true, error: `Could not open the folder settings: ${msg(e)}` });
    }
  }

  stop(): void {
    this.runId++;
    for (const t of this.timers) t();
    this.timers = [];
    clearTimeout(this.changeTimer);
    this.source?.close();
    this.source = null;
    this.db?.close();
    this.db = null;
    this.handle = null;
    this.uid = null;
    vaultStore.set({ loaded: false, configured: false, permission: 'prompt', syncing: false, config: DEFAULT_CONFIG, error: '' });
  }

  private attach(): void {
    if (this.timers.length > 0) return;
    const onFocus = () => this.maybeSync('focus');
    const onVisible = () => document.visibilityState === 'visible' && this.maybeSync('focus');
    window.addEventListener('focus', onFocus);
    document.addEventListener('visibilitychange', onVisible);
    const iv = setInterval(() => document.visibilityState === 'visible' && this.maybeSync('timer'), PERIODIC_MS);
    this.timers.push(
      () => window.removeEventListener('focus', onFocus),
      () => document.removeEventListener('visibilitychange', onVisible),
      () => clearInterval(iv),
    );
  }

  private maybeSync(_why: string): void {
    if (Date.now() - this.lastRun < FOCUS_MIN_MS) return;
    void this.sync('background');
  }

  private async refreshPermission(): Promise<Permission> {
    const h = this.handle as (FileSystemDirectoryHandle & PermissionHandle) | null;
    let p: Permission = 'granted';
    if (h?.queryPermission) {
      try {
        p = await h.queryPermission({ mode: 'readwrite' });
      } catch {
        p = 'prompt';
      }
    }
    vaultStore.set({ permission: p });
    return p;
  }

  /** "Choose sync folder": the picker (needs a user gesture), then a first sync. */
  async chooseFolder(): Promise<void> {
    const pick = picker();
    if (!pick || !this.db || !this.uid) return;
    let handle: FileSystemDirectoryHandle;
    try {
      handle = await pick({ mode: 'readwrite', id: 'word-vault' });
    } catch (e) {
      if ((e as DOMException).name === 'AbortError') return;
      vaultStore.set({ error: `Could not open the folder: ${msg(e)}` });
      return;
    }
    const prev = this.handle as (FileSystemDirectoryHandle & PermissionHandle) | null;
    const same = prev?.isSameEntry ? await prev.isSameEntry(handle).catch(() => false) : false;
    // Another folder means another vault: the tracking described the old one.
    if (!same) {
      await this.db.clearVault();
      await this.db.saveAggregates(new Map());
    }
    this.handle = handle;
    await this.db.set('handle', handle);
    const config: VaultConfig = same ? await this.db.config() : { ...DEFAULT_CONFIG };
    config.folderName = handle.name;
    await this.db.set('config', config);
    vaultStore.set({ configured: true, config, error: '' });
    await this.refreshPermission();
    this.attach();
    if (vaultStore.get().permission !== 'granted') {
      const r = await (handle as FileSystemDirectoryHandle & PermissionHandle).requestPermission?.({ mode: 'readwrite' });
      vaultStore.set({ permission: r ?? 'granted' });
    }
    if (vaultStore.get().permission === 'granted') await this.sync('choose');
  }

  /** Asks again for read/write access to the remembered folder (user gesture), then syncs. */
  async reconnect(): Promise<void> {
    const h = this.handle as (FileSystemDirectoryHandle & PermissionHandle) | null;
    if (!h) return;
    let p: Permission = 'granted';
    try {
      p = (await h.requestPermission?.({ mode: 'readwrite' })) ?? 'granted';
    } catch (e) {
      vaultStore.set({ error: `Could not ask for access: ${msg(e)}` });
      return;
    }
    vaultStore.set({ permission: p, error: p === 'granted' ? '' : 'Access to the folder was not granted.' });
    if (p === 'granted') {
      this.attach();
      await this.sync('reconnect');
    }
  }

  syncNow(): Promise<void> {
    return this.sync('now', true);
  }

  async setTwoWay(on: boolean): Promise<void> {
    if (!this.db) return;
    const config = { ...(await this.db.config()), twoWay: on };
    await this.db.set('config', config);
    vaultStore.set({ config });
    if (vaultStore.get().permission === 'granted') void this.sync('mode');
  }

  /** Forgets the folder and the tracking. The files stay where they are. */
  async disconnect(): Promise<void> {
    const uid = this.uid;
    await this.queue.catch(() => undefined);
    await this.db?.clearVault();
    for (const t of this.timers) t();
    this.timers = [];
    this.source?.close();
    this.source = null;
    this.handle = null;
    if (uid && this.uid === uid) vaultStore.set({ configured: false, permission: 'prompt', config: DEFAULT_CONFIG, error: '' });
  }

  /** Serialised: runs never overlap, and requests that arrive meanwhile collapse into one. */
  private pending: Promise<void> | null = null;
  private sync(why: string, force = false): Promise<void> {
    if (why !== 'now' && this.pending && vaultStore.get().syncing) return this.pending;
    const run = this.queue.then(() => this.run(force)).catch(() => undefined);
    this.queue = run;
    this.pending = run;
    return run;
  }

  private async run(force: boolean): Promise<void> {
    const { db, handle, uid } = this;
    if (!db || !handle || !uid) return;
    if ((await this.refreshPermission()) !== 'granted') return;
    vaultStore.set({ syncing: true, error: '' });
    this.lastRun = Date.now();
    try {
      if (!this.source) {
        this.source = new FirestoreSource(uid);
        this.source.onChange(() => this.scheduleChangeSync());
      }
      const config = await db.config();
      const tracks = await db.tracks();
      const aggregates = await db.aggregates();
      const result = await runSync({ fs: new HandleVaultFs(handle), source: this.source, tracks, aggregates, twoWay: config.twoWay, force });
      await db.saveTracks(tracks);
      await db.saveAggregates(aggregates);
      const next: VaultConfig = {
        ...config,
        folderName: handle.name,
        lastSyncMs: Date.now(),
        lastStatus: summary(result),
        lastImported: result.imported,
        lastExported: exported(result),
        lastConflicts: result.conflicts,
        lastErrors: result.errors.length,
        errors: result.errors.slice(0, 5),
      };
      await db.set('config', next);
      if (this.uid === uid) vaultStore.set({ config: next });
    } catch (e) {
      vaultStore.set({ error: msg(e) });
    } finally {
      vaultStore.set({ syncing: false });
    }
  }

  /** A note changed in the app (or by our own import): look at the folder shortly after, once things settle. */
  private scheduleChangeSync(): void {
    if (vaultStore.get().permission !== 'granted' || vaultStore.get().syncing) return;
    clearTimeout(this.changeTimer);
    this.changeTimer = setTimeout(() => {
      if (!vaultStore.get().syncing) void this.sync('change');
    }, CHANGE_DEBOUNCE_MS);
  }
}

const msg = (e: unknown) => (e instanceof Error ? e.message : String(e));

export const vault = new VaultController();
