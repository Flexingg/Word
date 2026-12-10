/**
 * "Download the whole Bible for offline use": fetches every file listed in `content/files.json` into the persistent
 * content store (IndexedDB) with limited concurrency, retries, progress and cancel, plus the search index (OPFS, owned by
 * the search worker). Resumable: files already stored for the current content version are skipped. When the user opted in
 * and the content version changes, `autoUpdate()` downloads the new version in the background.
 */
import { createStore, useStore, type Store } from '../stores/createStore';

export interface OfflineFile {
  p: string;
  b: number;
}
export interface OfflineList {
  version: string;
  count: number;
  bytes: number;
  searchDbBytes: number;
  files: OfflineFile[];
}

export type OfflinePhase = 'idle' | 'downloading' | 'done' | 'stale' | 'error';

export interface OfflineState {
  phase: OfflinePhase;
  /** True while an update of an already downloaded copy runs (UI wording only). */
  updating: boolean;
  version: string;
  doneFiles: number;
  totalFiles: number;
  doneBytes: number;
  totalBytes: number;
  /** Search index step: 'idle' | 'working' | 'done'. */
  search: 'idle' | 'working' | 'done';
  error: string;
  completedAt: number;
  /** Bytes the browser reports using / allowing for this origin (0 when unknown). */
  usage: number;
  quota: number;
  persisted: boolean;
}

export interface ContentLike {
  meta(): Promise<{ version: string }>;
  json<T>(path: string, optional?: boolean): Promise<T | null>;
  fetchToStore(path: string, optional?: boolean, signal?: AbortSignal): Promise<boolean>;
  clearStored(): Promise<void>;
}

export interface KeyValue {
  getItem(k: string): string | null;
  setItem(k: string, v: string): void;
  removeItem(k: string): void;
}

export interface OfflineDeps {
  content: ContentLike;
  /** Downloads and caches the search index (resolves when it is stored). */
  prepareSearch?: () => Promise<void>;
  /** Removes the search index copy and other caches outside the content store (best effort). */
  clearExtras?: () => Promise<void>;
  storage?: KeyValue;
  isOnline?: () => boolean;
  sleep?: (ms: number) => Promise<void>;
  now?: () => number;
  /** Parallel downloads. Default 6. */
  concurrency?: number;
  /** Attempts per file. Default 4 (backoff 400 ms, 800 ms, 1.6 s). */
  attempts?: number;
  /** Persistence/quota calls (navigator.storage). */
  requestStorage?: () => Promise<{ persisted: boolean; usage: number; quota: number }>;
}

const KEY = 'word.offline.v1';
export const LIST_PATH = 'files.json';

interface Saved {
  optedIn: boolean;
  version: string;
  completedAt: number;
}

const idle = (): OfflineState => ({
  phase: 'idle',
  updating: false,
  version: '',
  doneFiles: 0,
  totalFiles: 0,
  doneBytes: 0,
  totalBytes: 0,
  search: 'idle',
  error: '',
  completedAt: 0,
  usage: 0,
  quota: 0,
  persisted: false,
});

class Aborted extends Error {}

export class OfflineManager {
  readonly state: Store<OfflineState> = createStore<OfflineState>(idle());
  private run: Promise<void> | null = null;
  private ctl: AbortController | null = null;
  private readonly d: Required<Pick<OfflineDeps, 'concurrency' | 'attempts'>> & OfflineDeps;

  constructor(deps: OfflineDeps) {
    this.d = { concurrency: 6, attempts: 4, ...deps };
  }

  private load(): Saved {
    try {
      const raw = this.d.storage?.getItem(KEY);
      if (raw) return { optedIn: false, version: '', completedAt: 0, ...(JSON.parse(raw) as Partial<Saved>) };
    } catch {
      /* ignore */
    }
    return { optedIn: false, version: '', completedAt: 0 };
  }

  private save(s: Saved): void {
    try {
      this.d.storage?.setItem(KEY, JSON.stringify(s));
    } catch {
      /* ignore */
    }
  }

  /** True when the user opted in on this device. */
  get optedIn(): boolean {
    return this.load().optedIn;
  }

  /** Reads the saved choice and the content version and sets the state; returns whether an update is needed. */
  async init(): Promise<boolean> {
    if (this.run) return false;
    const saved = this.load();
    if (!saved.optedIn || !saved.version) return false;
    let version = saved.version;
    try {
      version = (await this.d.content.meta()).version;
    } catch {
      /* offline without a cached meta: assume unchanged */
    }
    if (version === saved.version) {
      this.state.set({ ...idle(), phase: 'done', version, completedAt: saved.completedAt });
      return false;
    }
    this.state.set({ ...idle(), phase: 'stale', updating: true, version: saved.version, completedAt: saved.completedAt });
    return true;
  }

