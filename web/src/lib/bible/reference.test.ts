import { describe, expect, it } from 'vitest';
import { BookTable, bookParam, books, resolveBookParam, type Book } from './books';
import {
  ReferenceParser,
  findReferences,
  formatPassage,
  formatReference,
  formatSelection,
  formatVerseId,
  formatVerseList,
  parseReference,
  parseStrongs,
  parseWikilink,
  readPath,
  refRange,
} from './reference';
import { END_OF_CHAPTER, chapterId, chapterIdOf, decodeChapterId, decodeVerseId, isChapterAnchor, isChapterEnd, isValidVerseId, verseId } from './verseId';

// The same mini table the Android ReferenceParserTest uses (so behaviour is pinned to the same fixtures).
function book(id: number, name: string, abbrev: string, ...aliases: string[]): Book {
  return { id, osis: abbrev, name, abbrev, testament: id <= 39 ? 'OT' : 'NT', chapters: 1, aliases, verses: [1] };
}
const mini = new BookTable([
  book(19, 'Psalms', 'Ps', 'Ps', 'Psalm', 'Psa'),
  book(22, 'Song of Solomon', 'Song', 'Song', 'Song of Songs', 'SoS'),
  book(43, 'John', 'John', 'John', 'Jn', 'Jhn'),
  book(45, 'Romans', 'Rom', 'Rom', 'Ro'),
  book(46, '1 Corinthians', '1 Cor', '1Cor', '1 Cor', '1Co', 'First Corinthians', 'I Corinthians'),
  book(62, '1 John', '1 Jn', '1John', '1 Jn', '1Jn'),
  book(50, 'Philippians', 'Php', 'Phil', 'Php'),
  book(57, 'Philemon', 'Phm', 'Phlm', 'Phm'),
]);
const p = new ReferenceParser(mini);
const parse = (s: string) => p.parse(s);

describe('parseReference (Android fixtures)', () => {
  it('parses verses, aliases and ranges', () => {
    expect(parse('John 3:16')).toEqual({ book: 43, chapter: 3, verseStart: 16 });
    expect(parse('jn 3:16')).toEqual({ book: 43, chapter: 3, verseStart: 16 });
    expect(parse('jn 3:16-18')).toEqual({ book: 43, chapter: 3, verseStart: 16, verseEnd: 18 });
    expect(parse('John 3:16 – 18')).toEqual({ book: 43, chapter: 3, verseStart: 16, verseEnd: 18 });
  });
  it('handles numbered books, compact and space separated forms', () => {
    expect(parse('1 Cor 13')).toEqual({ book: 46, chapter: 13 });
    expect(parse('1co13:4')).toEqual({ book: 46, chapter: 13, verseStart: 4 });
    expect(parse('Ps 23')).toEqual({ book: 19, chapter: 23 });
    expect(parse('rom 8 28')).toEqual({ book: 45, chapter: 8, verseStart: 28 });
    expect(parse('Song of Songs 2:1')).toEqual({ book: 22, chapter: 2, verseStart: 1 });
    expect(parse('I Corinthians 13')).toEqual({ book: 46, chapter: 13 });
    expect(parse('first john 1:9')).toEqual({ book: 62, chapter: 1, verseStart: 9 });
    expect(parse('1 Cor. 13.1')).toEqual({ book: 46, chapter: 13, verseStart: 1 });
  });
  it('treats a bare book as chapter one and accepts unique prefixes', () => {
    expect(parse('John')).toEqual({ book: 43, chapter: 1 });
    expect(parse('roma 8')).toEqual({ book: 45, chapter: 8 });
    expect(parse('phi 2')).toBeUndefined();
  });
  it('is case and whitespace tolerant', () => {
    expect(parse('  JOHN   3 : 16 ')).toEqual({ book: 43, chapter: 3, verseStart: 16 });
  });
  it('drops reversed ranges', () => {
    expect(parse('john 3:16-10')).toEqual({ book: 43, chapter: 3, verseStart: 16 });
  });
  it('rejects non references', () => {
    for (const s of ['love', 'for god so loved', '', '3:16', 'G26', 'john 0']) expect(parse(s), s).toBeUndefined();
  });
  it('parses chapter ranges and cross-chapter verse ranges', () => {
    const want = { book: 19, chapter: 23, endChapter: 25 };
    for (const s of ['Psalm 23-25', 'ps 23 - 25', 'Psalms 23–25', 'Psalm 23—25']) expect(parse(s), s).toEqual(want);
    expect(parse('john 3-4')).toEqual({ book: 43, chapter: 3, endChapter: 4 });
    expect(parse('Psalm 25-23')).toEqual({ book: 19, chapter: 25 });
    expect(parse('Psalm 23-23')).toEqual({ book: 19, chapter: 23 });
    expect(parse('John 3:16-4:2')).toEqual({ book: 43, chapter: 3, verseStart: 16, verseEnd: 2, endChapter: 4 });
    expect(parse('jn 3:16 – 4:2')).toEqual({ book: 43, chapter: 3, verseStart: 16, verseEnd: 2, endChapter: 4 });
    expect(parse('John 3:16-2:5')).toEqual({ book: 43, chapter: 3, verseStart: 16 });
  });
});

