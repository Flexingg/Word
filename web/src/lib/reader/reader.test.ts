import { describe, expect, it } from 'vitest';
import type { ChapterContent } from '../content';
import { buildBlocks, blockVerses, groupByVerse, wordCount } from './blocks';
import { HighlightIndex, applyHighlight } from './highlights';
import { parseInline, parseMarkdown } from './markdown';
import { extendTo, noteAnchor, runsOf, shareText, toggleVerse } from './selection';
import { COUNT_GAP_MS, ReadingTracker, markRead, shouldSaveSnapshot } from './tracker';
import { extendBackward, extendForward, keyOf, MAX_LOADED } from './window';

const prose: ChapterContent = {
  book: 43,
  chapter: 3,
  verses: [
    { id: 43003001, v: 1, p: 8, t: [['Now', 'G1161'], [' there was', null, 1], ' a man.'] },
    { id: 43003002, v: 2, p: 0, t: ['He came to Jesus.'] },
    { id: 43003003, v: 3, p: 8, t: ['Jesus answered.'] },
  ],
  headings: [{ v: 1, l: 2, t: 'Nicodemus' }],
  footnotes: [{ v: 2, m: 'a', pos: 2, t: 'Or he came' }],
};

const poetry: ChapterContent = {
  book: 19,
  chapter: 23,
  verses: [
    { id: 19023001, v: 1, p: 1, t: ['The LORD is my shepherd;', [2], 'I shall not want.'] },
    { id: 19023002, v: 2, p: 1, t: ['He makes me lie down.'] },
    { id: 19023003, v: 3, p: 17, t: ['He restores my soul.'] },
  ],
  headings: [],
  footnotes: [],
};

describe('buildBlocks', () => {
  it('joins verses of a prose paragraph and starts a new one on flag 8', () => {
    const b = buildBlocks(prose);
    expect(b.map((x) => x.kind)).toEqual(['heading', 'para', 'para']);
    const p = b[1]!;
    expect(p.kind === 'para' && p.lines).toHaveLength(1);
    expect(blockVerses(p)).toEqual([43003001, 43003002]);
  });

  it('marks supplied words, strongs and footnote position', () => {
    const p = buildBlocks(prose)[1]!;
    if (p.kind !== 'para') throw new Error();
    const runs = p.lines[0]!.runs;
    expect(runs.find((r) => r.kind === 'words' && r.supplied)).toMatchObject({ text: ' there was' });
    expect(runs.find((r) => r.kind === 'words' && r.strongs)).toMatchObject({ strongs: 'G1161' });
    const idx = runs.findIndex((r) => r.kind === 'note');
    expect(runs[idx - 1]).toMatchObject({ kind: 'words', text: 'He' });
    expect(runs[idx + 1]).toMatchObject({ kind: 'words', text: ' came to Jesus.' });
  });

  it('builds poetry lines with indent levels and stanza breaks', () => {
    const b = buildBlocks(poetry);
    expect(b).toHaveLength(2);
    const first = b[0]!;
    expect(first.kind === 'para' && first.poetry).toBe(true);
    expect(first.kind === 'para' && first.lines.map((l) => l.level)).toEqual([1, 2, 1]);
    expect(b[1]!.kind === 'para' && b[1]!.blankBefore).toBe(true);
  });

  it('puts every verse in its own block in verse-per-line mode', () => {
    const b = buildBlocks(prose, { paragraphs: false });
    expect(b.filter((x) => x.kind === 'para')).toHaveLength(3);
  });

  it('groups runs by verse and counts words', () => {
    const p = buildBlocks(prose)[1]!;
    if (p.kind !== 'para') throw new Error();
    expect(groupByVerse(p.lines[0]!.runs).map((g) => g.verse)).toEqual([43003001, 43003002]);
    expect(wordCount(prose)).toBe(11);
  });
});

describe('highlights', () => {
  const ex = [{ id: 'a', verseStart: 10, verseEnd: 20, color: 'blue' as const }];
  it('splits an existing range when colouring its middle', () => {
    const c = applyHighlight(ex, 14, 16, 'red');
    expect(c.remove).toEqual(['a']);
    expect(c.add).toEqual([
      { verseStart: 10, verseEnd: 13, color: 'blue' },
      { verseStart: 17, verseEnd: 20, color: 'blue' },
      { verseStart: 14, verseEnd: 16, color: 'red' },
    ]);
  });
  it('clears with null and leaves disjoint ranges alone', () => {
    expect(applyHighlight(ex, 10, 20, null)).toEqual({ remove: ['a'], add: [] });
    expect(applyHighlight(ex, 30, 31, 'red')).toEqual({ remove: [], add: [{ verseStart: 30, verseEnd: 31, color: 'red' }] });
  });
  it('looks up colours', () => {
    const idx = new HighlightIndex([...ex, { id: 'b', verseStart: 30, verseEnd: 30, color: 'red' }]);
    expect(idx.colorAt(15)).toBe('blue');
    expect(idx.colorAt(21)).toBeUndefined();
    expect(idx.colorAt(30)).toBe('red');
    expect(idx.colorAt(5)).toBeUndefined();
  });
});

