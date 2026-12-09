import { describe, expect, it } from 'vitest';
import { bookIdOf, computeContentHash, parseBookWikilink, scanSectionRefs } from './refs';

describe('books/refs', () => {
  it('scans Scripture citations with 1-based block indices', () => {
    const raw = 'First paragraph without refs.\nSee John 3:16 and Rom 8:28-30 for hope.';
    const refs = scanSectionRefs('my_book', 2, raw);
    expect(refs).toHaveLength(2);
    expect(refs[0]?.blockIdx).toBe(2);
    expect(refs[0]?.verseStart).toBe(43_003_016);
    expect(refs[0]?.verseEnd).toBe(43_003_016);
    expect(refs[1]?.blockIdx).toBe(2);
    expect(refs[1]?.verseStart).toBe(45_008_028);
    expect(refs[1]?.verseEnd).toBe(45_008_030);
  });

  it('derives book ids matching Android', () => {
    expect(bookIdOf('Mere Christianity!', 'mere.epub')).toBe('mere_christianity');
    expect(bookIdOf('', 'My-Book 01.txt')).toBe('my-book_01');
  });

  it('parses book wikilinks', () => {
    expect(parseBookWikilink('book:mere_christianity/3:12-14')).toEqual({
      bookId: 'mere_christianity',
      section: 3,
      start: 12,
      end: 14,
    });
    expect(parseBookWikilink('book:confessions/0')).toEqual({
      bookId: 'confessions',
      section: 0,
    });
    expect(parseBookWikilink('John 3:16')).toBeUndefined();
  });

  it('computes deterministic SHA-256 content hashes', async () => {
    const h1 = await computeContentHash([{ title: 'Ch 1', text: 'Hello' }]);
    const h2 = await computeContentHash([{ title: 'Ch 1', text: 'Hello' }]);
    const h3 = await computeContentHash([{ title: 'Ch 1', text: 'World' }]);
    expect(h1).toHaveLength(64);
    expect(h1).toBe(h2);
    expect(h1).not.toBe(h3);
  });
});
