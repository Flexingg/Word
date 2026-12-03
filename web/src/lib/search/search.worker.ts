/// <reference lib="webworker" />
/**
 * Web Worker that owns search.db (sqlite-wasm, in memory). Responsibilities: get the database bytes (cache first:
 * OPFS, else Cache Storage; download with progress otherwise), open them, answer queries. The UI thread never blocks.
 */
import sqlite3InitModule, { type Database } from '@sqlite.org/sqlite-wasm';
import wasmUrl from '@sqlite.org/sqlite-wasm/sqlite3.wasm?url';
import type { Envelope, Request } from './protocol';
import { searchLexicon, searchVerses, verseTexts, type SqlRunner } from './sql';

const ctx = self as unknown as DedicatedWorkerGlobalScope;
const FILE_PREFIX = 'word-search-';
const CACHE_NAME = 'word-search-db';

let db: Database | null = null;
let initPromise: Promise<{ fromCache: boolean }> | null = null;

const runner: SqlRunner = {
  all: (sql, bind) => (db!.exec({ sql, bind: bind as never, rowMode: 'object', returnValue: 'resultRows' }) as Record<string, unknown>[]),
};

function progress(phase: 'downloading' | 'loading', loaded: number, total: number) {
  ctx.postMessage({ progress: { phase, loaded, total } } satisfies Envelope);
}

// ---- byte cache -----------------------------------------------------------------------------------------------------

async function opfsRoot(): Promise<FileSystemDirectoryHandle | null> {
  try {
    return (await navigator.storage?.getDirectory?.()) ?? null;
  } catch {
    return null;
  }
}

async function readOpfs(version: string): Promise<Uint8Array | null> {
  const root = await opfsRoot();
  if (!root) return null;
  try {
    // The `.ok` marker holds the byte length and is written last, so a half written file is never trusted.
    const marker = await (await root.getFileHandle(`${FILE_PREFIX}${version}.ok`)).getFile();
    const size = Number(await marker.text());
    const file = await (await root.getFileHandle(`${FILE_PREFIX}${version}.db`)).getFile();
    if (!size || file.size !== size) return null;
    return new Uint8Array(await file.arrayBuffer());
  } catch {
    return null;
  }
}

async function writeOpfs(version: string, bytes: Uint8Array): Promise<boolean> {
  const root = await opfsRoot();
  if (!root) return false;
  try {
    const fh = await root.getFileHandle(`${FILE_PREFIX}${version}.db`, { create: true });
    // createSyncAccessHandle is the one write path every browser with OPFS has inside a worker.
    const ah = await (fh as unknown as { createSyncAccessHandle(): Promise<{ truncate(n: number): void; write(b: Uint8Array, o: { at: number }): number; flush(): void; close(): void }> }).createSyncAccessHandle();
    ah.truncate(0);
    ah.write(bytes, { at: 0 });
    ah.flush();
    ah.close();
    const mh = await root.getFileHandle(`${FILE_PREFIX}${version}.ok`, { create: true });
    const w = await (mh as unknown as { createSyncAccessHandle(): Promise<{ truncate(n: number): void; write(b: Uint8Array, o: { at: number }): number; flush(): void; close(): void }> }).createSyncAccessHandle();
    w.truncate(0);
    w.write(new TextEncoder().encode(String(bytes.length)), { at: 0 });
    w.flush();
    w.close();
    // Drop other versions.
    for await (const name of (root as unknown as { keys(): AsyncIterable<string> }).keys()) {
      if (name.startsWith(FILE_PREFIX) && !name.startsWith(`${FILE_PREFIX}${version}.`)) await root.removeEntry(name).catch(() => undefined);
    }
    return true;
  } catch {
    return false;
  }
}

const cacheKey = (version: string) => `/__search-db/${version}`;

async function readCacheStorage(version: string): Promise<Uint8Array | null> {
  try {
    const res = await (await caches.open(CACHE_NAME)).match(cacheKey(version));
    return res ? new Uint8Array(await res.arrayBuffer()) : null;
  } catch {
    return null;
  }
}

async function writeCacheStorage(version: string, bytes: Uint8Array): Promise<void> {
  try {
    await caches.delete(CACHE_NAME);
    await (await caches.open(CACHE_NAME)).put(cacheKey(version), new Response(bytes as BlobPart));
  } catch {
    /* no cache: it will download again next visit */
  }
}

// ---- download -------------------------------------------------------------------------------------------------------

/** Rough decompressed size, used for the progress bar when the server compresses (Content-Length is the gzip size). */
const EXPECTED_BYTES = 12_000_000;

async function download(url: string): Promise<Uint8Array> {
  const res = await fetch(url);
  if (!res.ok || !res.body) throw new Error(`search.db download failed (${res.status})`);
  const encoded = Boolean(res.headers.get('content-encoding'));
  const len = Number(res.headers.get('content-length')) || 0;
  const total = !encoded && len ? len : EXPECTED_BYTES;
  const reader = res.body.getReader();
  const chunks: Uint8Array[] = [];
  let loaded = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    chunks.push(value);
    loaded += value.length;
    progress('downloading', Math.min(loaded, total), total);
  }
  const bytes = new Uint8Array(loaded);
  let at = 0;
  for (const c of chunks) {
    bytes.set(c, at);
    at += c.length;
  }
  return bytes;
}

// ---- open -----------------------------------------------------------------------------------------------------------

async function openDb(url: string, version: string): Promise<{ fromCache: boolean }> {
  let bytes = (await readOpfs(version)) ?? (await readCacheStorage(version));
  const fromCache = bytes !== null;
  if (!bytes) {
    bytes = await download(url);
    if (!(await writeOpfs(version, bytes))) await writeCacheStorage(version, bytes);
  }
  progress('loading', 1, 1);
  const init = sqlite3InitModule as unknown as (o: object) => ReturnType<typeof sqlite3InitModule>;
  const sqlite3 = await init({
    locateFile: (f: string) => (f.endsWith('.wasm') ? wasmUrl : f),
    print: () => undefined,
    printErr: () => undefined,
  });
  const database = new sqlite3.oo1.DB();
  const p = sqlite3.wasm.allocFromTypedArray(bytes);
  const rc = sqlite3.capi.sqlite3_deserialize(
    database.pointer!,
    'main',
    p,
    bytes.length,
    bytes.length,
    sqlite3.capi.SQLITE_DESERIALIZE_FREEONCLOSE | sqlite3.capi.SQLITE_DESERIALIZE_READONLY,
  );
  database.checkRc(rc);
  db = database;
  return { fromCache };
}

// ---- dispatch -------------------------------------------------------------------------------------------------------

async function handle(req: Request): Promise<unknown> {
  if (req.op === 'init') {
    initPromise ??= openDb(req.url, req.version).catch((e) => {
      initPromise = null; // allow a retry
      throw e;
    });
    return initPromise;
  }
  if (!db) throw new Error('search database is not ready');
  switch (req.op) {
    case 'verses':
      return searchVerses(runner, req.q, req.scope, req.limit, req.offset);
    case 'texts':
      return verseTexts(runner, req.ids);
    case 'lexicon':
      return searchLexicon(runner, req.q, req.limit, req.code);
  }
}

ctx.onmessage = (e: MessageEvent<{ id: number } & Request>) => {
  const { id, ...req } = e.data;
  handle(req as Request).then(
    (result) => ctx.postMessage({ id, ok: true, result } satisfies Envelope),
    (err: unknown) => ctx.postMessage({ id, ok: false, error: err instanceof Error ? err.message : String(err) } satisfies Envelope),
  );
};
