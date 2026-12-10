import { describe, expect, it } from 'vitest';
import { ContentClient, memoryStore } from '../content';
import { OfflineManager, type KeyValue } from './manager';

const paths = Array.from({ length: 20 }, (_, i) => `chapters/1/${i + 1}.json`);

function server(version = 'v1', opts: { fail?: Record<string, number>; hold?: boolean } = {}) {
  const calls: string[] = [];
  const fail = { ...(opts.fail ?? {}) };
  let inflight = 0;
  let maxInflight = 0;
  const gate: { release: () => void; p: Promise<void> } = { release: () => undefined, p: Promise.resolve() };
  if (opts.hold) gate.p = new Promise<void>((r) => (gate.release = r));
  const f = (async (url: string, init?: RequestInit) => {
    const u = new URL(url, 'http://x');
    const path = u.pathname.replace('/content/', '');
    calls.push(path + u.search);
    if (path === 'meta.json') return new Response(JSON.stringify({ version }));
    inflight++;
    maxInflight = Math.max(maxInflight, inflight);
    try {
      await Promise.resolve();
      await gate.p;
      if (init?.signal?.aborted) throw new DOMException('aborted', 'AbortError');
      if ((fail[path] ?? 0) > 0) {
        fail[path]!--;
        return new Response('boom', { status: 503 });
      }
      if (path === 'files.json') {
        return new Response(JSON.stringify({ version, count: paths.length, bytes: paths.length * 10, searchDbBytes: 100, files: paths.map((p) => ({ p, b: 10 })) }));
      }
      return new Response(JSON.stringify({ path }));
    } finally {
      inflight--;
    }
  }) as typeof fetch;
  return { f, calls, gate, max: () => maxInflight };
}

function mem(): KeyValue & { data: Map<string, string> } {
  const data = new Map<string, string>();
  return { data, getItem: (k) => data.get(k) ?? null, setItem: (k, v) => void data.set(k, v), removeItem: (k) => void data.delete(k) };
}

function setup(version = 'v1', opts: Parameters<typeof server>[1] = {}, store = memoryStore(), storage = mem()) {
  const srv = server(version, opts);
  const content = new ContentClient({ baseUrl: '/content', fetch: srv.f, store });
  let searched = 0;
  const m = new OfflineManager({
    content,
    storage,
    prepareSearch: async () => void searched++,
    sleep: async () => undefined,
    now: () => 1234,
    concurrency: 6,
  });
  return { srv, content, store, storage, m, searched: () => searched };
}

