import { BookTable, books as defaultBooks, normalizeAlias } from './books';
import { END_OF_CHAPTER, verseId, type VerseId } from './verseId';

/**
 * A parsed scripture reference. `verseStart`/`verseEnd` are undefined for whole-chapter references.
 * A reference can span chapters of one book: `endChapter` is the last chapter. `Genesis 1-9` is chapter 1 with
 * `endChapter = 9` and no verses; `John 3:16-4:2` is chapter 3, verse 16 to `endChapter` 4, `verseEnd` 2.
 * Port of Android `core/model/ReferenceParser.kt` (same grammar, same aliases).
 */
export interface BibleRef {
  book: number;
  chapter: number;
  verseStart?: number;
  verseEnd?: number;
  endChapter?: number;
}

/** First/last verse id covered, inclusive. Whole chapters run 1 .. last verse of the (last) chapter. */
export interface VerseRange {
  start: VerseId;
  end: VerseId;
}

export interface FoundReference {
  /** Start offset in the text. */
  start: number;
  /** End offset (exclusive). */
  end: number;
  ref: BibleRef;
}

const ORDINALS: Record<string, number> = { i: 1, ii: 2, iii: 3, '1st': 1, '2nd': 2, '3rd': 3, first: 1, second: 2, third: 3 };

// book part (optional leading digit, words), chapter, verse, verse end, end chapter
const PATTERN =
  /^((?:[1-3]\s?)?[a-z][a-z.]*(?:\s[a-z.]+)*)\.?\s*(?:(\d{1,3})(?:\s*[:.]\s*|\s+)?(\d{1,3})?(?:\s*-\s*(\d{1,3})(?:\s*:\s*(\d{1,3}))?)?)?$/;

// chapter, then either ":verse[-verse|-chapter:verse]" or "-lastChapter"
const NUMBERS =
  /(?<![\d:])(\d{1,3})(?:\s*:\s*(\d{1,3})(?:\s*[-–—]\s*(\d{1,3})(?:\s*:\s*(\d{1,3}))?)?|\s*[-–—]\s*(\d{1,3}))?(?![\d])/g;

const VERSE_FRAGMENT = /^(\d{1,3})(?:\s*[-–]\s*(\d{1,3}))?$/;
const ENDS_WITH_DIGIT = /\d$/;

const int = (s: string | undefined): number | undefined => (s === undefined || s === '' ? undefined : Number.parseInt(s, 10));

function clean(ref: BibleRef): BibleRef {
  const out: BibleRef = { book: ref.book, chapter: ref.chapter };
  if (ref.verseStart !== undefined) out.verseStart = ref.verseStart;
  if (ref.verseEnd !== undefined) out.verseEnd = ref.verseEnd;
  if (ref.endChapter !== undefined) out.endChapter = ref.endChapter;
  return out;
}

export class ReferenceParser {
  private readonly aliases: ReadonlyMap<string, number>;
  private readonly sorted: [string, number][];

  constructor(readonly table: BookTable = defaultBooks) {
    this.aliases = table.aliases;
    this.sorted = [...table.aliases];
  }

  /** Parses `input`; undefined when it is not a reference. A bare book name means chapter 1. */
  parse(input: string): BibleRef | undefined {
    const s = input.trim().toLowerCase().replace(/[–—]/g, '-').replace(/\s+/g, ' ');
    if (!s) return undefined;
    const m = PATTERN.exec(s);
    if (!m) return undefined;
    const chapter = int(m[2]);
    const v1 = int(m[3]);
    const v2 = int(m[4]);
    const v3 = int(m[5]);

    const key = this.normalizeBookPart(m[1] ?? '');
    const book = this.aliases.get(key) ?? (chapter !== undefined ? this.uniquePrefix(key) : undefined);
    if (book === undefined) return undefined;
    if (chapter === undefined) return { book, chapter: 1 };
    if (chapter === 0) return undefined;
    // "Genesis 1-9": no verse, so the number after the dash is the last chapter.
    if (v1 === undefined) return clean({ book, chapter, endChapter: v2 !== undefined && v2 > chapter ? v2 : undefined });
    if (v1 === 0) return undefined;
    // "John 3:16-4:2": verse range running into a later chapter.
    if (v2 !== undefined && v3 !== undefined && v2 > chapter && v3 > 0) {
      return { book, chapter, verseStart: v1, verseEnd: v3, endChapter: v2 };
    }
    return clean({ book, chapter, verseStart: v1, verseEnd: v2 !== undefined && v2 > v1 ? v2 : undefined });
  }

