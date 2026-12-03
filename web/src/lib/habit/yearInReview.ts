/** Port of Android `YearInReview.kt` (commit 867ec45). Months are 1..12. */
import { localDateOf, monthOf, toEpochDay, yearOf, type LocalDate, type Zone } from './dates';
import { isActive, topByCount } from './stats';
import { totalSeconds, type ChapterEvent, type DayActivity, type StreakRun } from './types';

export interface YearSummary {
  year: number;
  readMinutes: number;
  listenMinutes: number;
  activeDays: number;
  /** Distinct chapters marked read / listened in the year. */
  chaptersRead: number;
  chaptersListened: number;
  /** Verses in the distinct chapters read / listened (a chapter counts once however often it was revisited). */
  versesRead: number;
  versesListened: number;
  /** Longest run of streak days that falls inside the year (runs crossing a year edge are clipped). */
  longestStreak: number;
  /** Book with the most distinct chapters finished in the year, and how many. Ties go to the lower id. */
  topBook: number | null;
  topBookChapters: number;
  /** Month (1..12) with the most time in the Word, and its minutes; null when the year is empty. */
  busiestMonth: number | null;
  busiestMonthMinutes: number;
}

export const yearTotalMinutes = (s: YearSummary): number => s.readMinutes + s.listenMinutes;
export const yearIsEmpty = (s: YearSummary): boolean => yearTotalMinutes(s) === 0 && s.chaptersRead === 0 && s.chaptersListened === 0;

/**
 * `daily` is the per-day activity, `events` the chapter read/listen timestamps, `runs` the streak history,
 * `verseCounts` maps chapter id (book * 1000 + chapter) to its verse count.
 */
export function summarizeYear(
  year: number,
  daily: ReadonlyMap<LocalDate, DayActivity>,
  events: readonly ChapterEvent[],
  runs: readonly StreakRun[],
  verseCounts: ReadonlyMap<number, number>,
  zone: Zone,
): YearSummary {
  const days = [...daily.values()].filter((d) => yearOf(d.date) === year);
  const readSeconds = days.reduce((a, d) => a + d.readSeconds, 0);
  const listenSeconds = days.reduce((a, d) => a + d.listenSeconds, 0);

  const inYear = events.filter((e) => yearOf(localDateOf(e.atMs, zone)) === year);
  const read = new Set(inYear.filter((e) => !e.listened).map((e) => e.chapterId));
  const listened = new Set(inYear.filter((e) => e.listened).map((e) => e.chapterId));
  const both = new Set<number>([...read, ...listened]);
  const top = topByCount([...both].map((c) => Math.trunc(c / 1000)));

  const start = toEpochDay(`${String(year).padStart(4, '0')}-01-01`);
  const end = toEpochDay(`${String(year).padStart(4, '0')}-12-31`);
  let longest = 0;
  for (const r of runs) {
    const s = Math.max(toEpochDay(r.start), start);
    const e = Math.min(toEpochDay(r.end), end);
    longest = Math.max(longest, e < s ? 0 : e - s + 1);
  }

  const perMonth = new Map<number, number>();
  for (const d of days) perMonth.set(monthOf(d.date), (perMonth.get(monthOf(d.date)) ?? 0) + totalSeconds(d));
  let busiest: [number, number] | null = null;
  for (const [m, sec] of perMonth) {
    if (sec <= 0) continue;
    if (!busiest || sec > busiest[1] || (sec === busiest[1] && m < busiest[0])) busiest = [m, sec];
  }

  const sumVerses = (set: Set<number>) => [...set].reduce((a, c) => a + (verseCounts.get(c) ?? 0), 0);
  return {
    year,
    readMinutes: Math.trunc(readSeconds / 60),
    listenMinutes: Math.trunc(listenSeconds / 60),
    activeDays: days.filter((d) => isActive(d)).length,
    chaptersRead: read.size,
    chaptersListened: listened.size,
    versesRead: sumVerses(read),
    versesListened: sumVerses(listened),
    longestStreak: longest,
    topBook: top?.key ?? null,
    topBookChapters: top?.count ?? 0,
    busiestMonth: busiest?.[0] ?? null,
    busiestMonthMinutes: Math.trunc((busiest?.[1] ?? 0) / 60),
  };
}

/** Years that have any activity, newest first. */
export function yearsWithActivity(daily: ReadonlyMap<LocalDate, DayActivity>, events: readonly ChapterEvent[], zone: Zone): number[] {
  const set = new Set<number>();
  for (const d of daily.values()) if (isActive(d)) set.add(yearOf(d.date));
  for (const e of events) set.add(yearOf(localDateOf(e.atMs, zone)));
  return [...set].sort((a, b) => b - a);
}
