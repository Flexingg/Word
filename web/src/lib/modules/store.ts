/**
 * Device-local storage of imported modules in IndexedDB (`word-modules-v1`). Port of Android `ModuleDb.kt` /
 * `ModuleRepository.kt`: the registry is the `modules` store, a module's verse entries live in `entries` (indexed by
 * `[moduleId, gen, start]`, queried with the same `start BETWEEN verse - maxSpan AND verse AND end >= verse`
 * scan as Android), a book's sections in `sections`, and the kept original file in `sources` so the library can be
 * exported again. Nothing here talks to Firestore: modules stay on this device.
 */
import { splitLargeSection } from './sections';
import type { BookSection, ModuleEntry, ModuleInfo, ModuleMeta, ModuleSink } from './types';
import { ImportException, utf8Bytes } from './types';

const DB_NAME = 'word-modules-v1';
const DB_VERSION = 1;
const CHUNK = 3000;

interface EntryRow {
  moduleId: string;
  gen: number;
  start: number;
  end: number;
  text: string;
}
interface SectionRow {
  moduleId: string;
  gen: number;
  idx: number;
  level: number;
  title: string;
  text: string;
}
export interface SourceRow {
  id: string;
  /** File name inside the exported library zip (`<id>.<ext>`). */
  file: string;
  /** The name the file had when it was imported. */
  name: string;
  data: Blob;
}

let dbPromise: Promise<IDBDatabase> | null = null;

export function openModulesDb(): Promise<IDBDatabase> {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise<IDBDatabase>((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      db.createObjectStore('modules', { keyPath: 'id' });
      const entries = db.createObjectStore('entries', { autoIncrement: true });
      entries.createIndex('byStart', ['moduleId', 'gen', 'start']);
      db.createObjectStore('sections', { keyPath: ['moduleId', 'gen', 'idx'] });
      db.createObjectStore('sources', { keyPath: 'id' });
    };
    req.onsuccess = () => {
      const db = req.result;
      db.onversionchange = () => {
        db.close();
        dbPromise = null;
      };
      resolve(db);
    };
    req.onerror = () => reject(req.error ?? new Error('Could not open the module database'));
    req.onblocked = () => reject(new Error('The module database is blocked by another tab'));
  }).catch((e: unknown) => {
    dbPromise = null;
    throw e;
  });
  return dbPromise;
}

/** Closes the cached connection and forgets it (tests, and `deleteAll`). */
export async function resetModulesDb(): Promise<void> {
  if (!dbPromise) return;
  const db = await dbPromise.catch(() => null);
  db?.close();
  dbPromise = null;
}

const done = (tx: IDBTransaction): Promise<void> =>
  new Promise((resolve, reject) => {
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('IndexedDB transaction failed'));
    tx.onabort = () => reject(tx.error ?? new Error('IndexedDB transaction aborted'));
  });

const request = <T>(r: IDBRequest<T>): Promise<T> =>
  new Promise((resolve, reject) => {
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error ?? new Error('IndexedDB request failed'));
  });

const TYPE_ORDER = { BIBLE: 0, COMMENTARY: 1, BOOK: 2 } as const;
export const sortModules = (list: ModuleInfo[]): ModuleInfo[] =>
  [...list].sort((a, b) => TYPE_ORDER[a.type] - TYPE_ORDER[b.type] || a.name.toLowerCase().localeCompare(b.name.toLowerCase()));

/** Installed modules, by type then name. */
export async function listModules(): Promise<ModuleInfo[]> {
  const db = await openModulesDb();
  const tx = db.transaction('modules', 'readonly');
  return sortModules(await request(tx.objectStore('modules').getAll() as IDBRequest<ModuleInfo[]>));
}

export async function getModule(id: string): Promise<ModuleInfo | undefined> {
  const db = await openModulesDb();
  return request(db.transaction('modules', 'readonly').objectStore('modules').get(id) as IDBRequest<ModuleInfo | undefined>);
}

function utf8Length(s: string): number {
  let n = 0;
  for (let i = 0; i < s.length; i++) {
    const c = s.charCodeAt(i);
    if (c < 0x80) n += 1;
    else if (c < 0x800) n += 2;
    else if (c >= 0xd800 && c <= 0xdbff) {
      n += 4;
      i++;
    } else n += 3;
  }
  return n;
}