  /**
   * Parses a wikilink target such as `John 3#16`, `John 3#16-18` or `John 3` (our Markdown export format).
   * Undefined if it is not a scripture reference.
   */
  parseWikilink(target: string): BibleRef | undefined {
    const t = target.trim();
    const hash = t.indexOf('#');
    if (hash < 0) {
      const r = this.parse(t);
      return r && r.verseStart === undefined && ENDS_WITH_DIGIT.test(t) ? r : undefined;
    }
    const headText = t.slice(0, hash).trim();
    if (!ENDS_WITH_DIGIT.test(headText)) return undefined;
    const head = this.parse(headText);
    if (!head || head.verseStart !== undefined) return undefined;
    const m = VERSE_FRAGMENT.exec(t.slice(hash + 1).trim());
    if (!m) return undefined;
    const v1 = Number.parseInt(m[1] ?? '', 10);
    const v2 = int(m[2]);
    if (v1 === 0) return undefined;
    return clean({ book: head.book, chapter: head.chapter, verseStart: v1, verseEnd: v2 !== undefined && v2 > v1 ? v2 : undefined });
  }

  /**
   * Finds scripture references inside free text, e.g. "see John 3:16, Jn 3:16-18 and 1 Cor 13". A reference is a
   * book name or alias (matched exactly, longest first, so "in 3" is not Isaiah) directly followed by `chapter`,
   * `chapter:verse` or `chapter:verse-verse`.
   */
  findReferences(text: string): FoundReference[] {
    const out: FoundReference[] = [];
    let searchFrom = 0;
    for (const m of text.matchAll(NUMBERS)) {
      const numStart = m.index ?? 0;
      if (numStart < searchFrom) continue;
      const book = this.bookBefore(text, numStart, searchFrom);
      if (!book) continue;
      const chapter = Number.parseInt(m[1] ?? '', 10);
      if (chapter === 0) continue;
      const v1 = int(m[2]);
      if (v1 === 0) continue;
      const second = int(m[3]);
      const endVerse = int(m[4]);
      const chapterEnd = int(m[5]);
      let ref: BibleRef;
      if (v1 !== undefined && second !== undefined && endVerse !== undefined && second > chapter && endVerse > 0) {
        ref = { book: book.book, chapter, verseStart: v1, verseEnd: endVerse, endChapter: second }; // John 3:16-4:2
      } else if (v1 === undefined && chapterEnd !== undefined && chapterEnd > chapter) {
        ref = { book: book.book, chapter, endChapter: chapterEnd }; // Genesis 1-9
      } else {
        ref = clean({
          book: book.book,
          chapter,
          verseStart: v1,
          verseEnd: v1 !== undefined && second !== undefined && second > v1 ? second : undefined,
        });
      }
      const matchEnd = numStart + m[0].length; // exclusive
      // A reversed chapter range ("Genesis 9-1") keeps only its first chapter: end the match before the dash.
      const end = v1 === undefined && chapterEnd !== undefined && ref.endChapter === undefined ? numStart + (m[1] ?? '').length : matchEnd;
      out.push({ start: book.start, end, ref });
      searchFrom = end;
    }
    return out;
  }

