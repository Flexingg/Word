import { describe, expect, it } from 'vitest';
import { verseId } from '../bible';
import { buildBlocks } from './blocks';
import { HEADER_SLOT, isLong, MAX_VISIBLE, marginLabel, placeMargin, stack, toMarginNote, type MarginNote } from './margin';
import type { ChapterContent } from '../content';

const J = (c: number, v: number) => verseId(43, c, v);
const note = (id: string, start: number, end = start, extra: Partial<MarginNote> = {}): MarginNote => ({ id, title: '', body: `body ${id}`, chapterNote: false, start, end, ...extra });

/** John 3 with three paragraphs: verses 1-2, 3-15, 16-21 (poetry flags 0 = prose; PARA_NEW = 8 starts a paragraph). */
function chapter(): ChapterContent {
  const v = (n: number, p: number) => ({ id: J(3, n), v: n, p, t: [`verse ${n} `] });
  const verses = [v(1, 8), v(2, 0), ...Array.from({ length: 12 }, (_, i) => v(3 + i, i === 0 ? 8 : 0)), ...Array.from({ length: 6 }, (_, i) => v(16 + i, i === 0 ? 8 : 0))];
  return { book: 43, chapter: 3, verses, headings: [], footnotes: [] } as unknown as ChapterContent;
}
const blocks = buildBlocks(chapter(), { paragraphs: true });
const paras = blocks.filter((b) => b.kind === 'para');

describe('marginLabel', () => {
  it('formats verse, range, chapter and multi-chapter notes', () => {
    expect(marginLabel(note('a', J(3, 16)))).toBe('John 3:16');
    expect(marginLabel(note('a', J(3, 16), J(3, 18)))).toBe('John 3:16-18');
    expect(marginLabel(note('a', J(3, 16), J(3, 999)))).toBe('John 3:16');
    expect(marginLabel(note('a', J(3, 16), J(4, 2)))).toBe('John 3:16-4:2');
    expect(marginLabel(note('a', J(3, 0), J(3, 0), { chapterNote: true }))).toBe('John 3');
    expect(marginLabel(note('a', J(3, 0), J(5, 999), { chapterNote: true }))).toBe('John 3-5');
  });
});

describe('placeMargin', () => {
  it('builds three paragraphs for the fixture', () => {
    expect(paras).toHaveLength(3);
  });

  it('places a verse note on the paragraph that holds it, top-aligned with that paragraph', () => {
    const m = placeMargin({ book: 43, chapter: 3 }, blocks, [note('n16', J(3, 16)), note('n5', J(3, 5), J(3, 7))]);
    expect(m.get(paras[2]!.key)?.map((c) => c.noteId)).toEqual(['n16']);
    expect(m.get(paras[1]!.key)?.map((c) => c.noteId)).toEqual(['n5']);
    expect(m.has(HEADER_SLOT)).toBe(false);
  });

  it('stacks the cards of one paragraph in verse order, then id', () => {
    const m = placeMargin({ book: 43, chapter: 3 }, blocks, [note('b', J(3, 17)), note('z', J(3, 16)), note('a', J(3, 16)), note('c', J(3, 16), J(3, 18))]);
    expect(m.get(paras[2]!.key)?.map((c) => c.noteId)).toEqual(['a', 'z', 'c', 'b']);
  });

  it('ignores notes of other chapters, and puts verse 0 / missing verses on the nearest paragraph', () => {
    const m = placeMargin({ book: 43, chapter: 3 }, blocks, [note('other', J(4, 1)), note('v0', J(3, 0)), note('gone', J(3, 40))]);
    expect(m.get(paras[0]!.key)?.map((c) => c.noteId)).toEqual(['v0']);
    expect(m.get(paras[2]!.key)?.map((c) => c.noteId)).toEqual(['gone']);
    expect([...m.values()].flat().some((c) => c.noteId === 'other')).toBe(false);
  });

  it('shows chapter notes on the header of every chapter in their range', () => {
    const run = note('run', J(2, 0), J(4, 999), { chapterNote: true });
    const here = placeMargin({ book: 43, chapter: 3 }, blocks, [run]);
    expect(here.get(HEADER_SLOT)?.map((c) => c.label)).toEqual(['John 2-4']);
    expect(placeMargin({ book: 43, chapter: 5 }, blocks, [run]).size).toBe(0);
    expect(placeMargin({ book: 43, chapter: 1 }, blocks, [run]).size).toBe(0);
  });

  it('hides a title that only repeats the reference', () => {
    const [card] = placeMargin({ book: 43, chapter: 3 }, blocks, [note('t', J(3, 16), J(3, 16), { title: 'John 3:16' })]).get(paras[2]!.key)!;
    expect(card!.title).toBe('');
    const [own] = placeMargin({ book: 43, chapter: 3 }, blocks, [note('t', J(3, 16), J(3, 16), { title: 'Love' })]).get(paras[2]!.key)!;
    expect(own!.title).toBe('Love');
  });
});

describe('toMarginNote / stack / isLong', () => {
  const doc = (o: Record<string, unknown>) => ({ id: 'x', kind: 'verse', title: '', bodyMd: 'hi', anchorStart: J(3, 16), ...o });
  it('keeps only anchored verse / chapter notes with content', () => {
    expect(toMarginNote(doc({}))?.end).toBe(J(3, 16));
    expect(toMarginNote(doc({ kind: 'free' }))).toBeNull();
    expect(toMarginNote(doc({ kind: 'day' }))).toBeNull();
    expect(toMarginNote(doc({ anchorStart: undefined }))).toBeNull();
    expect(toMarginNote(doc({ bodyMd: '  ', title: 'John 3:16' }))).toBeNull();
    expect(toMarginNote(doc({ bodyMd: '', title: 'Love' }))).not.toBeNull();
    expect(toMarginNote(doc({ kind: 'chapter', anchorStart: J(3, 0), anchorEnd: J(3, 999) }))?.chapterNote).toBe(true);
  });
  it('collapses to MAX_VISIBLE cards until expanded', () => {
    const cards = ['a', 'b', 'c', 'd'].map((id) => ({ noteId: id, label: '', title: '', body: '', long: false }));
    expect(MAX_VISIBLE).toBe(2);
    expect(stack(cards, false)).toMatchObject({ hidden: 2 });
    expect(stack(cards, false).shown.map((c) => c.noteId)).toEqual(['a', 'b']);
    expect(stack(cards, true).hidden).toBe(0);
    expect(stack(cards.slice(0, 2), false).hidden).toBe(0);
  });
  it('flags long bodies by length or line count', () => {
    expect(isLong('short')).toBe(false);
    expect(isLong('x'.repeat(141))).toBe(true);
    expect(isLong('a\nb\nc\nd\ne')).toBe(true);
    expect(isLong('a\n\n\nb')).toBe(false);
  });
});
