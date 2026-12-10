import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { buildSharedNote, clearShare, isEmptyShare, parseShareParams, peekShare, stashShare, stashShareFromLocation } from './share';

describe('parseShareParams', () => {
  it('reads title, text and url and trims them', () => {
    expect(parseShareParams('?title=%20Hi%20&text=Some%20words&url=https%3A%2F%2Fa.com%2Fx')).toEqual({ title: 'Hi', text: 'Some words', url: 'https://a.com/x' });
  });
  it('missing fields are empty', () => {
    const s = parseShareParams('');
    expect(s).toEqual({ title: '', text: '', url: '' });
    expect(isEmptyShare(s)).toBe(true);
  });
});

describe('buildSharedNote', () => {
  it('uses the title, and the text then the link as the body', () => {
    expect(buildSharedNote({ title: 'A sermon', text: 'Worth a listen', url: 'https://a.com/s' })).toEqual({ title: 'A sermon', bodyMd: 'Worth a listen\n\nhttps://a.com/s' });
  });
  it('takes the title from the first line of the text when there is none', () => {
    expect(buildSharedNote({ title: '', text: 'Grace is enough\nsecond line', url: '' })).toEqual({ title: 'Grace is enough', bodyMd: 'Grace is enough\nsecond line' });
  });
  it('finds a link inside the text (Android apps share "text https://...") and does not repeat it', () => {
    const n = buildSharedNote({ title: '', text: 'Read this https://example.com/a?b=1', url: '' })!;
    expect(n.title).toBe('Read this');
    expect(n.bodyMd).toBe('Read this https://example.com/a?b=1');
  });
  it('a link only: titled with the site name', () => {
    expect(buildSharedNote({ title: '', text: '', url: 'https://www.example.com/p' })).toEqual({ title: 'example.com', bodyMd: 'https://www.example.com/p' });
  });
  it('shortens a long first line for the title', () => {
    const n = buildSharedNote({ title: '', text: 'x'.repeat(200), url: '' })!;
    expect(n.title.length).toBeLessThanOrEqual(80);
    expect(n.title.endsWith('…')).toBe(true);
  });
  it('nothing shared: no note', () => {
    expect(buildSharedNote({ title: '', text: '', url: '' })).toBeNull();
  });
  it('keeps a title-only share', () => {
    expect(buildSharedNote({ title: 'Just a title', text: '', url: '' })).toEqual({ title: 'Just a title', bodyMd: '' });
  });
});

describe('stash', () => {
  const mem = new Map<string, string>();
  beforeEach(() => {
    mem.clear();
    vi.stubGlobal('localStorage', { getItem: (k: string) => mem.get(k) ?? null, setItem: (k: string, v: string) => void mem.set(k, v), removeItem: (k: string) => void mem.delete(k) });
  });
  afterEach(() => vi.unstubAllGlobals());

  it('round trips and clears', () => {
    stashShare({ title: 't', text: 'x', url: '' }, 1000);
    expect(peekShare(2000)).toEqual({ title: 't', text: 'x', url: '' });
    clearShare();
    expect(peekShare(2000)).toBeNull();
  });
  it('expires after a day', () => {
    stashShare({ title: 't', text: '', url: '' }, 1000);
    expect(peekShare(1000 + 25 * 3_600_000)).toBeNull();
  });
  it('does not stash an empty share or one from another page', () => {
    stashShareFromLocation({ pathname: '/share', search: '' });
    stashShareFromLocation({ pathname: '/notes', search: '?text=hi' });
    expect(peekShare()).toBeNull();
    stashShareFromLocation({ pathname: '/share', search: '?text=hi' });
    expect(peekShare()?.text).toBe('hi');
  });
  it('survives blocked storage', () => {
    vi.stubGlobal('localStorage', { getItem: () => { throw new Error('blocked'); }, setItem: () => { throw new Error('blocked'); }, removeItem: () => { throw new Error('blocked'); } });
    expect(() => stashShare({ title: 'a', text: '', url: '' })).not.toThrow();
    expect(peekShare()).toBeNull();
    expect(() => clearShare()).not.toThrow();
  });
});