describe('findReferences', () => {
  const scan = (t: string) => p.findReferences(t).map((f) => [t.slice(f.start, f.end), f.ref] as const);
  it('finds several references in text', () => {
    expect(scan('See John 3:16, Jn 3:16-18 and 1 Cor 13 today.')).toEqual([
      ['John 3:16', { book: 43, chapter: 3, verseStart: 16 }],
      ['Jn 3:16-18', { book: 43, chapter: 3, verseStart: 16, verseEnd: 18 }],
      ['1 Cor 13', { book: 46, chapter: 13 }],
    ]);
  });
  it('reports offsets', () => {
    const f = p.findReferences('x John 3:16-18!');
    expect(f).toHaveLength(1);
    expect([f[0]?.start, f[0]?.end]).toEqual([2, 14]);
  });
  it('handles multi-word and numbered books', () => {
    expect(scan('Read Song of Songs 2:1 now')).toEqual([['Song of Songs 2:1', { book: 22, chapter: 2, verseStart: 1 }]]);
    expect(scan('as in 1 John 3:16')).toEqual([['1 John 3:16', { book: 62, chapter: 3, verseStart: 16 }]]);
  });
  it('ignores plain numbers and unknown words', () => {
    expect(scan('I have 3 apples and Tuesday 5 pm, 10:30 meeting')).toEqual([]);
    expect(scan('in 3 days')).toEqual([]);
    expect(scan('John 0')).toEqual([]);
  });
  it('copes with punctuation and dots', () => {
    expect(scan('(John 3:16)')).toEqual([['John 3:16', { book: 43, chapter: 3, verseStart: 16 }]]);
    expect(scan('Jn. 3:16.')).toEqual([['Jn. 3:16', { book: 43, chapter: 3, verseStart: 16 }]]);
  });
  it('finds chapter ranges and cross-chapter verses', () => {
    expect(scan('Read Psalm 23-25, then John 3:16-4:2 and 1 Cor 13 for tonight.')).toEqual([
      ['Psalm 23-25', { book: 19, chapter: 23, endChapter: 25 }],
      ['John 3:16-4:2', { book: 43, chapter: 3, verseStart: 16, verseEnd: 2, endChapter: 4 }],
      ['1 Cor 13', { book: 46, chapter: 13 }],
    ]);
    expect(scan('Psalm 23 and 25 sheep')).toEqual([['Psalm 23', { book: 19, chapter: 23 }]]);
    expect(scan('Psalm 25-23')).toEqual([['Psalm 25', { book: 19, chapter: 25 }]]);
  });
});

