import { describe, expect, it } from 'vitest';
import { excerpt, isEmpty, markTerms, matchMarks, matchNotes, mergeResults, plainMarkdown } from './merge';
import { HL_CLOSE as C, HL_OPEN as O, segments, type MarkHit, type NoteHit, type VerseHit } from './types';
import { recordRecent } from './recent';

const note = (id: string, title: string, bodyMd: string, tags: string[] = [], at = 0) => ({ id, kind: 'free', title, bodyMd, tags, updated: new Date(at) });

describe('markTerms / segments', () => {
  it('marks case-insensitively, longest term first, without overlaps', () => {
    expect(markTerms('The Lord is my Light', ['lord', 'light'])).toBe(`The ${O}Lord${C} is my ${O}Light${C}`);
    expect(markTerms('grace upon grace', ['grace upon', 'grace'])).toBe(`${O}grace upon${C} ${O}grace${C}`);
  });
  it('round trips through segments', () => {
    expect(segments(`a ${O}b${C} c`)).toEqual([
      { text: 'a ', hit: false },
      { text: 'b', hit: true },
      { text: ' c', hit: false },
    ]);
  });
});

describe('plainMarkdown / excerpt', () => {
  it('strips markdown, links and wikilinks', () => {
    expect(plainMarkdown('# Title\n- [x] **bold** [link](http://a) [[John 3#16|the verse]]')).toBe('Title bold link the verse');
  });
  it('windows around the first match with ellipses', () => {
    const text = 'x '.repeat(100) + 'treasure ' + 'y '.repeat(100);
    const out = excerpt(text, ['treasure'], 60);
    expect(out.startsWith('…')).toBe(true);
    expect(out.endsWith('…')).toBe(true);
    expect(out).toContain(`${O}treasure${C}`);
  });
});

describe('matchNotes', () => {
  const notes = [
    note('a', 'Sermon', 'We talked about grace and faith', [], 1),
    note('b', 'Grace notes', 'misc', [], 2),
    note('c', 'Misc', 'body', ['grace'], 3),
    note('d', 'Other', 'nothing here', [], 4),
  ];
  it('requires every term and ranks title, then tag, then body', () => {
    expect(matchNotes(notes, 'grace').map((n) => n.id)).toEqual(['b', 'c', 'a']);
    expect(matchNotes(notes, 'grace faith').map((n) => n.id)).toEqual(['a']);
    expect(matchNotes(notes, 'zzz')).toEqual([]);
    expect(matchNotes(notes, '  ')).toEqual([]);
  });
  it('matches tags typed with a hash and marks the excerpt', () => {
    expect(matchNotes(notes, '#grace').map((n) => n.id)).toContain('c');
    expect(matchNotes(notes, 'faith')[0]?.snippet).toContain(`${O}faith${C}`);
  });
  it('orders ties newest first', () => {
    const r = matchNotes([note('o', 'x', 'grace', [], 1), note('n', 'y', 'grace', [], 9)], 'grace');
    expect(r.map((n) => n.id)).toEqual(['n', 'o']);
  });
});

describe('matchMarks', () => {
  const marks = [
    { id: 'h1', type: 'highlight' as const, verseStart: 43003016, verseEnd: 43003016, color: 'yellow' },
    { id: '43003016', type: 'bookmark' as const, verseStart: 43003016, verseEnd: 43003016, label: 'favourite' },
    { id: 'h2', type: 'highlight' as const, verseStart: 19119105, verseEnd: 19119105, color: 'blue' },
  ];
  const texts: Record<number, string> = { 43003016: 'For God so loved the world', 19119105: 'Your word is a lamp to my feet' };
  const find = (q: string, inScope?: (id: number) => boolean) =>
    matchMarks(marks, q, (id) => texts[id], (id) => (id === 43003016 ? 'John 3:16' : 'Psalm 119:105'), inScope);
  it('matches verse text, label and reference, in verse order (highlight before bookmark)', () => {
    expect(find('loved').map((m) => m.id)).toEqual(['h1', '43003016']);
    expect(find('favourite').map((m) => m.id)).toEqual(['43003016']);
    expect(find('psalm').map((m) => m.id)).toEqual(['h2']);
    expect(find('lamp feet')[0]?.text).toContain(`${O}lamp${C}`);
  });
  it('honours the scope', () => {
    expect(find('word', (id) => id < 40_000_000).map((m) => m.id)).toEqual(['h2']);
  });
});

describe('mergeResults', () => {
  const verses: VerseHit[] = [{ id: 1001001, text: 'a' }];
  const notes: NoteHit[] = [1, 2, 3, 4, 5].map((i) => ({ id: String(i), title: 't', snippet: '', kind: 'free', tags: [] }));
  const marks: MarkHit[] = [{ id: 'm', type: 'highlight', verseStart: 1, verseEnd: 1, text: '' }];
  const words = [{ strongs: 'G26', lemma: 'ἀγάπη', translit: 'agape', definition: 'love' }];
  const input = { reference: 'ref', strongs: { code: 'G26', count: 116 }, words, notes, marks, verses };

  it('All: caps secondary sections at three and reports how many more', () => {
    const r = mergeResults(input, 'all');
    expect(r.notes).toHaveLength(3);
    expect(r.more).toEqual({ words: 0, books: 0, notes: 2, marks: 0 });
    expect(r.verses).toBe(verses);
    expect(r.reference).toBe('ref');
    expect(r.strongs).toEqual({ code: 'G26', count: 116 });
  });
  it('a specific tab shows only its kind, uncapped', () => {
    const n = mergeResults(input, 'notes');
    expect(n.notes).toHaveLength(5);
    expect(n.verses).toEqual([]);
    expect(n.marks).toEqual([]);
    expect(n.strongs).toBeUndefined();
    expect(n.reference).toBe('ref');
    expect(mergeResults(input, 'verses').notes).toEqual([]);
    expect(mergeResults(input, 'words').words).toBe(words);
  });
  it('isEmpty', () => {
    expect(isEmpty(mergeResults({ words: [], notes: [], marks: [], verses: [] }, 'all'))).toBe(true);
    expect(isEmpty(mergeResults({ reference: 'r', words: [], notes: [], marks: [], verses: [] }, 'all'))).toBe(false);
  });
});

describe('recordRecent', () => {
  it('puts the newest first, removes case-insensitive duplicates and caps the list', () => {
    expect(recordRecent(['b', 'a'], '  A  ')).toEqual(['A', 'b']);
    expect(recordRecent(['b'], '  ')).toEqual(['b']);
    expect(recordRecent(['1', '2', '3'], '4', 3)).toEqual(['4', '1', '2']);
    expect(recordRecent([], 'two   words')).toEqual(['two words']);
  });
});