describe('OfflineManager', () => {
  it('downloads every listed file with progress, bounded concurrency, and the search index', async () => {
    const t = setup();
    const seen: number[] = [];
    t.m.state.subscribe(() => seen.push(t.m.state.get().doneFiles));
    await t.m.start();
    const s = t.m.state.get();
    expect(s.phase).toBe('done');
    expect(s.doneFiles).toBe(21);
    expect(s.totalFiles).toBe(21);
    expect(s.doneBytes).toBe(s.totalBytes);
    expect(s.totalBytes).toBe(300);
    expect(s.search).toBe('done');
    expect(t.searched()).toBe(1);
    expect(t.srv.max()).toBeLessThanOrEqual(6);
    expect(t.srv.max()).toBeGreaterThan(1);
    for (const p of paths) expect(await t.store.has(p, 'v1')).toBe(true);
    expect(seen.every((n, i) => i === 0 || n >= (seen[i - 1] ?? 0))).toBe(true);
    // bulk requests are marked so the service worker skips them
    expect(t.srv.calls.filter((c) => c.startsWith('chapters/')).every((c) => c.includes('offline=1'))).toBe(true);
    expect(JSON.parse(t.storage.data.get('word.offline.v1')!)).toMatchObject({ optedIn: true, version: 'v1', completedAt: 1234 });
  });

  it('resumes: files already stored are not fetched again', async () => {
    const store = memoryStore();
    for (const p of paths.slice(0, 15)) await store.set(p, 'v1', {});
    const t = setup('v1', {}, store);
    await t.m.start();
    expect(t.srv.calls.filter((c) => c.startsWith('chapters/'))).toHaveLength(5);
    expect(t.m.state.get().phase).toBe('done');
    expect(t.m.state.get().doneFiles).toBe(21);
  });

  it('retries transient failures with backoff and reports persistent ones', async () => {
    const ok = setup('v1', { fail: { 'chapters/1/3.json': 2 } });
    await ok.m.start();
    expect(ok.m.state.get().phase).toBe('done');
    expect(ok.srv.calls.filter((c) => c.startsWith('chapters/1/3.json'))).toHaveLength(3);

    const bad = setup('v1', { fail: { 'chapters/1/3.json': 99 } });
    await bad.m.start();
    const s = bad.m.state.get();
    expect(s.phase).toBe('error');
    expect(s.error).toContain('1 file could not be downloaded');
    expect(bad.searched()).toBe(0);
    // A later run only fetches what is missing and succeeds once the server recovers.
    expect(await bad.store.has('chapters/1/3.json', 'v1')).toBe(false);
    expect(await bad.store.has('chapters/1/4.json', 'v1')).toBe(true);
  });

  it('cancels: stops fetching, keeps partial files, forgets the opt-in on a first download', async () => {
    const t = setup('v1', { hold: true });
    const run = t.m.start();
    await new Promise((r) => setTimeout(r, 5));
    t.m.cancel();
    t.srv.gate.release();
    await run;
    const s = t.m.state.get();
    expect(s.phase).toBe('idle');
    expect(t.srv.calls.filter((c) => c.startsWith('chapters/')).length).toBeLessThan(paths.length);
    expect(t.searched()).toBe(0);
    expect(t.storage.data.has('word.offline.v1')).toBe(true);
    expect(JSON.parse(t.storage.data.get('word.offline.v1')!).optedIn).toBe(false);
  });

  it('after a version change, an opted-in device downloads the new version automatically', async () => {
    const store = memoryStore();
    const storage = mem();
    const first = setup('v1', {}, store, storage);
    await first.m.start();
    expect(first.m.state.get().phase).toBe('done');

    // New session, new content version; the old entries are purged like loadMeta does.
    const second = setup('v2', {}, store, storage);
    expect(await second.m.init()).toBe(true);
    expect(second.m.state.get()).toMatchObject({ phase: 'stale', updating: true });
    await second.content.meta();
    await store.purgeOthers('v2');
    await second.m.autoUpdate();
    expect(second.m.state.get()).toMatchObject({ phase: 'done', version: 'v2' });
    expect(await store.has(paths[0]!, 'v2')).toBe(true);
    expect(JSON.parse(storage.data.get('word.offline.v1')!).version).toBe('v2');
  });

  it('does not auto download when offline, when not opted in, or when up to date', async () => {
    const store = memoryStore();
    const storage = mem();
    await setup('v1', {}, store, storage).m.start();

    const none = setup('v1', {}, memoryStore(), mem());
    await none.m.autoUpdate();
    expect(none.srv.calls.filter((c) => c.startsWith('chapters/'))).toHaveLength(0);
    expect(none.m.state.get().phase).toBe('idle');

    const same = setup('v1', {}, store, storage);
    await same.m.autoUpdate();
    expect(same.m.state.get().phase).toBe('done');
    expect(same.srv.calls.filter((c) => c.startsWith('chapters/'))).toHaveLength(0);

    const srv = server('v2');
    const content = new ContentClient({ baseUrl: '/content', fetch: srv.f, store });
    const off = new OfflineManager({ content, storage, isOnline: () => false });
    await off.autoUpdate();
    expect(off.state.get().phase).toBe('stale');
    expect(srv.calls.filter((c) => c.startsWith('chapters/'))).toHaveLength(0);
  });

  it('remove clears stored files and the opt-in', async () => {
    const t = setup();
    await t.m.start();
    await t.m.remove();
    expect(t.m.state.get().phase).toBe('idle');
    expect(t.storage.data.size).toBe(0);
    expect(await t.store.has(paths[0]!, 'v1')).toBe(false);
  });

  it('errors clearly when the file list is missing', async () => {
    const t = setup();
    (t.content as unknown as { doFetch: typeof fetch }).doFetch = (async (url: string) =>
      String(url).includes('meta.json') ? new Response(JSON.stringify({ version: 'v1' })) : new Response('', { status: 404 })) as typeof fetch;
    await t.m.start();
    expect(t.m.state.get().phase).toBe('error');
  });
});