  /** Longest run of up to 5 words ending right before `numStart` that is a known book name. */
  private bookBefore(text: string, numStart: number, lowerBound: number): { start: number; book: number } | undefined {
    let end = numStart;
    while (end > lowerBound && text[end - 1] === ' ') end--;
    if (end <= lowerBound) return undefined;
    const starts: number[] = [];
    let i = end;
    while (i > lowerBound && starts.length < 5) {
      let s = i;
      while (s > lowerBound && !/\s/.test(text[s - 1] ?? '')) s--;
      starts.push(s);
      i = s;
      while (i > lowerBound && /\s/.test(text[i - 1] ?? '')) i--;
    }
    for (const s0 of [...starts].reverse()) {
      // longest candidate first
      let s = s0;
      while (s < end && !/[\p{L}\p{N}]/u.test(text[s] ?? '')) s++;
      const cand = text.slice(s, end).trimEnd();
      if (cand.length < 2 || !/[\p{L}\p{N}]/u.test(cand[0] ?? '')) continue;
      if (!/\p{L}/u.test(cand)) continue;
      const key = this.normalizeBookPart(cand.toLowerCase().replace(/\s+/g, ' '));
      const id = this.aliases.get(key);
      if (id !== undefined) return { start: s, book: id };
    }
    return undefined;
  }

  private uniquePrefix(key: string): number | undefined {
    if (key.length < 3) return undefined;
    const ids = new Set(this.sorted.filter(([a]) => a.startsWith(key)).map(([, id]) => id));
    return ids.size === 1 ? [...ids][0] : undefined;
  }

  private normalizeBookPart(part: string): string {
    const words = part.trim().split(' ').filter(Boolean);
    if (words.length > 1) {
      const ord = ORDINALS[(words[0] ?? '').replace(/\.+$/, '')];
      if (ord !== undefined) words[0] = String(ord);
    } else if (words.length === 1) {
      // "iijohn", "ijohn" style
      const w = words[0] ?? '';
      for (const [roman, n] of [['iii', 3], ['ii', 2], ['i', 1]] as const) {
        if (w.length > roman.length + 2 && w.startsWith(roman) && !this.aliases.has(normalizeAlias(w))) {
          const cand = String(n) + w.slice(roman.length);
          if (this.aliases.has(cand)) return cand;
        }
      }
    }
    return normalizeAlias(words.join(''));
  }
}

const defaultParser = new ReferenceParser(defaultBooks);

/**
 * Parses "jn 3:16-18", "rom 8 28", "Genesis 1", "1 Cor 13", "Song of Songs 2:1", "Gen 1-9", "John 3:16-4:2".
 * Uses the bundled book table unless a parser/table is passed.
 */
export function parseReference(input: string, parser: ReferenceParser = defaultParser): BibleRef | undefined {
  return parser.parse(input);
}

export function parseWikilink(target: string, parser: ReferenceParser = defaultParser): BibleRef | undefined {
  return parser.parseWikilink(target);
}

export function findReferences(text: string, parser: ReferenceParser = defaultParser): FoundReference[] {
  return parser.findReferences(text);
}

/** The verse range a reference covers (whole chapters run from verse 1 to the chapter's last verse). */
export function refRange(ref: BibleRef, table: BookTable = defaultBooks): VerseRange {
  const lastChapter = ref.endChapter ?? ref.chapter;
  const start = verseId(ref.book, ref.chapter, ref.verseStart ?? 1);
  let endVerse: number;
  if (ref.verseEnd !== undefined) endVerse = ref.verseEnd;
  else if (ref.verseStart !== undefined && ref.endChapter === undefined) endVerse = ref.verseStart;
  else endVerse = table.verseCount(ref.book, lastChapter) || END_OF_CHAPTER;
  return { start, end: verseId(ref.book, lastChapter, endVerse) };
}

/** True when the reference covers more than one chapter. */
export function spansChapters(ref: BibleRef): boolean {
  return ref.endChapter !== undefined && ref.endChapter > ref.chapter;
}

