import { describe, expect, it } from 'vitest';
import { parseBlocks } from './markup';
import { parseTextBook } from './txt';

describe('books/txt', () => {
  it('parses plain text into chapters on Chapter headings', async () => {
    const src = [
      'Chapter 1: First Steps',
      '',
      'Grace and peace in John 3:16.',
      '',
      'Chapter 2: Second Steps',
      '',
      'Walk in love.',
    ].join('\n');

    const book = await parseTextBook(src, 'Devotional.txt');
    expect(book.format).toBe('txt');
    expect(book.title).toBe('Devotional');
    expect(book.chapters).toHaveLength(2);
    expect(book.chapters[0]?.title).toBe('Chapter 1: First Steps');
    expect(book.chapters[1]?.title).toBe('Chapter 2: Second Steps');
    expect(parseBlocks(book.chapters[0]!.text)[0]?.text).toBe('Grace and peace in John 3:16.');
  });

  it('parses markdown headings and inline formatting', async () => {
    const src = [
      '# My Study Guide',
      '',
      'This has **bold** and *italic* words.',
      '',
      '## Part Two',
      '',
      '> A memorable quote.',
    ].join('\n');

    const book = await parseTextBook(src, 'guide.md');
    expect(book.format).toBe('markdown');
    expect(book.title).toBe('My Study Guide');
    expect(book.chapters).toHaveLength(2);
    const b0 = parseBlocks(book.chapters[0]!.text);
    expect(b0[0]?.spans.map((s) => s.style)).toEqual(['bold', 'italic']);
    const b1 = parseBlocks(book.chapters[1]!.text);
    expect(b1[0]?.kind).toBe('poetry');
  });
});