  /** On app start: when the user opted in and a new content version exists, download it (online only). */
  async autoUpdate(): Promise<void> {
    const needs = await this.init();
    if (needs && (this.d.isOnline?.() ?? true)) await this.start();
  }

  start(): Promise<void> {
    if (this.run) return this.run;
    const run = this.download().finally(() => {
      if (this.run === run) this.run = null;
      this.ctl = null;
    });
    this.run = run;
    return run;
  }

  cancel(): void {
    this.ctl?.abort();
  }

  /** Forgets the downloaded copy (and the opt-in). Reading still works online; the cache refills as you read. */
  async remove(): Promise<void> {
    this.cancel();
    await this.run?.catch(() => undefined);
    await this.d.content.clearStored();
    await this.d.clearExtras?.().catch(() => undefined);
    try {
      this.d.storage?.removeItem(KEY);
    } catch {
      /* ignore */
    }
    this.state.set(idle());
  }

  private async download(): Promise<void> {
    const d = this.d;
    const ctl = (this.ctl = new AbortController());
    const sleep = d.sleep ?? ((ms: number) => new Promise<void>((r) => setTimeout(r, ms)));
    const saved = this.load();
    const had = saved.optedIn && Boolean(saved.version);
    const prev = this.state.get();
    this.save({ ...saved, optedIn: true });
    this.state.set({ ...idle(), phase: 'downloading', updating: had, version: prev.version, completedAt: prev.completedAt });
    try {
      const store = await d.requestStorage?.().catch(() => undefined);
      if (store) this.state.set(store);
      const { version } = await d.content.meta();
      const list = await d.content.json<OfflineList>(LIST_PATH, true);
      if (!list || !Array.isArray(list.files)) throw new Error('This version of the app has no offline file list yet.');
      const files = list.files;
      const totalBytes = files.reduce((n, f) => n + f.b, 0);
      this.state.set({ version, totalFiles: files.length + 1, totalBytes: totalBytes + list.searchDbBytes });

      let next = 0;
      let failed = 0;
      let firstError = '';
      const worker = async () => {
        for (;;) {
          if (ctl.signal.aborted) throw new Aborted();
          const f = files[next++];
          if (!f) return;
          try {
            await this.fetchWithRetry(f.p, ctl.signal, sleep);
            this.state.set((s) => ({ doneFiles: s.doneFiles + 1, doneBytes: s.doneBytes + f.b }));
          } catch (e) {
            if (ctl.signal.aborted) throw new Aborted();
            failed++;
            firstError ||= e instanceof Error ? e.message : String(e);
          }
        }
      };
      await Promise.all(Array.from({ length: Math.min(d.concurrency, files.length) }, worker));
      if (ctl.signal.aborted) throw new Aborted();
      if (failed) throw new Error(`${failed} file${failed === 1 ? '' : 's'} could not be downloaded (${firstError})`);

      if (d.prepareSearch) {
        this.state.set({ search: 'working' });
        await Promise.race([
          d.prepareSearch(),
          new Promise<never>((_, rej) => ctl.signal.addEventListener('abort', () => rej(new Aborted()))),
        ]);
      }
      this.state.set((s) => ({ search: 'done', doneFiles: s.totalFiles, doneBytes: s.totalBytes }));

      const completedAt = (d.now ?? Date.now)();
      this.save({ optedIn: true, version, completedAt });
      this.state.set({ phase: 'done', updating: false, completedAt, error: '' });
      const est = await d.requestStorage?.().catch(() => undefined);
      if (est) this.state.set(est);
    } catch (e) {
      if (e instanceof Aborted || ctl.signal.aborted) {
        // Cancelled: keep the opt-in only when a complete copy of an older version exists.
        this.save({ ...saved, optedIn: had });
        this.state.set(had ? { phase: 'stale', error: '' } : { ...idle() });
        return;
      }
      this.state.set({ phase: 'error', error: e instanceof Error ? e.message : String(e) });
    }
  }

  private async fetchWithRetry(path: string, signal: AbortSignal, sleep: (ms: number) => Promise<void>): Promise<void> {
    let last: unknown;
    for (let i = 0; i < this.d.attempts; i++) {
      if (signal.aborted) throw new Aborted();
      try {
        await this.d.content.fetchToStore(path, true, signal);
        return;
      } catch (e) {
        last = e;
        if (signal.aborted) throw new Aborted();
        if (i < this.d.attempts - 1) await sleep(400 * 2 ** i);
      }
    }
    throw last;
  }
}

export const useOfflineState = (m: OfflineManager) => useStore(m.state, (s) => s);
