import { Canon, END_OF_CHAPTER, vid } from './canon';

/** OSIS references (`Gen.1.1`, `Gen.1.1-Gen.1.5`, `Gen.1`, `Gen`) as inclusive verse id ranges. Port of `OsisRef.kt`. */
export type VerseRange = readonly [start: number, end: number];

const toInt = (s: string | undefined): number | null => (s !== undefined && /^-?\d+$/.test(s) ? parseInt(s, 10) : null);

function single(s: string): VerseRange | null {
  const p = s.split('.');
  const book = Canon.osis(p[0]!)?.id;
  if (book === undefined) return null;
  let chapter: number | null = null;
  if (p[1] !== undefined) {
    chapter = toInt(p[1]);
    if (chapter === null) return null;
  }
  let verse: number | null = null;
  if (p[2] !== undefined) {
    verse = toInt(p[2]);
    if (verse === null) return null;
  }
  if (chapter === null) return [vid(book, 0, 0), vid(book, 999, 999)];
  if (verse === null) return [vid(book, chapter, 0), vid(book, chapter, END_OF_CHAPTER)];
  const id = vid(book, chapter, verse);
  return [id, id];
}

function borrow(from: string, tail: string): VerseRange | null {
  const parts = from.split('.');
  const nums = tail.split('.');
  if (nums.some((x) => toInt(x) === null) || parts.length < 2) return null;
  const book = parts[0]!;
  if (nums.length === 1) return single(`${book}.${parts.length >= 3 ? parts[1] + '.' : ''}${nums[0]}`);
  if (nums.length === 2) return single(`${book}.${nums[0]}.${nums[1]}`);
  return null;
}

function parseOne(part: string): VerseRange | null {
  const clean = part.split('!')[0]!.split('@')[0]!;
  const dash = clean.indexOf('-');
  if (dash < 0) return single(clean);
  const from = single(clean.slice(0, dash));
  if (!from) return null;
  const tail = clean.slice(dash + 1);
  // "Gen.1.1-5" and "Gen.1.1-2.3" borrow the missing parts from the start.
  const to = single(tail) ?? borrow(clean.slice(0, dash), tail);
  if (!to) return null;
  return [from[0], to[1]];
}

export const OsisRef = {
  /**
   * The range covered by `ref`, or null when it names nothing in the canon. A reference may be a list separated
   * by spaces or commas; the result then spans from the first start to the last end. A whole chapter covers
   * the chapter's introduction (verse 0) and all its verses; a whole book, everything in it.
   */
  parse(ref: string): VerseRange | null {
    const ranges = ref
      .split(/[ ,;]/)
      .map((s) => s.trim())
      .filter((s) => s !== '')
      .map(parseOne)
      .filter((r): r is VerseRange => r !== null);
    if (ranges.length === 0) return null;
    return [Math.min(...ranges.map((r) => r[0])), Math.max(...ranges.map((r) => r[1]))];
  },
};
