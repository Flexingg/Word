/**
 * Typed fetchers for the static Bible content (`public/content`, built by `npm run content`).
 *
 * Every file is cached twice: an in-memory LRU and IndexedDB keyed by the content version, so repeat visits and offline
 * reading cost nothing. The version comes from `content/meta.json` (always revalidated; the cached copy is used offline)
 * and is appended to every URL as `?v=` so CDN/browser caches can be immutable.
 *
 *     const ch = await getChapter(43, 3);           // ChapterContent
 *     const strongs = await getLexiconEntry('G25'); // LexiconEntry | null
 *     const ids = await getOccurrences('G25');      // verse ids (decoded)
 */
import { chapterId } from './bible/verseId';
import type {
  AudioManifest,
  Book,
  ChapterContent,
  ChapterXrefs,
  ContentMeta,
  LexiconEntry,
  PlanContent,
  PlanSummary,
  RawToken,
  Token,
} from './contentTypes';

export * from './contentTypes';

// ---- LRU ------------------------------------------------------------------------------------------------------------

export class LruCache<V> {
  private readonly map = new Map<string, V>();
  constructor(private readonly max: number) {}

  get(key: string): V | undefined {
    const v = this.map.get(key);
    if (v === undefined) return undefined;
    this.map.delete(key);
    this.map.set(key, v);
    return v;
  }

  set(key: string, value: V): void {
    this.map.delete(key);
    this.map.set(key, value);
    if (this.map.size > this.max) {
      const oldest = this.map.keys().next().value;
      if (oldest !== undefined) this.map.delete(oldest);
    }
  }

  has(key: string): boolean {
    return this.map.has(key);
  }

  get size(): number {
    return this.map.size;
  }

  clear(): void {
    this.map.clear();
  }
}

// ---- persistent store (IndexedDB) ------------------------------------------------------------------------------------

export interface ContentStore {
  get(key: string): Promise<{ v: string; data: unknown } | undefined>;
  set(key: string, v: string, data: unknown): Promise<void>;
  /** Drops every entry that belongs to another content version. */
  purgeOthers(v: string): Promise<void>;
  /** True when `key` is stored for content version `v` (without deserialising more than needed). */
  has(key: string, v: string): Promise<boolean>;
  /** Drops every stored file (the cached `meta.json` is kept so the app still knows its version offline). */
  clearFiles(): Promise<void>;
}

export function memoryStore(): ContentStore & { entries: Map<string, { v: string; data: unknown }> } {
  const entries = new Map<string, { v: string; data: unknown }>();
  return {
    entries,
    get: async (k) => entries.get(k),
    set: async (k, v, data) => void entries.set(k, { v, data }),
    purgeOthers: async (v) => {
      for (const [k, e] of entries) if (e.v !== v && k !== META_KEY) entries.delete(k);
    },
    has: async (k, v) => entries.get(k)?.v === v,
    clearFiles: async () => {
      for (const k of [...entries.keys()]) if (k !== META_KEY) entries.delete(k);
    },
  };
}

const META_KEY = '__meta__';

function req<T>(r: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error);
  });
}

