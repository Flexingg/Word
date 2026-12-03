import { describe, expect, it } from 'vitest';
import {
  ContentClient,
  LruCache,
  decodeDeltas,
  memoryStore,
  parseToken,
  plainText,
  startOfVerse,
  strongsShard,
  verseAt,
} from './content';

function fakeFetch(version: string, files: Record<string, unknown>) {
  const calls: string[] = [];
  const f = (async (url: string) => {
    calls.push(url);
    const u = new URL(url, 'http://x');
    const path = u.pathname.replace('/content/', '');
    if (path === 'meta.json') return new Response(JSON.stringify({ version }));
    if (!(path in files)) return new Response('nope', { status: 404 });
    return new Response(JSON.stringify(files[path]));
  }) as typeof fetch;
  return { f, calls };
}

describe('LruCache', () => {
  it('evicts the least recently used entry', () => {
    const c = new LruCache<number>(2);
    c.set('a', 1);
    c.set('b', 2);
    c.get('a');
    c.set('c', 3);
    expect(c.has('a')).toBe(true);
    expect(c.has('b')).toBe(false);
    expect(c.size).toBe(2);
  });
});

describe('ContentClient', () => {
  it('fetches once, then serves memory then IndexedDB-style store, and versions the URL', async () => {
    const { f, calls } = fakeFetch('v1', { 'chapters/43/3.json': { book: 43, chapter: 3 } });
    const store = memoryStore();
    const c = new ContentClient({ baseUrl: '/content', fetch: f, store });
    expect(await c.json('chapters/43/3.json')).toEqual({ book: 43, chapter: 3 });
    expect(await c.json('chapters/43/3.json')).toEqual({ book: 43, chapter: 3 });
    expect(calls.filter((u) => u.includes('chapters'))).toEqual(['/content/chapters/43/3.json?v=v1']);

    // a fresh client (new page load) with the same store needs no network for the file
    const second = fakeFetch('v1', {});
    const c2 = new ContentClient({ baseUrl: '/content', fetch: second.f, store });
    expect(await c2.json('chapters/43/3.json')).toEqual({ book: 43, chapter: 3 });
    expect(second.calls.filter((u) => u.includes('chapters'))).toHaveLength(0);
  });

  it('ignores store entries from another content version', async () => {
    const store = memoryStore();
    await store.set('x.json', 'old', { stale: true });
    const { f } = fakeFetch('new', { 'x.json': { fresh: true } });
    const c = new ContentClient({ baseUrl: '/content', fetch: f, store });
    expect(await c.json('x.json')).toEqual({ fresh: true });
  });

  it('dedupes concurrent requests and handles optional 404s', async () => {
    const { f, calls } = fakeFetch('v1', { 'dup.json': [1] });
    const c = new ContentClient({ baseUrl: '/content', fetch: f, store: memoryStore() });
    await Promise.all([c.json('dup.json'), c.json('dup.json')]);
    expect(calls.filter((u) => u.includes('dup.json'))).toHaveLength(1);
    expect(await c.json('missing.json', true)).toBeNull();
    await expect(c.json('missing.json')).rejects.toThrow(/404/);
  });

  it('falls back to the cached meta when offline', async () => {
    const store = memoryStore();
    await store.set('__meta__', 'v9', { version: 'v9' });
    const offline = (async () => {
      throw new TypeError('offline');
    }) as typeof fetch;
    const c = new ContentClient({ baseUrl: '/content', fetch: offline, store });
    expect((await c.meta()).version).toBe('v9');
    expect(await c.url('search.db')).toBe('/content/search.db?v=v9');
  });
});

describe('helpers', () => {
  it('shards Strong\'s codes like the exporter', () => {
    expect(strongsShard('H430')).toEqual({ lang: 'H', shard: '400-499', code: 'H430' });
    expect(strongsShard('G3588')).toEqual({ lang: 'G', shard: '3500-3599', code: 'G3588' });
    expect(strongsShard('G0025')).toEqual({ lang: 'G', shard: '0-99', code: 'G25' });
    expect(strongsShard('x')).toBeNull();
  });
  it('decodes delta lists', () => {
    expect(decodeDeltas([43003016, 1, 1000])).toEqual([43003016, 43003017, 43004017]);
    expect(decodeDeltas([])).toEqual([]);
  });
  it('parses compact tokens', () => {
    expect(parseToken('x')).toEqual({ kind: 'text', text: 'x', supplied: false });
    expect(parseToken(['a', 'G1'])).toEqual({ kind: 'text', text: 'a', strongs: 'G1', supplied: false });
    expect(parseToken([' b', null, 1])).toEqual({ kind: 'text', text: ' b', supplied: true });
    expect(parseToken([9])).toEqual({ kind: 'break', flags: 9 });
    expect(plainText(['a', [' b', 'G1'], [8], [' c', null, 1]])).toBe('a b  c');
  });
  it('finds the verse at an audio position', () => {
    const starts = [1000, 5000, 9000];
    expect(verseAt(starts, 0)).toBeNull();
    expect(verseAt(starts, 1000)).toBe(1);
    expect(verseAt(starts, 4999)).toBe(1);
    expect(verseAt(starts, 5000)).toBe(2);
    expect(verseAt(starts, 99999)).toBe(3);
    expect(verseAt([], 5)).toBeNull();
    expect(startOfVerse(starts, 2)).toBe(5000);
    expect(startOfVerse(starts, 4)).toBeNull();
  });
});
