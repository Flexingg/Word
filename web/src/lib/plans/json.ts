/**
 * The WordWideWeb plan format (`{id, name, description, totalDays, startMode, icon, readings: [{day, sections}]}`):
 * port of Android `PlanJson` and `PlanReferences`. References are `Book c`, `Book c-c2` or `Book c:v-v2`
 * (verses are ignored; plans work in whole chapters).
 */
import { makePlan, type ChapterRef, type Plan, type PlanSection } from './model';

export class PlanParseError extends Error {}

/** Same grammar as Android: `^(.+?)\s+(\d+)(?:\s*[-–]\s*(\d+))?(?::\d+(?:\s*[-–]\s*\d+)?)?$`. */
const REF = /^(.+?)\s+(\d+)(?:\s*[-–]\s*(\d+))?(?::\d+(?:\s*[-–]\s*\d+)?)?$/;

/** Chapters named by `reference`; `bookId` resolves a book name or abbreviation. Throws `PlanParseError`. */
export function parseReference(reference: string, bookId: (name: string) => number | undefined, maxChapter: (book: number) => number = () => Infinity): ChapterRef[] {
  const out: ChapterRef[] = [];
  for (const part of reference.split(';')) {
    const text = part.trim();
    if (text === '') continue;
    const m = REF.exec(text);
    if (!m) throw new PlanParseError(`Cannot read reference "${text}"`);
    const book = bookId(m[1]!.trim());
    if (book === undefined) throw new PlanParseError(`Unknown book in "${text}"`);
    const c1 = Number(m[2]);
    const c2 = m[3] !== undefined ? Number(m[3]) : c1;
    if (c1 < 1 || c2 < c1 || c2 > maxChapter(book)) throw new PlanParseError(`Chapter out of range in "${text}"`);
    for (let c = c1; c <= c2; c++) out.push({ book, chapter: c });
  }
  if (out.length === 0) throw new PlanParseError('Empty reference');
  return out;
}

const isObj = (x: unknown): x is Record<string, unknown> => typeof x === 'object' && x !== null && !Array.isArray(x);
const str = (v: unknown): string | undefined => (typeof v === 'string' ? v : typeof v === 'number' || typeof v === 'boolean' ? String(v) : undefined);

/** Parses plan text (or an already-parsed object). Throws `PlanParseError`. */
export function parsePlan(
  input: string | unknown,
  bookId: (name: string) => number | undefined,
  maxChapter: (book: number) => number = () => Infinity,
  custom = false,
): Plan {
  let root: unknown = input;
  if (typeof input === 'string') {
    try {
      root = JSON.parse(input);
    } catch (e) {
      throw new PlanParseError(`Invalid plan JSON: ${e instanceof Error ? e.message : String(e)}`);
    }
  }
  if (!isObj(root)) throw new PlanParseError('Invalid plan JSON: not an object');
  const req = (key: string, dflt?: string): string => {
    const v = str(root[key]) ?? dflt;
    if (v === undefined) throw new PlanParseError(`Missing "${key}"`);
    return v;
  };
  const readings = root.readings;
  if (!Array.isArray(readings)) throw new PlanParseError('Missing "readings"');
  const days = readings
    .map((el) => {
      if (!isObj(el)) throw new PlanParseError('A reading is not an object');
      const day = typeof el.day === 'number' && Number.isInteger(el.day) ? el.day : undefined;
      if (day === undefined) throw new PlanParseError('A reading has no day number');
      const secs = Array.isArray(el.sections) ? el.sections : [];
      const sections: PlanSection[] = secs.map((s) => {
        if (!isObj(s)) throw new PlanParseError(`Day ${day}: bad section`);
        const ref = str(s.reference);
        if (ref === undefined) throw new PlanParseError(`Day ${day}: section without reference`);
        return { label: str(s.label) ?? '', reference: ref, chapters: parseReference(ref, bookId, maxChapter) };
      });
      return { day, sections };
    })
    .sort((a, b) => a.day - b.day);
  days.forEach((d, i) => {
    if (d.day !== i + 1) throw new PlanParseError(`Days must be numbered 1..n without gaps (found ${d.day} at position ${i + 1})`);
  });
  return makePlan({
    id: req('id'),
    name: req('name'),
    description: req('description', ''),
    icon: req('icon', 'menu_book'),
    days,
    startMode: req('startMode', 'subscription'),
    custom,
  });
}

export function encodePlan(plan: Plan): string {
  return JSON.stringify({
    id: plan.id,
    name: plan.name,
    description: plan.description,
    totalDays: plan.days.length,
    startMode: plan.startMode,
    icon: plan.icon,
    readings: plan.days.map((d) => ({ day: d.day, sections: d.sections.map((s) => ({ label: s.label, reference: s.reference })) })),
  });
}

function runs(chapters: readonly ChapterRef[]): ChapterRef[][] {
  const out: ChapterRef[][] = [];
  let i = 0;
  while (i < chapters.length) {
    let j = i;
    while (j + 1 < chapters.length && chapters[j + 1]!.book === chapters[i]!.book && chapters[j + 1]!.chapter === chapters[j]!.chapter + 1) j++;
    out.push(chapters.slice(i, j + 1));
    i = j + 1;
  }
  return out;
}

/** "Genesis 1-3, Exodus 1" style text: consecutive chapters of one book are joined. */
export function describeChapters(chapters: readonly ChapterRef[], bookName: (id: number) => string): { book: number; text: string }[] {
  return runs(chapters).map((run) => {
    const first = run[0]!;
    const name = bookName(first.book);
    return { book: first.book, text: run.length === 1 ? `${name} ${first.chapter}` : `${name} ${first.chapter}-${run[run.length - 1]!.chapter}` };
  });
}

export const referencesText = (chapters: readonly ChapterRef[], bookName: (id: number) => string): string =>
  describeChapters(chapters, bookName)
    .map((d) => d.text)
    .join(', ');

/** Builds a day's sections from chapters: one section per run of consecutive chapters, labelled by book. */
export function sectionsOf(chapters: readonly ChapterRef[], bookName: (id: number) => string): PlanSection[] {
  return runs(chapters).map((run) => {
    const name = bookName(run[0]!.book);
    return {
      label: name,
      reference: run.length === 1 ? `${name} ${run[0]!.chapter}` : `${name} ${run[0]!.chapter}-${run[run.length - 1]!.chapter}`,
      chapters: [...run],
    };
  });
}