/** IndexedDB store; every operation swallows failures (private mode, quota) so content still loads from the network. */
export function idbStore(dbName = 'word-content'): ContentStore {
  let dbp: Promise<IDBDatabase | null> | null = null;
  const open = () =>
    (dbp ??= new Promise<IDBDatabase | null>((resolve) => {
      if (typeof indexedDB === 'undefined') return resolve(null);
      try {
        const r = indexedDB.open(dbName, 1);
        r.onupgradeneeded = () => r.result.createObjectStore('files');
        r.onsuccess = () => resolve(r.result);
        r.onerror = () => resolve(null);
        r.onblocked = () => resolve(null);
      } catch {
        resolve(null);
      }
    }));
  return {
    async get(key) {
      try {
        const db = await open();
        if (!db) return undefined;
        return (await req(db.transaction('files').objectStore('files').get(key))) as { v: string; data: unknown } | undefined;
      } catch {
        return undefined;
      }
    },
    async set(key, v, data) {
      try {
        const db = await open();
        if (db) await req(db.transaction('files', 'readwrite').objectStore('files').put({ v, data }, key));
      } catch {
        /* ignore */
      }
    },
    async purgeOthers(v) {
      try {
        const db = await open();
        if (!db) return;
        const store = db.transaction('files', 'readwrite').objectStore('files');
        const cursorReq = store.openCursor();
        await new Promise<void>((resolve, reject) => {
          cursorReq.onsuccess = () => {
            const c = cursorReq.result;
            if (!c) return resolve();
            const e = c.value as { v: string };
            if (e.v !== v && c.key !== META_KEY) c.delete();
            c.continue();
          };
          cursorReq.onerror = () => reject(cursorReq.error);
        });
      } catch {
        /* ignore */
      }
    },
    async has(key, v) {
      return (await this.get(key))?.v === v;
    },
    async clearFiles() {
      try {
        const db = await open();
        if (!db) return;
        const store = db.transaction('files', 'readwrite').objectStore('files');
        const cursorReq = store.openCursor();
        await new Promise<void>((resolve, reject) => {
          cursorReq.onsuccess = () => {
            const c = cursorReq.result;
            if (!c) return resolve();
            if (c.key !== META_KEY) c.delete();
            c.continue();
          };
          cursorReq.onerror = () => reject(cursorReq.error);
        });
      } catch {
        /* ignore */
      }
    },
  };
}

// ---- client ----------------------------------------------------------------------------------------------------------

export class ContentError extends Error {
  constructor(
    readonly path: string,
    readonly status: number,
  ) {
    super(`Content file ${path} failed to load (${status})`);
  }
}

export interface ContentClientOptions {
  /** Where `content/` is served from. Default: the app origin. */
  baseUrl?: string;
  fetch?: typeof fetch;
  store?: ContentStore;
  /** In-memory LRU capacity (files). Default 150. */
  lruSize?: number;
}

export class ContentClient {
  private readonly base: string;
  private readonly doFetch: typeof fetch;
  private readonly store: ContentStore;
  private readonly lru: LruCache<unknown>;
  private readonly inflight = new Map<string, Promise<unknown>>();
  private metaP: Promise<ContentMeta> | null = null;

  constructor(opts: ContentClientOptions = {}) {
    this.base = (opts.baseUrl ?? `${import.meta.env.BASE_URL}content`).replace(/\/$/, '');
    this.doFetch = opts.fetch ?? ((...a) => globalThis.fetch(...a));
    this.store = opts.store ?? idbStore();
    this.lru = new LruCache(opts.lruSize ?? 150);
  }

  /** The content version, revalidating `meta.json` once per page load (falls back to the cached copy offline). */
  meta(): Promise<ContentMeta> {
    return (this.metaP ??= this.loadMeta().catch((e) => {
      this.metaP = null;
      throw e;
    }));
  }

  private async loadMeta(): Promise<ContentMeta> {
    try {
      const res = await this.doFetch(`${this.base}/meta.json`, { cache: 'no-cache' });
      if (!res.ok) throw new ContentError('meta.json', res.status);
      const meta = (await res.json()) as ContentMeta;
      void this.store.set(META_KEY, meta.version, meta);
      void this.store.purgeOthers(meta.version);
      return meta;
    } catch (e) {
      const cached = await this.store.get(META_KEY);
      if (cached) return cached.data as ContentMeta;
      throw e;
    }
  }

  /** URL of a content file with the cache-busting version, e.g. `url('search.db')`. */
  async url(path: string): Promise<string> {
    const { version } = await this.meta();
    return `${this.base}/${path}?v=${version}`;
  }