describe('markdown', () => {
  it('parses paragraphs, bullets and inline markup', () => {
    const b = parseMarkdown('Love, **agape**.\nSee [[G26]].\n\n- one *two*\n- three');
    expect(b.map((x) => x.kind)).toEqual(['p', 'li', 'li']);
    expect(b[0]!.inlines.map((i) => i.kind)).toEqual(['text', 'bold', 'text', 'link', 'text']);
    expect(parseInline('a *b* c')[1]).toEqual({ kind: 'italic', text: 'b' });
  });
});

describe('selection', () => {
  it('toggles, extends and groups runs', () => {
    expect(toggleVerse([43003016], 43003017)).toEqual([43003016, 43003017]);
    expect(toggleVerse([43003016], 43003016)).toEqual([]);
    const order = [1, 2, 3, 4, 5, 6];
    expect(extendTo([2], 2, 5, order)).toEqual([2, 3, 4, 5]);
    expect(extendTo([], undefined, 3, order)).toEqual([3]);
    expect(runsOf([5, 1, 2, 3, 9])).toEqual([{ start: 1, end: 3 }, { start: 5, end: 5 }, { start: 9, end: 9 }]);
    expect(noteAnchor([43003018, 43003016])).toEqual({ start: 43003016, end: 43003018 });
  });
  it('builds share text', () => {
    expect(shareText([{ id: 43003016, text: 'For God' }])).toBe('For God\n— John 3:16 (BSB)');
    expect(shareText([{ id: 43003017, text: 'B' }, { id: 43003016, text: 'A' }])).toBe('[16] A [17] B\n— John 3:16-17 (BSB)');
  });
});

describe('ReadingTracker', () => {
  const meta = () => ({ verseCount: 10, wordCount: 230 }); // 60 s estimated
  const all = [{ book: 43, chapter: 3, firstVerse: 1, lastVerse: 10 }];

  it('counts a chapter as read after enough dwell with the end seen', () => {
    const t = new ReadingTracker();
    let read = 0;
    let last = null as ReturnType<ReadingTracker['tick']> | null;
    for (let i = 0; i < 40; i++) {
      last = t.tick(1_000 + i * 1000, all, meta);
      read += last.newlyRead.length;
    }
    expect(read).toBe(1);
    expect(last!.session!.seconds).toBe(40);
    expect(last!.session!.verseStart).toBe(43003001);
    expect(last!.session!.verseEnd).toBe(43003010);
  });

  it('needs 30 s (half the estimate) when the end was not reached, and 80% of verses seen', () => {
    const t = new ReadingTracker();
    const part = [{ book: 43, chapter: 3, firstVerse: 1, lastVerse: 8 }];
    let read = 0;
    for (let i = 0; i < 29; i++) read += t.tick(i * 1000, part, meta).newlyRead.length;
    expect(read).toBe(0);
    read += t.tick(29_000, part, meta).newlyRead.length;
    read += t.tick(30_000, part, meta).newlyRead.length;
    expect(read).toBe(1);
    const skim = new ReadingTracker();
    const few = [{ book: 43, chapter: 3, firstVerse: 1, lastVerse: 3 }];
    for (let i = 0; i < 100; i++) expect(skim.tick(i * 1000, few, meta).newlyRead).toHaveLength(0);
  });

  it('closes a session after a long gap and starts another', () => {
    const t = new ReadingTracker();
    t.tick(1000, all, meta);
    t.tick(2000, all, meta);
    const u = t.tick(2000 + 6 * 60_000, all, meta);
    expect(u.closed?.seconds).toBe(2);
    expect(u.session?.startMs).toBe(2000 + 6 * 60_000);
    expect(t.endSession()?.seconds).toBe(1);
    expect(t.current()).toBeNull();
  });

  it('saves at 5 s then every 15 s', () => {
    expect([1, 5, 6, 15, 30, 31].filter(shouldSaveSnapshot)).toEqual([5, 15, 30]);
  });

  it('bumps readCount at most once per hour', () => {
    const a = markRead(undefined, 1000);
    expect(a).toEqual({ readAt: 1000, readCount: 1, listenCount: 0 });
    expect(markRead(a, 2000).readCount).toBe(1);
    expect(markRead(a, 1000 + COUNT_GAP_MS).readCount).toBe(2);
    expect(markRead({ ...a, listenedAt: 5, listenCount: 2 }, 3000).listenedAt).toBe(5);
  });
});

describe('chapter window', () => {
  it('extends and trims around the current chapter, stopping at the Bible edges', () => {
    let list = [{ book: 43, chapter: 3 }];
    for (let i = 0; i < 10; i++) list = extendForward(list, list[list.length - 1]!);
    expect(list.length).toBeLessThanOrEqual(MAX_LOADED);
    expect(keyOf(list[list.length - 1]!)).toBe('43:13');
    let back = [{ book: 1, chapter: 2 }];
    back = extendBackward(back, back[0]!);
    back = extendBackward(back, back[0]!);
    expect(back.map(keyOf)).toEqual(['1:1', '1:2']);
    const cross = extendForward([{ book: 43, chapter: 21 }], { book: 43, chapter: 21 });
    expect(keyOf(cross[1]!)).toBe('44:1');
  });
});

import { parsePrefs } from './prefs';
describe('prefs', () => {
  it('falls back to defaults for junk', () => {
    expect(parsePrefs(null)).toEqual({ paged: false, margins: 'normal', keepAwake: true, marginNotes: false });
    expect(parsePrefs({ paged: true, margins: 'wide', keepAwake: 3, marginNotes: true })).toEqual({ paged: true, margins: 'wide', keepAwake: true, marginNotes: true });
  });
});