async function sha256Hex(parts: string[]): Promise<string> {
  const chunks = parts.map(utf8Bytes);
  const out = new Uint8Array(chunks.reduce((n, c) => n + c.length, 0));
  let o = 0;
  for (const c of chunks) {
    out.set(c, o);
    o += c.length;
  }
  return Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', out)), (x) => x.toString(16).padStart(2, '0')).join('');
}

/** Collects an import in memory (a Bible is ~5 MB of text), then `install` writes it in chunked transactions. */
export class ModuleWriter implements ModuleSink {
  meta: ModuleMeta | null = null;
  readonly entries: ModuleEntry[] = [];
  readonly sections: { level: number; title: string; text: string }[] = [];
  maxSpan = 0;
  private bytes = 0;
  private hashParts: string[] = [];

  begin(meta: ModuleMeta): void {
    this.meta = meta;
  }

  entry(start: number, end: number, text: string): void {
    if (!this.meta) throw new Error('begin() first');
    this.entries.push({ start, end, text });
    this.maxSpan = Math.max(this.maxSpan, end - start);
    this.bytes += utf8Length(text);
  }

  section(level: number, title: string, text: string): void {
    if (!this.meta) throw new Error('begin() first');
    for (const [partTitle, chunk] of splitLargeSection(title, text)) {
      this.sections.push({ level: Math.max(level, 1), title: partTitle, text: chunk });
      this.hashParts.push(partTitle, '\n', chunk, '\n');
      this.bytes += utf8Length(partTitle) + utf8Length(chunk);
    }
  }

  get entryCount(): number {
    return this.entries.length + this.sections.length;
  }

  /** The registry entry for what was collected (Android `ModuleWriter.finish`). */
  async finish(sourceFile: string, sourceName: string, importedAt: number): Promise<ModuleInfo> {
    const m = this.meta;
    if (!m) throw new ImportException('Nothing was imported.');
    if (this.entryCount === 0) throw new ImportException('No text found in this file.');
    const contentHash = m.contentHash || (this.sections.length > 0 ? await sha256Hex(this.hashParts) : '');
    return {
      id: m.id,
      name: m.name,
      type: m.type,
      language: m.language,
      about: m.about,
      versification: m.versification,
      format: m.format,
      sizeBytes: this.bytes,
      entryCount: this.entryCount,
      importedAt,
      sourceFile,
      sourceName,
      author: m.author,
      contentHash,
      maxSpan: this.maxSpan,
      gen: Date.now() * 1000 + Math.floor(Math.random() * 1000),
    };
  }
}

async function deleteGen(db: IDBDatabase, id: string, gen: number): Promise<void> {
  const tx = db.transaction(['entries', 'sections'], 'readwrite');
  const entries = tx.objectStore('entries');
  const range = IDBKeyRange.bound([id, gen, -Infinity], [id, gen, Infinity]);
  const cursor = entries.index('byStart').openKeyCursor(range);
  cursor.onsuccess = () => {
    const c = cursor.result;
    if (!c) return;
    entries.delete(c.primaryKey);
    c.continue();
  };
  tx.objectStore('sections').delete(IDBKeyRange.bound([id, gen, -Infinity], [id, gen, Infinity]));
  await done(tx);
}

/**
 * Writes a collected import. A re-import of the same id writes a new generation first and drops the old one only
 * after the registry points at the new one, so a failed import never damages an installed module.
 * `fraction` reports 0..1 over the write.
 */