  /** Fetches (or serves from cache) a JSON file below `content/`. Resolves null on 404 when `optional`. */
  async json<T>(path: string, optional = false): Promise<T | null> {
    const hit = this.lru.get(path);
    if (hit !== undefined) return hit as T;
    const pending = this.inflight.get(path);
    if (pending) return (await pending) as T | null;
    const p = (async () => {
      const { version } = await this.meta();
      const stored = await this.store.get(path);
      if (stored && stored.v === version) {
        this.lru.set(path, stored.data);
        return stored.data as T;
      }
      const res = await this.doFetch(`${this.base}/${path}?v=${version}`);
      if (res.status === 404 && optional) return null;
      if (!res.ok) throw new ContentError(path, res.status);
      const data = (await res.json()) as T;
      this.lru.set(path, data);
      void this.store.set(path, version, data);
      return data;
    })();
    this.inflight.set(path, p);
    try {
      return await p;
    } finally {
      this.inflight.delete(path);
    }
  }

  /** Whether `path` is already stored (in memory or IndexedDB) for the current content version. */
  async has(path: string): Promise<boolean> {
    if (this.lru.has(path)) return true;
    const { version } = await this.meta();
    return this.store.has(path, version);
  }

  /**
   * Downloads `path` into the persistent store without keeping it in the memory LRU (bulk offline download).
   * The request carries `offline=1` so the service worker does not keep a second copy in Cache Storage. Already stored
   * files are skipped. Resolves false when the file does not exist (404) and is `optional`.
   */
  async fetchToStore(path: string, optional = false, signal?: AbortSignal): Promise<boolean> {
    const { version } = await this.meta();
    if (await this.store.has(path, version)) return true;
    const res = await this.doFetch(`${this.base}/${path}?v=${version}&offline=1`, signal ? { signal } : undefined);
    if (res.status === 404 && optional) return false;
    if (!res.ok) throw new ContentError(path, res.status);
    await this.store.set(path, version, await res.json());
    return true;
  }

  /** Forgets every stored content file (memory and IndexedDB); the next read fetches again. */
  async clearStored(): Promise<void> {
    this.lru.clear();
    await this.store.clearFiles();
  }

  async mustJson<T>(path: string): Promise<T> {
    return (await this.json<T>(path)) as T;
  }
}

// ---- helpers for the file layout -------------------------------------------------------------------------------------

/** Lexicon/strongs shard path for a Strong's code: `H430` -> `H/400-499`. */
export function strongsShard(strongs: string, shardSize = 100): { lang: 'H' | 'G'; shard: string; code: string } | null {
  const m = /^([GH])0*(\d+)[a-z]?$/i.exec(strongs.trim());
  if (!m) return null;
  const lang = (m[1] ?? '').toUpperCase() as 'H' | 'G';
  const n = Number(m[2]);
  const lo = Math.floor(n / shardSize) * shardSize;
  return { lang, shard: `${lo}-${lo + shardSize - 1}`, code: `${lang}${n}` };
}

/** Undoes the exporter's delta encoding: `[a, +b, +c]` -> `[a, a+b, a+b+c]`. */
export function decodeDeltas(deltas: readonly number[]): number[] {
  const out: number[] = [];
  let acc = 0;
  for (const d of deltas) out.push((acc += d));
  return out;
}

export function parseToken(raw: RawToken): Token {
  if (typeof raw === 'string') return { kind: 'text', text: raw, supplied: false };
  if (raw.length === 1) return { kind: 'break', flags: raw[0] };
  const t: Token = { kind: 'text', text: raw[0], supplied: raw.length > 2 && Boolean(raw[2]) };
  if (raw[1]) t.strongs = raw[1];
  return t;
}

export function parseTokens(raw: readonly RawToken[]): Token[] {
  return raw.map(parseToken);
}

/** Plain verse text from compact tokens (each break counts as one space), equal to `verses.text` in bible.db. */
export function plainText(raw: readonly RawToken[]): string {
  let s = '';
  for (const t of raw) s += typeof t === 'string' ? t : t.length === 1 ? ' ' : t[0];
  return s;
}

