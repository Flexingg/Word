import { describe, expect, it } from 'vitest';
import { bookEntries, chapterList, PassageIndex, snippet, type IndexableNote } from './passageNotes';

const note = (o: Partial<IndexableNote> & { id: string }): IndexableNote => ({ kind: 'free', title: '', bodyMd: '', updated: 1, ...o });

describe('PassageIndex', () => {
  const notes = [
    note({ id: 'v', kind: 'verse', title: 'Love', bodyMd: '# Heading\n\nbody', anchorStart: 43003016, anchorEnd: 43003016, updated: 5 }),
    note({ id: 'c', kind: 'chapter', anchorStart: 43003000, anchorEnd: 43004999, updated: 9 }),
    note({ id: 'm', bodyMd: 'compare with John 3 and Psalm 23', updated: 7 }),
    note({ id: 'd', kind: 'day', anchorStart: 43003001, anchorEnd: 43003001 }),
    note({ id: 'free', bodyMd: 'nothing here' }),
  ];
  const idx = PassageIndex.build(notes);

  it('lists anchored notes before mentions, newest first', () => {
    expect(idx.notesIn(43, 3).map((n) => [n.id, n.anchored])).toEqual([
      ['c', true],
      ['v', true],
      ['m', false],
    ]);
  });
  it('a chapter run reaches each chapter; a dated note anchors nowhere', () => {
    expect(idx.notesIn(43, 4).map((n) => n.id)).toEqual(['c']);
    expect(idx.notesIn(43, 3).some((n) => n.id === 'd')).toBe(false);
  });
  it('mentions reach other books and are counted once per book', () => {
    expect(idx.notesIn(19, 23).map((n) => n.id)).toEqual(['m']);
    expect(idx.countIn(43)).toBe(3);
    expect(idx.countIn(1)).toBe(0);
  });
  it('bookEntries lists each note once with its reach', () => {
    const e = bookEntries(idx, 43);
    expect(e.map((x) => [x.note.id, x.reach])).toEqual([
      ['c', 'Chapters 3-4'],
      ['v', 'Chapter 3'],
      ['m', 'Chapter 3'],
    ]);
  });
});

describe('helpers', () => {
  it('chapterList compresses runs', () => expect(chapterList([1, 2, 3, 5, 7, 8])).toBe('1-3, 5, 7-8'));
  it('snippet skips markdown markers and truncates', () => {
    expect(snippet('# Title\n\n> quote')).toBe('Title');
    expect(snippet('x'.repeat(200)).length).toBe(120);
    expect(snippet('')).toBe('');
  });
});