describe('parseWikilink', () => {
  it('parses our export format', () => {
    expect(p.parseWikilink('John 3#16')).toEqual({ book: 43, chapter: 3, verseStart: 16 });
    expect(p.parseWikilink('John 3#16-18')).toEqual({ book: 43, chapter: 3, verseStart: 16, verseEnd: 18 });
    expect(p.parseWikilink('John 3')).toEqual({ book: 43, chapter: 3 });
    expect(p.parseWikilink('1 Cor 13#4')).toEqual({ book: 46, chapter: 13, verseStart: 4 });
    expect(p.parseWikilink('Psalm 23-25')).toEqual({ book: 19, chapter: 23, endChapter: 25 });
    for (const s of ['G26', 'My note', 'John#16']) expect(p.parseWikilink(s), s).toBeUndefined();
  });
});

describe('with the real book table', () => {
  it('knows 66 books and 1,189 chapters', () => {
    expect(books.books).toHaveLength(66);
    expect(books.totalChapters()).toBe(1189);
    expect(books.verseCount(43, 3)).toBe(36);
    expect(books.books.reduce((n, b) => n + b.verses.reduce((a, c) => a + c, 0), 0)).toBe(31102);
  });
  it('resolves every alias, name, abbreviation and OSIS id back to its own book', () => {
    for (const b of books.books) {
      for (const a of [...b.aliases, b.name, b.abbrev, b.osis]) {
        const r = parseReference(`${a} 1`);
        expect(r, `${b.name}: ${a}`).toEqual({ book: b.id, chapter: 1 });
      }
    }
  });
  it('parses common spellings', () => {
    expect(parseReference('jn 3:16-18')).toEqual({ book: 43, chapter: 3, verseStart: 16, verseEnd: 18 });
    expect(parseReference('rom 8 28')).toEqual({ book: 45, chapter: 8, verseStart: 28 });
    expect(parseReference('Genesis 1')).toEqual({ book: 1, chapter: 1 });
    expect(parseReference('Gen 1-9')).toEqual({ book: 1, chapter: 1, endChapter: 9 });
    expect(parseReference('1 Cor 13:4-7')).toEqual({ book: 46, chapter: 13, verseStart: 4, verseEnd: 7 });
    expect(parseReference('2 tim 3:16')).toEqual({ book: 55, chapter: 3, verseStart: 16 });
    expect(parseReference('Song of Songs 2:1')).toEqual({ book: 22, chapter: 2, verseStart: 1 });
    expect(parseReference('Psalm 119:105')).toEqual({ book: 19, chapter: 119, verseStart: 105 });
    expect(parseReference('Rev 22:21')).toEqual({ book: 66, chapter: 22, verseStart: 21 });
    expect(parseReference('not a verse')).toBeUndefined();
  });
  it('find helpers use the bundled table', () => {
    expect(findReferences('Pray Ps 23 and Phil 4:6-7.').map((f) => f.ref)).toEqual([
      { book: 19, chapter: 23 },
      { book: 50, chapter: 4, verseStart: 6, verseEnd: 7 },
    ]);
    expect(parseWikilink('John 3#16')).toEqual({ book: 43, chapter: 3, verseStart: 16 });
  });
  it('navigates chapters across books', () => {
    expect(books.nextChapter(1, 50)).toEqual({ book: 2, chapter: 1 });
    expect(books.prevChapter(2, 1)).toEqual({ book: 1, chapter: 50 });
    expect(books.nextChapter(66, 22)).toBeNull();
    expect(books.prevChapter(1, 1)).toBeNull();
  });
  it('round-trips route params', () => {
    expect(bookParam(43)).toBe('john');
    expect(bookParam(46)).toBe('1cor');
    for (const b of books.books) expect(resolveBookParam(bookParam(b.id))?.id).toBe(b.id);
    expect(resolveBookParam('43')?.id).toBe(43);
    expect(resolveBookParam('nope')).toBeUndefined();
    expect(readPath({ book: 43, chapter: 3, verse: 16 })).toBe('/read/john/3?v=16');
  });
});

