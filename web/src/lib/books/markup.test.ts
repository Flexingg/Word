import { describe, expect, it } from 'vitest';
import { MK, MarkupBuilder, parseBlocks, plainTextFromMk, splitMkText, stripMk } from './markup';

describe('books/markup', () => {
  it('builds and parses headings, poetry, and toggling inline styles', () => {
    const b = new MarkupBuilder();
    b.block('heading');
    b.text('Chapter One');
    b.block('paragraph');
    b.text('In the ');
    b.style(MK.BOLD, () => b.text('beginning'));
    b.text(' was ');
    b.style(MK.ITALIC, () => b.text('grace'));
    b.text('.');
    b.block('poetry');
    b.text('Selah');

    const raw = b.build();
    const blocks = parseBlocks(raw);
    expect(blocks).toHaveLength(3);
    expect(blocks[0]).toEqual({ kind: 'heading', text: 'Chapter One', spans: [] });
    expect(blocks[1]?.kind).toBe('paragraph');
    expect(blocks[1]?.text).toBe('In the beginning was grace.');
    expect(blocks[1]?.spans).toEqual([
      { start: 7, end: 16, style: 'bold' },
      { start: 21, end: 26, style: 'italic' },
    ]);
    expect(blocks[2]).toEqual({ kind: 'poetry', text: 'Selah', spans: [] });
    expect(plainTextFromMk(raw)).toBe('Chapter One In the beginning was grace. Selah');
    expect(stripMk(`${MK.BOLD}hello${MK.BOLD}`)).toBe('hello');
  });

  it('splits large Mk strings on paragraph boundaries', () => {
    const raw = ['a'.repeat(40), 'b'.repeat(40), 'c'.repeat(40)].join('\n');
    const parts = splitMkText(raw, 85);
    expect(parts).toHaveLength(2);
    expect(parts[0]).toBe(`${'a'.repeat(40)}\n${'b'.repeat(40)}`);
    expect(parts[1]).toBe('c'.repeat(40));
  });
});
