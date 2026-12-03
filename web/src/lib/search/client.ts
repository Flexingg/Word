/** Main thread side of the search database: lazily starts the worker, tracks load progress, exposes typed queries. */
import { getMeta, getSearchDbUrl } from '../content';
import { createStore, useStore } from '../stores/createStore';
import type { Envelope, Request, Result } from './protocol';
import type { LexiconHit, Scope, VerseHit } from './types';

export interface DbStatus {
  phase: 'idle' | 'downloading' | 'loading' | 'ready' | 'error';
  loaded: number;
  total: number;
  fromCache: boolean;
  error?: string;
}

export const dbStatus = createStore<DbStatus>({ phase: 'idle', loaded: 0, total: 0, fromCache: false });
export const useDbStatus = () => useStore(dbStatus, (s) => s);

let worker: Worker | null = null;
let seq = 0;
const pending = new Map<number, { resolve: (v: unknown) => void; reject: (e: Error) => void }>();
let ready: Promise<void> | null = null;

function getWorker(): Worker {
  if (worker) return worker;
  worker = new Worker(new URL('./search.worker.ts', import.meta.url), { type: 'module' });
  worker.onmessage = (e: MessageEvent<Envelope>) => {
    const m = e.data;
    if ('progress' in m) {
      dbStatus.set({ phase: m.progress.phase, loaded: m.progress.loaded, total: m.progress.total });
      return;
    }
    const p = pending.get(m.id);
    if (!p) return;
    pending.delete(m.id);
    if (m.ok) p.resolve(m.result);
    else p.reject(new Error(m.error));
  };
  worker.onerror = (e) => {
    const error = e.message || 'search worker failed';
    dbStatus.set({ phase: 'error', error });
    for (const p of pending.values()) p.reject(new Error(error));
    pending.clear();
    worker?.terminate();
    worker = null;
    ready = null;
  };
  return worker;
}

function call<K extends keyof Result>(req: Request & { op: K }): Promise<Result[K]> {
  return new Promise((resolve, reject) => {
    const id = ++seq;
    pending.set(id, { resolve: resolve as (v: unknown) => void, reject });
    getWorker().postMessage({ id, ...req });
  });
}

/** Starts loading search.db (idempotent). Resolves when queries can run; rejects (and may be retried) on failure. */
export function initSearchDb(): Promise<void> {
  if (ready) return ready;
  dbStatus.set({ phase: 'loading', loaded: 0, total: 0 });
  ready = (async () => {
    const [url, meta] = await Promise.all([getSearchDbUrl(), getMeta()]);
    const { fromCache } = await call({ op: 'init', url, version: meta.version });
    dbStatus.set({ phase: 'ready', fromCache });
  })().catch((e: unknown) => {
    ready = null;
    dbStatus.set({ phase: 'error', error: e instanceof Error ? e.message : String(e) });
    throw e;
  });
  return ready;
}

const whenReady = async () => initSearchDb();

export async function dbVerses(q: string, scope: Scope, limit: number, offset: number): Promise<VerseHit[]> {
  await whenReady();
  return call({ op: 'verses', q, scope, limit, offset });
}

export async function dbTexts(ids: readonly number[]): Promise<Record<number, string>> {
  if (ids.length === 0) return {};
  await whenReady();
  return call({ op: 'texts', ids: [...ids] });
}

export async function dbLexicon(q: string, limit: number, code?: string): Promise<LexiconHit[]> {
  await whenReady();
  return call({ op: 'lexicon', q, limit, ...(code ? { code } : {}) });
}