export async function installModule(
  writer: ModuleWriter,
  source: { name: string; data: Uint8Array },
  fraction: (f: number) => void = () => {},
): Promise<ModuleInfo> {
  const ext = (source.name.includes('.') ? source.name.slice(source.name.lastIndexOf('.') + 1) : 'bin').toLowerCase().replace(/[^a-z0-9]/g, '') || 'bin';
  const m = writer.meta;
  if (!m) throw new ImportException('Nothing was imported.');
  const info = await writer.finish(`${m.id}.${ext}`, source.name, Date.now());
  const db = await openModulesDb();
  const total = writer.entries.length + writer.sections.length;
  let written = 0;
  try {
    for (let i = 0; i < writer.entries.length; i += CHUNK) {
      const tx = db.transaction('entries', 'readwrite');
      const store = tx.objectStore('entries');
      for (const e of writer.entries.slice(i, i + CHUNK)) store.add({ moduleId: m.id, gen: info.gen, start: e.start, end: e.end, text: e.text } satisfies EntryRow);
      await done(tx);
      written += Math.min(CHUNK, writer.entries.length - i);
      fraction(written / total);
    }
    for (let i = 0; i < writer.sections.length; i += CHUNK) {
      const tx = db.transaction('sections', 'readwrite');
      const store = tx.objectStore('sections');
      writer.sections.slice(i, i + CHUNK).forEach((s, k) => store.put({ moduleId: m.id, gen: info.gen, idx: i + k, ...s } satisfies SectionRow));
      await done(tx);
      written += Math.min(CHUNK, writer.sections.length - i);
      fraction(written / total);
    }
    const tx = db.transaction(['modules', 'sources'], 'readwrite');
    const old = await request(tx.objectStore('modules').get(m.id) as IDBRequest<ModuleInfo | undefined>);
    tx.objectStore('modules').put(info);
    tx.objectStore('sources').put({ id: m.id, file: info.sourceFile, name: source.name, data: new Blob([source.data as BlobPart]) } satisfies SourceRow);
    await done(tx);
    if (old) await deleteGen(db, m.id, old.gen).catch(() => {});
  } catch (e) {
    await deleteGen(db, m.id, info.gen).catch(() => {});
    throw e;
  }
  return info;
}

export async function deleteModule(id: string): Promise<void> {
  const db = await openModulesDb();
  const info = await getModule(id);
  if (!info) return;
  const tx = db.transaction(['modules', 'sources'], 'readwrite');
  tx.objectStore('modules').delete(id);
  tx.objectStore('sources').delete(id);
  await done(tx);
  await deleteGen(db, id, info.gen);
}

/** Every kept original with its registry entry, for the library export. */
export async function listSources(): Promise<{ info: ModuleInfo; source: SourceRow }[]> {
  const db = await openModulesDb();
  const tx = db.transaction(['modules', 'sources'], 'readonly');
  const infos = await request(tx.objectStore('modules').getAll() as IDBRequest<ModuleInfo[]>);
  const out: { info: ModuleInfo; source: SourceRow }[] = [];
  for (const info of sortModules(infos)) {
    const source = await request(tx.objectStore('sources').get(info.id) as IDBRequest<SourceRow | undefined>);
    if (source) out.push({ info, source });
  }
  return out;
}

// ---- reading -------------------------------------------------------------------------------------------------------

/** Entries whose range contains `verse`, widest range last. A verse number of 0 asks for the chapter intro. */
export async function covering(info: Pick<ModuleInfo, 'id' | 'gen' | 'maxSpan'>, verse: number): Promise<ModuleEntry[]> {
  const db = await openModulesDb();
  const range = IDBKeyRange.bound([info.id, info.gen, verse - info.maxSpan], [info.id, info.gen, verse]);
  const rows = await request(db.transaction('entries', 'readonly').objectStore('entries').index('byStart').getAll(range) as IDBRequest<EntryRow[]>);
  return rows
    .filter((r) => r.end >= verse)
    .sort((a, b) => b.start - a.start || a.end - b.end)
    .map((r) => ({ start: r.start, end: r.end, text: r.text }));
}

/** The text covering `verse` (the narrowest entry), or undefined. */
export async function textFor(info: Pick<ModuleInfo, 'id' | 'gen' | 'maxSpan'>, verse: number): Promise<string | undefined> {
  const hits = await covering(info, verse);
  let best: ModuleEntry | undefined;
  for (const h of hits) if (!best || h.end - h.start < best.end - best.start) best = h;
  return best?.text;
}

/** The table of contents of a book: every section without its text. */
export async function tableOfContents(info: Pick<ModuleInfo, 'id' | 'gen'>): Promise<Omit<BookSection, 'text'>[]> {
  const db = await openModulesDb();
  const rows = await request(
    db.transaction('sections', 'readonly').objectStore('sections').getAll(IDBKeyRange.bound([info.id, info.gen, -Infinity], [info.id, info.gen, Infinity])) as IDBRequest<SectionRow[]>,
  );
  return rows.map((r) => ({ index: r.idx, level: r.level, title: r.title }));
}

export async function getSection(info: Pick<ModuleInfo, 'id' | 'gen'>, index: number): Promise<BookSection | undefined> {
  const db = await openModulesDb();
  const r = await request(db.transaction('sections', 'readonly').objectStore('sections').get([info.id, info.gen, index]) as IDBRequest<SectionRow | undefined>);
  return r && { index: r.idx, level: r.level, title: r.title, text: r.text };
}
