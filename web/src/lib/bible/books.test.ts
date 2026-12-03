import { existsSync, readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { books } from './books';

describe('bundled book table', () => {
  it('matches the exported content/books.json when the content has been built', () => {
    const path = new URL('../../../public/content/books.json', import.meta.url);
    if (!existsSync(path)) return; // content is gitignored; `npm run content` creates it
    expect(JSON.parse(readFileSync(path, 'utf8'))).toEqual(books.books);
  });
  it('has the canonical shape', () => {
    expect(books.get(1)?.name).toBe('Genesis');
    expect(books.get(66)?.name).toBe('Revelation');
    expect(books.ot()).toHaveLength(39);
    expect(books.nt()).toHaveLength(27);
    expect(books.get(19)?.chapters).toBe(150);
  });
});
