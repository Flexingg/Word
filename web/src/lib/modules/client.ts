/**
 * Main-thread side of the module library: lazily starts the import worker, keeps the list of installed modules and the
 * state of the import running now in a tiny store (Android `ModuleRepository.modules` / `importState`).
 * Modules live on this device only (IndexedDB); nothing is sent anywhere.
 */
import { createStore, useStore } from '../stores/createStore';
import type { Reply, Request } from './protocol';
import { deleteModule, listModules } from './store';
import { ImportException, type ModuleInfo } from './types';

export type ImportState =
  | { phase: 'idle' }
  | { phase: 'running'; name: string; fraction: number }
  | { phase: 'done'; modules: ModuleInfo[] }
  | { phase: 'failed'; message: string };

export interface LibraryState {
  modules: ModuleInfo[];
  /** False until the first read of IndexedDB finished. */
  loaded: boolean;
  importState: ImportState;
}

export const libraryStore = createStore<LibraryState>({ modules: [], loaded: false, importState: { phase: 'idle' } });
export const useLibrary = (): LibraryState => useStore(libraryStore, (s) => s);

let worker: Worker | null = null;
let seq = 0;
const pending = new Map<number, { resolve: (v: unknown) => void; reject: (e: Error) => void; progress?: (f: number) => void }>();

function getWorker(): Worker {
  if (worker) return worker;
  const w = new Worker(new URL('./modules.worker.ts', import.meta.url), { type: 'module' });
  w.onmessage = (e: MessageEvent<Reply>) => {
    const m = e.data;
    const p = pending.get(m.id);
    if (!p) return;
    if ('progress' in m) {
      p.progress?.(m.progress);
      return;
    }
    pending.delete(m.id);
    if (m.ok) p.resolve(m.result);
    else p.reject(new ImportException(m.error));
  };
  w.onerror = (e) => {
    const error = e.message || 'import worker failed';
    for (const p of pending.values()) p.reject(new ImportException(error));
    pending.clear();
    w.terminate();
    worker = null;
  };
  worker = w;
  return w;
}

/** Runs `req` in the worker (or, where Workers do not exist, right here). */
async function call(req: Request, progress?: (f: number) => void): Promise<unknown> {
  if (typeof Worker === 'undefined') {
    const svc = await import('./service');
    if (req.op === 'import') return svc.importFile(req.name, new Uint8Array(req.data), progress);
    if (req.op === 'importLibrary') return svc.importLibraryZip(new Uint8Array(req.data), progress);
    const { bytes, count } = await svc.exportLibraryZip();
    return { data: bytes.buffer, count };
  }
  return new Promise((resolve, reject) => {
    const id = ++seq;
    pending.set(id, { resolve, reject, progress });
    const transfer = 'data' in req ? [req.data] : [];
    getWorker().postMessage({ id, ...req }, transfer);
  });
}

/** Reads the installed modules from IndexedDB into the store. */
export async function refreshModules(): Promise<ModuleInfo[]> {
  try {
    const modules = await listModules();
    libraryStore.set({ modules, loaded: true });
    return modules;
  } catch {
    libraryStore.set({ loaded: true });
    return libraryStore.get().modules;
  }
}

/** Installed modules, read once and then kept fresh by this module's own writes. */
export async function installedModules(): Promise<ModuleInfo[]> {
  return libraryStore.get().loaded ? libraryStore.get().modules : refreshModules();
}

const isRunning = () => libraryStore.get().importState.phase === 'running';

/**
 * Imports the picked files one after the other in the background (they carry on when the screen is left). Watch
 * `importState`. Returns false when another import is still running.
 */
export function startImport(files: File[]): boolean {
  if (isRunning() || files.length === 0) return false;
  libraryStore.set({ importState: { phase: 'running', name: files[0]!.name, fraction: 0 } });
  void (async () => {
    const done: ModuleInfo[] = [];
    let failure: string | null = null;
    for (const file of files) {
      libraryStore.set({ importState: { phase: 'running', name: file.name, fraction: 0 } });
      try {
        const data = await file.arrayBuffer();
        const info = (await call({ op: 'import', name: file.name, data }, (fraction) => {
          libraryStore.set({ importState: { phase: 'running', name: file.name, fraction } });
        })) as ModuleInfo;
        done.push(info);
        await refreshModules();
      } catch (e) {
        failure = files.length > 1 ? `${file.name}: ${errorMessage(e)}` : errorMessage(e);
        break;
      }
    }
    libraryStore.set({ importState: failure ? { phase: 'failed', message: failure } : { phase: 'done', modules: done } });
  })();
  return true;
}

export const dismissImport = (): void => {
  if (!isRunning()) libraryStore.set({ importState: { phase: 'idle' } });
};

function errorMessage(e: unknown): string {
  return e instanceof Error ? e.message || 'Import failed' : 'Import failed';
}

export async function removeModule(id: string): Promise<void> {
  await deleteModule(id);
  await refreshModules();
}

/** The library as one zip of the kept originals; `count` is how many modules are in it. */
export async function exportLibrary(): Promise<{ blob: Blob; count: number }> {
  const r = (await call({ op: 'exportLibrary' })) as { data: ArrayBuffer; count: number };
  return { blob: new Blob([r.data], { type: 'application/zip' }), count: r.count };
}

/** Re-imports an exported library zip. Returns the restored modules. */
export async function importLibrary(file: File, progress?: (f: number) => void): Promise<ModuleInfo[]> {
  if (isRunning()) throw new ImportException('An import is already running.');
  libraryStore.set({ importState: { phase: 'running', name: file.name, fraction: 0 } });
  try {
    const data = await file.arrayBuffer();
    const list = (await call({ op: 'importLibrary', data }, (fraction) => {
      libraryStore.set({ importState: { phase: 'running', name: file.name, fraction } });
      progress?.(fraction);
    })) as ModuleInfo[];
    await refreshModules();
    libraryStore.set({ importState: { phase: 'idle' } });
    return list;
  } catch (e) {
    libraryStore.set({ importState: { phase: 'idle' } });
    throw e;
  }
}
