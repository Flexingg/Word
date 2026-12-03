import { describe, expect, it } from 'vitest';
import { booksWithNotes, dayTitle, displayTitle, filterNotes, isoDay, NO_FILTER, tagCounts, timeline, type ListNote } from './filters';

const n = (id: string, o: Partial<ListNote> = {}): ListNote => ({
  id,
  kind: 'free',
  title: id,
  bodyMd: '',
  tags: [],
  updated: new Date(2026, 11, 3, 10),
  ...o,
});
const NOW = new Date(2026, 11, 3, 15);
const list: ListNote[] = [
  n('a', { kind: 'verse', anchorStart: 43003016, tags: ['Faith', 'love'], bodyMd: 'God so loved', updated: new Date(2026, 11, 3, 9) }),
  n('b', { kind: 'chapter', anchorStart: 19023000, tags: ['faith'], updated: new Date(2026, 11, 1) }),
  n('c', { kind: 'day', day: '2026-11-20', updated: new Date(2026, 10, 20) }),
  n('d', { updated: new Date(2025, 2, 5), bodyMd: 'Old sermon' }),
];

describe('filters', () => {
  it('sorts by updated desc and filters by kind, tag, book, query', () => {
    expect(filterNotes(list, NO_FILTER).map((x) => x.id)).toEqual(['a', 'b', 'c', 'd']);
    expect(filterNotes(list, { ...NO_FILTER, kind: 'verse' }).map((x) => x.id)).toEqual(['a']);
    expect(filterNotes(list, { ...NO_FILTER, tag: 'FAITH' }).map((x) => x.id)).toEqual(['a', 'b']);
    expect(filterNotes(list, { ...NO_FILTER, book: 19 }).map((x) => x.id)).toEqual(['b']);
    expect(filterNotes(list, { ...NO_FILTER, query: 'loved god' }).map((x) => x.id)).toEqual(['a']);
    expect(filterNotes(list, { ...NO_FILTER, query: 'john 3' }).map((x) => x.id)).toEqual(['a']);
    expect(filterNotes(list, { ...NO_FILTER, kind: 'verse', tag: 'nope' })).toEqual([]);
  });

  it('counts tags case-insensitively and lists books', () => {
    expect(tagCounts(list)).toEqual([
      { tag: 'Faith', count: 2 },
      { tag: 'love', count: 1 },
    ]);
    expect(booksWithNotes(list).map((b) => [b.book, b.name, b.count])).toEqual([[19, 'Psalms', 1], [43, 'John', 1]]);
  });

  it('groups into Today / This week / months', () => {
    const g = timeline(filterNotes(list, NO_FILTER), NOW);
    expect(g.map((x) => x.title)).toEqual(['Today', 'This week', 'November', 'March 2025']);
    expect(g[0]!.notes.map((x) => x.id)).toEqual(['a']);
    expect(g[1]!.notes.map((x) => x.id)).toEqual(['b']);
  });

  it('titles and dates', () => {
    expect(displayTitle(n('x', { title: '', anchorStart: 43003016, anchorEnd: 43003018 }))).toBe('John 3:16-18');
    expect(displayTitle(n('x', { title: '', bodyMd: '# Hi there' }))).toBe('Hi there');
    expect(displayTitle(n('x', { title: '' }))).toBe('Untitled note');
    expect(isoDay(new Date(2026, 0, 5))).toBe('2026-01-05');
    expect(dayTitle('2026-11-09')).toBe('Journal - Monday, November 9');
  });
});
