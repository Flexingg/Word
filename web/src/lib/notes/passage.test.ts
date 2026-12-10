import { describe, expect, it } from 'vitest';
import { parseReference } from '../bible';
import { WikiIndex } from './wikiIndex';
import { anchorOf, chapterCount, detached, linkPicks, tagPicks } from './passage';
import { appParser } from './wikiSyntax';

const anchor = (s: string) => anchorOf(parseReference(s)!);

describe('anchorOf (Android attach)', () => {
  it('verses start at the verse, chapters at verse 0', () => {
    expect(anchor('John 3:16')).toEqual({ start: 43003016, end: 43003016, kind: 'verse' });
    expect(anchor('John 3:16-18')).toEqual({ start: 43003016, end: 43003018, kind: 'verse' });
    expect(anchor('John 3')).toEqual({ start: 43003000, end: 43003000, kind: 'chapter' });
  });
  it('a run of chapters ends at verse 999 of the last', () => {
    const a = anchor('Genesis 1-9');
    expect(a).toEqual({ start: 1001000, end: 1009999, kind: 'chapter' });
    expect(chapterCount(a.start, a.end)).toBe(9);
    expect(chapterCount(43003000, 43003000)).toBe(1);
  });
  it('a verse range across chapters', () => {
    expect(anchor('John 3:16-4:2')).toEqual({ start: 43003016, end: 43004002, kind: 'verse' });
  });
  it('detaching keeps dated kinds only', () => {
    expect(detached('verse').kind).toBe('free');
    expect(detached('chapter').kind).toBe('free');
    expect(detached('book').kind).toBe('free');
    expect(detached('day').kind).toBe('day');
    expect(detached('plan').kind).toBe('plan');
  });
});

describe('autocomplete picks', () => {
  const index = WikiIndex.build(
    [
      { id: 'g', title: 'Grace', body: '# Definition\n## Examples\n#theme/grace [[Hope]]', tags: [], updated: 2 },
      { id: 'f', title: 'Faith', body: 'x', tags: ['virtue'], updated: 1 },
    ],
    appParser,
  );
  it('notes, topics and a verse once the query parses', () => {
    expect(linkPicks(index, 'gra', appParser).map((p) => p.insert)).toEqual(['[[Grace]]']);
    expect(linkPicks(index, 'hop', appParser)[0]).toMatchObject({ kind: 'topic', insert: '[[Hope]]' });
    const v = linkPicks(index, 'John 3:16', appParser)[0]!;
    expect(v).toMatchObject({ kind: 'verse', label: 'John 3:16', insert: '[[John 3#16]]' });
  });
  it('headings of a note after #', () => {
    expect(linkPicks(index, 'Grace#', appParser).map((p) => p.insert)).toEqual(['[[Grace#Definition]]', '[[Grace#Examples]]']);
    expect(linkPicks(index, 'grace#exa', appParser).map((p) => p.insert)).toEqual(['[[Grace#Examples]]']);
  });
  it('tags insert with a trailing space', () => {
    expect(tagPicks(index, 'th').map((p) => p.insert)).toEqual(['#theme/grace ']);
  });
});