/** Verse start time lookup: the 1-based verse being read at `positionMs` (null before verse 1 starts). */
export function verseAt(starts: readonly number[], positionMs: number): number | null {
  if (starts.length === 0 || positionMs < (starts[0] ?? 0)) return null;
  let lo = 0;
  let hi = starts.length - 1;
  while (lo < hi) {
    const mid = (lo + hi + 1) >>> 1;
    if ((starts[mid] ?? 0) <= positionMs) lo = mid;
    else hi = mid - 1;
  }
  return lo + 1;
}

/** Start time in ms of 1-based `verse`, or null when out of range. */
export function startOfVerse(starts: readonly number[], verse: number): number | null {
  return starts[verse - 1] ?? null;
}

// ---- default client and typed fetchers --------------------------------------------------------------------------------

export const content = new ContentClient();

export const getMeta = () => content.meta();
export const getBooksJson = () => content.mustJson<Book[]>('books.json');
export const getChapter = (book: number, chapter: number) => content.mustJson<ChapterContent>(`chapters/${book}/${chapter}.json`);

/** Cross references of a chapter; `{}` for chapters without any. */
export async function getChapterXrefs(book: number, chapter: number): Promise<ChapterXrefs> {
  return (await content.json<ChapterXrefs>(`xrefs/${book}/${chapter}.json`, true)) ?? {};
}

type LexShard = Record<string, Omit<LexiconEntry, 'strongs'>>;

/** One lexicon entry (loads its 100-number shard). Null for unknown codes. */
export async function getLexiconEntry(strongs: string): Promise<LexiconEntry | null> {
  const s = strongsShard(strongs);
  if (!s) return null;
  const shard = await content.json<LexShard>(`lexicon/${s.lang}/${s.shard}.json`, true);
  const e = shard?.[s.code];
  return e ? { strongs: s.code, ...e } : null;
}

/** Verse ids (ascending) of every verse tagged with the code: the reverse concordance. */
export async function getOccurrences(strongs: string): Promise<number[]> {
  const s = strongsShard(strongs);
  if (!s) return [];
  const shard = await content.json<Record<string, number[]>>(`strongs/${s.lang}/${s.shard}.json`, true);
  return decodeDeltas(shard?.[s.code] ?? []);
}

export const getPlanIndex = () => content.mustJson<PlanSummary[]>('plans/index.json');
export const getPlan = (id: string) => content.mustJson<PlanContent>(`plans/${id}.json`);

export const getAudioManifest = () => content.mustJson<AudioManifest>('audio/manifest.json');

export interface ChapterAudio {
  /** Candidate URLs, preferred format first (opus, then mp3). */
  urls: string[];
  /** Seconds. */
  duration: number;
  bytes: number;
}

/** Audio for a chapter, or null when there is none (Galatians is not recorded yet). */
export async function getChapterAudio(book: number, chapter: number): Promise<ChapterAudio | null> {
  const m = await getAudioManifest();
  const e = m.chapters[String(chapterId(book, chapter))];
  if (!e) return null;
  return { urls: m.ext.map((x) => `${m.baseUrl.replace(/\/$/, '')}/${e.file}.${x}`), duration: e.d, bytes: e.b };
}

/** Start time (ms) of each verse in the chapter's audio (index 0 = verse 1); null when the chapter has no timings. */
export const getVerseTimings = (book: number, chapter: number) =>
  content.json<number[]>(`audio/timings/${book}/${chapter}.json`, true);

/** Versioned URL of `search.db` for sqlite-wasm. */
export const getSearchDbUrl = () => content.url('search.db');

/** Warm the caches for the chapters around the one being read. */
export function prefetchChapters(refs: { book: number; chapter: number }[]): void {
  for (const r of refs) void getChapter(r.book, r.chapter).catch(() => undefined);
}
