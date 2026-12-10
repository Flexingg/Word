/**
 * IndexedDB for the vault, one database per signed-in user: the directory handle, the settings and last status, the hash of
 * every aggregate file, and the per-note tracking (export path, rendered hash, file mark) keyed by note id. The tracking lives
 * only here: Firestore note documents reject extra fields, and a per-device folder is per-device state anyway.
 */
import type { NoteTrack } from './syncer';

export interface VaultConfig {
  folderName: string;
  /** Two-way sync (default) or one-way export. */
  twoWay: boolean;
  lastSyncMs: number;
  lastStatus: string;
  lastImported: number;
  lastExported: number;
  lastConflicts: number;
  lastErrors: number;
  /** The messages of the last run's problems (at most a handful). */
  errors: string[];
}

export const DEFAULT_CONFIG: VaultConfig = {
  folderName: '',
  twoWay: true,
  lastSyncMs: 0,
  lastStatus: '',
  lastImported: 0,
  lastExported: 0,
  lastConflicts: 0,
  lastErrors: 0,
  errors: [],
};

const KV = 'kv';
const TRACKS = 'tracks';

const wrap = <T>(r: IDBRequest<T>): Promise<T> => new Promise((res, rej) => {
  r.onsuccess = () => res(r.result);
  r.onerror = () => rej(r.error);
});
const done = (tx: IDBTransaction): Promise<void> => new Promise((res, rej) => {
  tx.oncomplete = () => res();
  tx.onerror = () => rej(tx.error);
  tx.onabort = () => rej(tx.error ?? new Error('IndexedDB transaction aborted'));
});

export class VaultDb {
  private constructor(private readonly db: IDBDatabase) {}

  static async open(uid: string): Promise<VaultDb> {
    const req = indexedDB.open(`word-vault-${uid}`, 1);
    req.onupgradeneeded = () => {
      req.result.createObjectStore(KV);
      req.result.createObjectStore(TRACKS, { keyPath: 'id' });
    };
    return new VaultDb(await wrap(req));
  }

  close(): void {
    this.db.close();
  }

  async get<T>(key: string): Promise<T | undefined> {
    return (await wrap(this.db.transaction(KV).objectStore(KV).get(key))) as T | undefined;
  }

  async set(key: string, value: unknown): Promise<void> {
    const tx = this.db.transaction(KV, 'readwrite');
    tx.objectStore(KV).put(value, key);
    await done(tx);
  }

  async del(key: string): Promise<void> {
    const tx = this.db.transaction(KV, 'readwrite');
    tx.objectStore(KV).delete(key);
    await done(tx);
  }

  async handle(): Promise<FileSystemDirectoryHandle | undefined> {
    return this.get<FileSystemDirectoryHandle>('handle');
  }

  async config(): Promise<VaultConfig> {
    return { ...DEFAULT_CONFIG, ...((await this.get<Partial<VaultConfig>>('config')) ?? {}) };
  }

  async aggregates(): Promise<Map<string, string>> {
    return new Map(Object.entries((await this.get<Record<string, string>>('aggregates')) ?? {}));
  }

  async saveAggregates(m: Map<string, string>): Promise<void> {
    await this.set('aggregates', Object.fromEntries(m));
  }

  async tracks(): Promise<Map<string, NoteTrack>> {
    const rows = (await wrap(this.db.transaction(TRACKS).objectStore(TRACKS).getAll())) as (NoteTrack & { id: string })[];
    return new Map(rows.map(({ id, ...t }) => [id, t]));
  }

  async saveTracks(m: Map<string, NoteTrack>): Promise<void> {
    const tx = this.db.transaction(TRACKS, 'readwrite');
    const st = tx.objectStore(TRACKS);
    st.clear();
    for (const [id, t] of m) st.put({ id, ...t });
    await done(tx);
  }

  /** Forgets the folder and everything tracked about it. */
  async clearVault(): Promise<void> {
    const tx = this.db.transaction([KV, TRACKS], 'readwrite');
    tx.objectStore(KV).clear();
    tx.objectStore(TRACKS).clear();
    await done(tx);
  }
}
