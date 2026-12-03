/** Port of Android `PlanSplitter` and `PlanWeights`. */
import { daysBetween as dateDaysBetween, type LocalDate } from '../habit/dates';
import { sectionsOf } from './json';
import { makePlan, type ChapterRef, type Plan } from './model';

export type Balance = 'verses' | 'minutes';

/**
 * Splits `chapters` (kept in order) into `days` non-empty groups whose total weight is as even as possible: each
 * boundary is placed where the running total comes closest to its ideal share. With fewer chapters than days, one
 * chapter per day is used. Zero, negative or non-finite weights count as 1 so a missing duration never makes an empty day.
 */
export function split(chapters: readonly ChapterRef[], days: number, weight: (c: ChapterRef) => number): ChapterRef[][] {
  if (chapters.length === 0 || days <= 0) return [];
  const n = chapters.length;
  const d = Math.min(days, n);
  const w = chapters.map((c) => {
    const x = weight(c);
    return x > 0 && Number.isFinite(x) ? x : 1;
  });
  const prefix = new Array<number>(n + 1).fill(0);
  for (let i = 0; i < n; i++) prefix[i + 1] = prefix[i]! + w[i]!;
  const total = prefix[n]!;
  const cuts = new Array<number>(d + 1).fill(0);
  cuts[d] = n;
  for (let k = 1; k < d; k++) {
    const target = (total * k) / d;
    const lo = cuts[k - 1]! + 1;
    const hi = n - (d - k);
    let best = lo;
    let bestErr = Number.MAX_VALUE;
    for (let c = lo; c <= hi; c++) {
      const err = Math.abs(prefix[c]! - target);
      if (err < bestErr - 1e-9) {
        bestErr = err;
        best = c;
      }
    }
    cuts[k] = best;
  }
  return Array.from({ length: d }, (_, i) => chapters.slice(cuts[i]!, cuts[i + 1]!));
}

/** `perDay` chapters per day (the last day gets the remainder). */
export function splitByCount(chapters: readonly ChapterRef[], perDay: number): ChapterRef[][] {
  if (chapters.length === 0 || perDay <= 0) return [];
  const out: ChapterRef[][] = [];
  for (let i = 0; i < chapters.length; i += perDay) out.push(chapters.slice(i, i + perDay));
  return out;
}

export const daysForChaptersPerDay = (chapterCount: number, perDay: number): number =>
  chapterCount <= 0 || perDay <= 0 ? 0 : Math.trunc((chapterCount + perDay - 1) / perDay);

/** Days between the start and end dates, inclusive (never negative). */
export const daysBetweenInclusive = (start: LocalDate, end: LocalDate): number => Math.max(dateDaysBetween(start, end) + 1, 0);

/** Builds a plan from daily groups. */
export function toPlan(
  id: string,
  name: string,
  description: string,
  icon: string,
  groups: readonly (readonly ChapterRef[])[],
  bookName: (id: number) => string,
  custom = true,
): Plan {
  return makePlan({
    id,
    name,
    description,
    icon,
    days: groups.map((g, i) => ({ day: i + 1, sections: sectionsOf(g, bookName) })),
    custom,
  });
}

/** Minutes weight of a chapter: its audio duration, or (when the manifest lacks it) its verse count times `msPerVerse`. */
export function minutesWeight(verses: number, durationMs: number | null | undefined, msPerVerse: number): number {
  return durationMs != null && durationMs > 0 ? durationMs / 60_000 : (verses * msPerVerse) / 60_000;
}

/** About 9 seconds per verse of spoken text. */
export const DEFAULT_MS_PER_VERSE = 9_000;

export function averageMsPerVerse(samples: readonly (readonly [verses: number, ms: number])[]): number {
  const v = samples.reduce((a, s) => a + s[0], 0);
  const ms = samples.reduce((a, s) => a + s[1], 0);
  return v <= 0 || ms <= 0 ? DEFAULT_MS_PER_VERSE : ms / v;
}
