/** Habit model types: a port of Android `core/model/.../habit/HabitModels.kt`. */
import type { LocalDate } from './dates';

export type SessionKindId = 'read' | 'listen';

/** One reading or listening session. `seconds` is active time (pauses excluded), not `endMs - startMs`. */
export interface SessionRecord {
  startMs: number;
  endMs: number;
  kind: SessionKindId;
  seconds: number;
}

/** A chapter that was marked read (`listened` false) or listened at `atMs`. */
export interface ChapterEvent {
  chapterId: number;
  atMs: number;
  listened: boolean;
}

export interface DayActivity {
  date: LocalDate;
  readSeconds: number;
  listenSeconds: number;
  /** Distinct chapters read or listened to that day. */
  chapters: number;
  /** Plan days completed that day. */
  planDays: number;
}

export const dayActivity = (date: LocalDate, over: Partial<Omit<DayActivity, 'date'>> = {}): DayActivity => ({
  date,
  readSeconds: 0,
  listenSeconds: 0,
  chapters: 0,
  planDays: 0,
  ...over,
});

export const totalSeconds = (d: DayActivity): number => d.readSeconds + d.listenSeconds;
/** Integer division like Kotlin: whole minutes. */
export const minutesOf = (d: DayActivity): number => Math.trunc(totalSeconds(d) / 60);
export const readMinutes = (d: DayActivity): number => Math.trunc(d.readSeconds / 60);
export const listenMinutes = (d: DayActivity): number => Math.trunc(d.listenSeconds / 60);

export type GoalType = 'minutes' | 'chapters' | 'plan';

/** The daily goal. `value` is minutes or chapters (ignored for the plan goal). */
export interface DailyGoal {
  type: GoalType;
  value: number;
}
export const DEFAULT_GOAL: DailyGoal = { type: 'minutes', value: 5 };

export type StreakRule = 'any_activity' | 'goal_met';

/** Today's plan readings, for the "today's plan reading" goal. */
export interface PlanDayProgress {
  done: number;
  total: number;
}

export interface GoalProgress {
  current: number;
  target: number;
  met: boolean;
  type: GoalType;
  fraction: number;
}

export interface StreakRun {
  start: LocalDate;
  end: LocalDate;
  length: number;
}

export interface StreakState {
  current: number;
  longest: number;
  /** Grace days currently held (0..MAX_GRACE). */
  graceHeld: number;
  /** Missed days that a grace day covered. */
  protectedDates: ReadonlySet<LocalDate>;
  todayDone: boolean;
  /** Yesterday was missed and a grace day kept the streak alive. */
  protectedYesterday: boolean;
  /** Today's activity just completed a 7-day block and earned a grace day. */
  graceEarnedToday: boolean;
  /** Days of activity until the next grace day is earned. */
  daysToNextGrace: number;
  runs: StreakRun[];
}

export interface HeatCell {
  date: LocalDate;
  minutes: number;
  level: number;
}

/** `weeks` are columns, each with 7 entries (first day of week first); null = outside the range. */
export interface Heatmap {
  weeks: (HeatCell | null)[][];
  firstDay: LocalDate;
  totalMinutes: number;
  activeDays: number;
}

export interface WeekDot {
  date: LocalDate;
  active: boolean;
  isToday: boolean;
  isFuture: boolean;
  protected: boolean;
}

export interface BookInfo {
  id: number;
  name: string;
  chapterCount: number;
  isNewTestament: boolean;
}

export interface ChapterProgressRow {
  chapterId: number;
  readAt: number | null | undefined;
  listenedAt: number | null | undefined;
}

export interface CoverageTotals {
  chapters: number;
  read: number;
  listened: number;
  both: number;
}
/** Chapters that are read or listened (or both). */
export const totalsAny = (t: CoverageTotals): number => t.read + t.listened - t.both;
export const totalsFraction = (t: CoverageTotals): number => (t.chapters === 0 ? 0 : totalsAny(t) / t.chapters);
export const totalsComplete = (t: CoverageTotals): boolean => t.chapters > 0 && totalsAny(t) === t.chapters;

export type CellState = 'none' | 'read' | 'listened' | 'both';

export interface BookCoverage {
  book: BookInfo;
  totals: CoverageTotals;
  cells: CellState[];
}

export interface Coverage {
  books: BookCoverage[];
  oldTestament: CoverageTotals;
  newTestament: CoverageTotals;
  whole: CoverageTotals;
}

export interface WeeklySummary {
  readMinutes: number;
  listenMinutes: number;
  activeDays: number;
  chaptersCompleted: number;
  /** Book with the most chapters completed this week, and how many. */
  topBook: number | null;
  topBookChapters: number;
}
export const weeklyTotalMinutes = (w: WeeklySummary): number => w.readMinutes + w.listenMinutes;
