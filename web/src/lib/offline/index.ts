import { content } from '../content';
import { OfflineManager, useOfflineState, type OfflineState } from './manager';

export { OfflineManager, type OfflineState } from './manager';

const CONTENT_CACHE = 'word-content-v1';

async function clearExtras(): Promise<void> {
  try {
    await caches.delete(CONTENT_CACHE);
  } catch {
    /* ignore */
  }
  try {
    const root = await navigator.storage?.getDirectory?.();
    if (!root) return;
    for await (const name of (root as unknown as { keys(): AsyncIterable<string> }).keys()) {
      if (name.startsWith('word-search-')) await root.removeEntry(name).catch(() => undefined);
    }
  } catch {
    /* ignore */
  }
  try {
    await caches.delete('word-search-db');
  } catch {
    /* ignore */
  }
}

async function requestStorage() {
  const s = typeof navigator === 'undefined' ? undefined : navigator.storage;
  let persisted = false;
  try {
    persisted = (await s?.persisted?.()) || (await s?.persist?.()) || false;
  } catch {
    /* best effort */
  }
  let usage = 0;
  let quota = 0;
  try {
    const e = await s?.estimate?.();
    usage = e?.usage ?? 0;
    quota = e?.quota ?? 0;
  } catch {
    /* best effort */
  }
  return { persisted, usage, quota };
}

export const offline = new OfflineManager({
  content,
  prepareSearch: async () => (await import('../search/client')).initSearchDb(),
  clearExtras,
  storage: typeof localStorage === 'undefined' ? undefined : localStorage,
  isOnline: () => navigator.onLine,
  requestStorage,
});

export const useOffline = (): OfflineState => useOfflineState(offline);

/** Called once at app start: refreshes an opted-in offline copy when the content version changed. */
export function startOfflineAutoUpdate(): void {
  const run = () => void offline.autoUpdate().catch(() => undefined);
  // Wait for the first screen to settle; also retry when connectivity returns.
  setTimeout(run, 4000);
  window.addEventListener('online', run);
}