describe('formatting and ranges', () => {
  it('formats references', () => {
    expect(formatReference({ book: 43, chapter: 3, verseStart: 16 })).toBe('John 3:16');
    expect(formatReference({ book: 43, chapter: 3, verseStart: 16, verseEnd: 18 })).toBe('John 3:16-18');
    expect(formatReference({ book: 43, chapter: 3 })).toBe('John 3');
    expect(formatReference({ book: 1, chapter: 1, endChapter: 9 })).toBe('Genesis 1-9');
    expect(formatReference({ book: 43, chapter: 3, verseStart: 16, verseEnd: 2, endChapter: 4 })).toBe('John 3:16-4:2');
    expect(formatPassage('John', 3, 16, 16)).toBe('John 3:16');
  });
  it('round-trips format then parse', () => {
    for (const s of ['John 3:16', 'John 3:16-18', 'Genesis 1', 'Genesis 1-9', 'John 3:16-4:2', '1 Corinthians 13:4-7']) {
      expect(formatReference(parseReference(s)!)).toBe(s);
    }
  });
  it('lists verses and selections', () => {
    expect(formatVerseList([20, 16, 17, 18, 16])).toBe('16-18, 20');
    expect(formatVerseList([])).toBe('');
    expect(formatSelection([43003016, 43003017, 43003018, 43003020, 45008028])).toBe('John 3:16-18, 20; Romans 8:28');
    expect(formatVerseId(43003016)).toBe('John 3:16');
  });
  it('computes verse ranges', () => {
    expect(refRange({ book: 43, chapter: 3, verseStart: 16 })).toEqual({ start: 43003016, end: 43003016 });
    expect(refRange({ book: 43, chapter: 3, verseStart: 16, verseEnd: 18 })).toEqual({ start: 43003016, end: 43003018 });
    expect(refRange({ book: 43, chapter: 3 })).toEqual({ start: 43003001, end: 43003036 });
    expect(refRange({ book: 19, chapter: 23, endChapter: 25 })).toEqual({ start: 19023001, end: 19025022 });
    expect(refRange({ book: 43, chapter: 3, verseStart: 16, verseEnd: 2, endChapter: 4 })).toEqual({ start: 43003016, end: 43004002 });
  });
  it('parses Strong\'s codes', () => {
    expect(parseStrongs('g26')).toBe('G26');
    expect(parseStrongs(' H2617a ')).toBe('H2617a');
    expect(parseStrongs('G0026')).toBe('G26');
    expect(parseStrongs('john')).toBeUndefined();
  });
});

describe('verse ids', () => {
  it('encodes and decodes BBCCCVVV', () => {
    expect(verseId(43, 3, 16)).toBe(43003016);
    expect(decodeVerseId(43003016)).toEqual({ book: 43, chapter: 3, verse: 16 });
    expect(decodeVerseId(1001001)).toEqual({ book: 1, chapter: 1, verse: 1 });
    expect(decodeVerseId(66022021)).toEqual({ book: 66, chapter: 22, verse: 21 });
  });
  it('handles chapter ids, anchors and the end marker', () => {
    expect(chapterId(43, 3)).toBe(43003);
    expect(decodeChapterId(43003)).toEqual({ book: 43, chapter: 3 });
    expect(chapterIdOf(43003016)).toBe(43003);
    expect(isChapterAnchor(verseId(43, 3, 0))).toBe(true);
    expect(isChapterEnd(verseId(43, 3, END_OF_CHAPTER))).toBe(true);
    expect(isChapterEnd(43003016)).toBe(false);
    expect(isValidVerseId(43003016)).toBe(true);
    expect(isValidVerseId(3016)).toBe(false);
    expect(isValidVerseId('x')).toBe(false);
    expect(verseId(1, 1, 1) < verseId(1, 1, END_OF_CHAPTER)).toBe(true);
  });
});