/** "John 3:16", "John 3:16-18", "John 3", "Genesis 1-9" or "John 3:16-4:2". */
export function formatReference(ref: BibleRef, table: BookTable = defaultBooks): string {
  const name = table.name(ref.book);
  if (ref.verseStart === undefined) {
    return ref.endChapter !== undefined && ref.endChapter > ref.chapter
      ? `${name} ${ref.chapter}-${ref.endChapter}`
      : `${name} ${ref.chapter}`;
  }
  if (ref.endChapter !== undefined && ref.endChapter > ref.chapter && ref.verseEnd !== undefined) {
    return `${name} ${ref.chapter}:${ref.verseStart}-${ref.endChapter}:${ref.verseEnd}`;
  }
  if (ref.verseEnd === undefined || ref.verseEnd <= ref.verseStart) return `${name} ${ref.chapter}:${ref.verseStart}`;
  return `${name} ${ref.chapter}:${ref.verseStart}-${ref.verseEnd}`;
}

/** Android `ReferenceFormatter.format(bookName, chapter, verseStart, verseEnd)`. */
export function formatPassage(bookName: string, chapter: number, verseStart?: number, verseEnd?: number): string {
  if (verseStart === undefined) return `${bookName} ${chapter}`;
  if (verseEnd === undefined || verseEnd <= verseStart) return `${bookName} ${chapter}:${verseStart}`;
  return `${bookName} ${chapter}:${verseStart}-${verseEnd}`;
}

/** Collapses verse numbers of a single chapter to "16-18, 20". */
export function formatVerseList(verses: Iterable<number>): string {
  const sorted = [...new Set(verses)].sort((a, b) => a - b);
  const first = sorted[0];
  if (first === undefined) return '';
  const parts: string[] = [];
  let start = first;
  let prev = first;
  const flush = () => parts.push(start === prev ? `${start}` : `${start}-${prev}`);
  for (const v of sorted.slice(1)) {
    if (v === prev + 1) prev = v;
    else {
      flush();
      start = v;
      prev = v;
    }
  }
  flush();
  return parts.join(', ');
}

/** "John 3:16-18, 20; Romans 8:28" for an arbitrary set of verse ids. */
export function formatSelection(ids: Iterable<VerseId>, table: BookTable = defaultBooks): string {
  const groups = new Map<number, number[]>();
  for (const id of [...new Set(ids)].sort((a, b) => a - b)) {
    const key = Math.floor(id / 1000);
    (groups.get(key) ?? groups.set(key, []).get(key)!).push(id % 1000);
  }
  return [...groups]
    .map(([key, vs]) => `${table.name(Math.floor(key / 1000))} ${key % 1000}:${formatVerseList(vs)}`)
    .join('; ');
}

/** "John 3:16" for a single verse id. */
export function formatVerseId(id: VerseId, table: BookTable = defaultBooks): string {
  return `${table.name(Math.floor(id / 1_000_000))} ${Math.floor(id / 1000) % 1000}:${id % 1000}`;
}

/** Strong's code helper: "g26" / "H2617a" -> canonical code ("G26", "H2617a"), otherwise undefined. */
export function parseStrongs(input: string): string | undefined {
  const m = /^([GgHh])\s?(\d{1,4})([a-z]?)$/.exec(input.trim());
  return m ? `${(m[1] ?? '').toUpperCase()}${Number.parseInt(m[2] ?? '', 10)}${m[3] ?? ''}` : undefined;
}

/** `/read/:book/:chapter` URL (verse via `?v=`). */
export function readPath(ref: { book: number; chapter: number; verse?: number }): string {
  const osis = (defaultBooks.get(ref.book)?.osis ?? String(ref.book)).toLowerCase();
  return `/read/${osis}/${ref.chapter}${ref.verse && ref.verse > 1 ? `?v=${ref.verse}` : ''}`;
}
