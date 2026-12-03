/**
 * All the habit math as pure functions of the recorded sessions: a faithful port of Android `StatsCalculator`
 * (core/model/.../habit/StatsCalculator.kt). Day boundaries are local midnights in the supplied zone.
 */
import {
  addDays,
  compareDates,
  isAfter,
  isBefore,
  localDateOf,
  minusDays,
  previousOrSame,
  startOfDayMs,
  toEpochDay,
  type LocalDate,
  type Zone,
} from './dates';
import {
  DEFAULT_GOAL,
  dayActivity,
  listenMinutes,
  minutesOf,
  readMinutes,
  totalSeconds,
  type BookCoverage,
  type BookInfo,
  type CellState,
  type ChapterEvent,
  type ChapterProgressRow,
  type Coverage,
  type CoverageTotals,
  type DailyGoal,
  type DayActivity,
  type GoalProgress,
  type HeatCell,
  type Heatmap,
  type PlanDayProgress,
  type SessionRecord,
  type StreakRule,
  type StreakRun,
  type StreakState,
  type WeekDot,
  type WeeklySummary,
} from './types';

/** One grace day is earned per completed block of this many streak days. */
export const GRACE_EVERY = 7;
export const MAX_GRACE = 2;
/** Under "any activity", a day counts with at least this much time (or one finished chapter). */
export const MIN_ACTIVE_SECONDS = 60;

export const EMPTY_STREAK: StreakState = {
  current: 0,
  longest: 0,
  graceHeld: 0,
  protectedDates: new Set(),
  todayDone: false,
  protectedYesterday: false,
  graceEarnedToday: false,
  daysToNextGrace: GRACE_EVERY,
  runs: [],
};

/** Java `Math.round` for the positive values used here (half up). */
const roundHalfUp = (x: number): number => Math.floor(x + 0.5);

/** Kotlin `Float` fraction coerced to 0..1. */
const clamp01 = (x: number): number => Math.min(1, Math.max(0, x));

// ------------------------------------------------------------------ per-day totals

/** Splits a session's seconds over the local days it touches, in proportion to wall time. */
export function splitByDay(s: SessionRecord, zone: Zone): [LocalDate, number][] {
  const startMs = s.startMs;
  const endMs = Math.max(s.endMs, s.startMs);
  const first = localDateOf(startMs, zone);
  const last = localDateOf(endMs, zone);
  if (first === last || s.endMs <= s.startMs) return [[first, s.seconds]];
  const total = endMs - startMs;
  const out: [LocalDate, number][] = [];
  let d = first;
  while (!isAfter(d, last)) {
    const dayStart = startOfDayMs(d, zone);
    const dayEnd = startOfDayMs(addDays(d, 1), zone);
    const from = Math.max(startMs, dayStart);
    const to = Math.min(endMs, dayEnd);
    if (to > from) out.push([d, (s.seconds * (to - from)) / total]);
    d = addDays(d, 1);
  }
  return out;
}

/** Per-day activity. `chapterEvents` give chapters per day (distinct per day); `planCompletions` are plan-day completion times. */
export function dailyActivity(
  sessions: readonly SessionRecord[],
  chapterEvents: readonly ChapterEvent[],
  planCompletions: readonly number[],
  zone: Zone,
): Map<LocalDate, DayActivity> {
  const read = new Map<LocalDate, number>();
  const listen = new Map<LocalDate, number>();
  for (const s of sessions) {
    const target = s.kind === 'read' ? read : listen;
    for (const [d, sec] of splitByDay(s, zone)) target.set(d, (target.get(d) ?? 0) + sec);
  }
  const chapters = new Map<LocalDate, Set<number>>();
  for (const e of chapterEvents) {
    const d = localDateOf(e.atMs, zone);
    let set = chapters.get(d);
    if (!set) chapters.set(d, (set = new Set()));
    set.add(e.chapterId);
  }
  const plans = new Map<LocalDate, number>();
  for (const t of planCompletions) {
    const d = localDateOf(t, zone);
    plans.set(d, (plans.get(d) ?? 0) + 1);
  }
  const dates = new Set<LocalDate>([...read.keys(), ...listen.keys(), ...chapters.keys(), ...plans.keys()]);
  const out = new Map<LocalDate, DayActivity>();
  for (const d of dates) {
    out.set(
      d,
      dayActivity(d, {
        readSeconds: roundHalfUp(read.get(d) ?? 0),
        listenSeconds: roundHalfUp(listen.get(d) ?? 0),
        chapters: chapters.get(d)?.size ?? 0,
        planDays: plans.get(d) ?? 0,
      }),
    );
  }
  return out;
}

// ------------------------------------------------------------------ goals

function goalOf(current: number, target: number, met: boolean, type: DailyGoal['type'], fraction?: number): GoalProgress {
  return {
    current,
    target,
    met,
    type,
    fraction: fraction ?? (target <= 0 ? (met ? 1 : 0) : clamp01(current / target)),
  };
}

export function isActive(day: DayActivity | undefined | null): boolean {
  return !!day && (totalSeconds(day) >= MIN_ACTIVE_SECONDS || day.chapters >= 1);
}

export function goalProgress(day: DayActivity | undefined | null, goal: DailyGoal, plan?: PlanDayProgress | null): GoalProgress {
  const d = day ?? dayActivity('0000-01-01');
  switch (goal.type) {
    case 'minutes': {
      const target = Math.max(goal.value, 1);
      return goalOf(minutesOf(d), target, totalSeconds(d) >= target * 60, goal.type, clamp01(totalSeconds(d) / (target * 60)));
    }
    case 'chapters': {
      const target = Math.max(goal.value, 1);
      return goalOf(d.chapters, target, d.chapters >= target, goal.type);
    }
    case 'plan':
      if (plan && plan.total > 0) return goalOf(plan.done, plan.total, plan.done >= plan.total, goal.type);
      // No plan today: fall back to "a little time in the Word" so the goal is never impossible.
      return goalOf(minutesOf(d), 1, isActive(day), goal.type);
  }
}

/** Whether `day` counts toward the streak under `rule`. `plan` only matters for today. */
export function qualifies(day: DayActivity | undefined | null, rule: StreakRule, goal: DailyGoal, plan?: PlanDayProgress | null): boolean {
  if (rule === 'any_activity') return isActive(day);
  if (goal.type === 'plan') {
    // Today: all of today's plan readings, or any activity when no plan is scheduled.
    if (plan) return plan.total > 0 ? plan.done >= plan.total : isActive(day);
    // History: at least one plan day was completed that day.
    return (day?.planDays ?? 0) > 0;
  }
  return goalProgress(day, goal, plan).met;
}

// ------------------------------------------------------------------ streaks and grace days

/**
 * Current / longest streak with grace days. Walk forward day by day from the first qualifying day to yesterday: a
 * qualifying day extends the streak (every 7th day earns a grace day, at most 2 held); a missed day spends a grace day
 * if one is held (the streak survives but does not grow), otherwise the streak resets. Today never breaks anything: it
 * extends the streak once it qualifies, and is left open until then.
 */
export function streaks(
  daily: ReadonlyMap<LocalDate, DayActivity>,
  today: LocalDate,
  rule: StreakRule = 'any_activity',
  goal: DailyGoal = DEFAULT_GOAL,
  todayPlan: PlanDayProgress | null = null,
): StreakState {
  const ok = (d: LocalDate) => qualifies(daily.get(d), rule, goal, d === today ? (todayPlan ?? { done: 0, total: 0 }) : null);
  let first: LocalDate | null = null;
  for (const d of daily.keys()) {
    if (!isAfter(d, today) && ok(d) && (first === null || isBefore(d, first))) first = d;
  }
  if (first === null) return EMPTY_STREAK;

  let streak = 0;
  let longest = 0;
  let grace = 0;
  const protectedDates = new Set<LocalDate>();
  const runs: StreakRun[] = [];
  let runStart: LocalDate | null = null;
  let runEnd: LocalDate | null = null;
  let graceEarnedToday = false;
  let streakInRun = 0;

  const closeRun = () => {
    if (runStart !== null && runEnd !== null) runs.push({ start: runStart, end: runEnd, length: streakInRun });
    runStart = null;
    runEnd = null;
    streakInRun = 0;
  };
  const count = (d: LocalDate) => {
    if (streak === 0) {
      runStart = d;
      streakInRun = 0;
    }
    streak++;
    streakInRun++;
    runEnd = d;
    longest = Math.max(longest, streak);
    if (streak % GRACE_EVERY === 0) {
      if (grace < MAX_GRACE) grace++;
      if (d === today) graceEarnedToday = true;
    }
  };

  let d: LocalDate = first;
  while (isBefore(d, today)) {
    if (ok(d)) count(d);
    else if (streak > 0 && grace > 0) {
      grace--;
      protectedDates.add(d);
      runEnd = d;
    } else if (streak > 0) {
      closeRun();
      streak = 0;
    }
    d = addDays(d, 1);
  }
  const todayDone = ok(today);
  if (todayDone) count(today);
  closeRun();
  return {
    current: streak,
    longest,
    graceHeld: grace,
    protectedDates,
    todayDone,
    protectedYesterday: protectedDates.has(minusDays(today, 1)) && streak > 0,
    graceEarnedToday,
    daysToNextGrace: GRACE_EVERY - (streak % GRACE_EVERY),
    runs,
  };
}

// ------------------------------------------------------------------ heatmap and week dots

export function heatLevel(minutes: number, seconds: number = minutes * 60): number {
  if (seconds <= 0) return 0;
  if (minutes < 5) return 1;
  if (minutes < 15) return 2;
  if (minutes < 30) return 3;
  return 4;
}

/** Calendar heatmap of the last `weeks` weeks ending with the week of `today` (first day of week: 1 = Monday .. 7 = Sunday). */
export function heatmap(daily: ReadonlyMap<LocalDate, DayActivity>, today: LocalDate, weeks = 26, firstDayOfWeek = 1): Heatmap {
  const weekStartToday = previousOrSame(today, firstDayOfWeek);
  const firstDay = addDays(weekStartToday, -(weeks - 1) * 7);
  let total = 0;
  let active = 0;
  const cols: (HeatCell | null)[][] = [];
  for (let w = 0; w < weeks; w++) {
    const col: (HeatCell | null)[] = [];
    for (let i = 0; i < 7; i++) {
      const d = addDays(firstDay, w * 7 + i);
      if (isAfter(d, today)) {
        col.push(null);
        continue;
      }
      const a = daily.get(d);
      const mins = a ? minutesOf(a) : 0;
      if (a && totalSeconds(a) > 0) {
        total += mins;
        active++;
      }
      col.push({ date: d, minutes: mins, level: heatLevel(mins, a ? totalSeconds(a) : 0) });
    }
    cols.push(col);
  }
  return { weeks: cols, firstDay, totalMinutes: total, activeDays: active };
}

/** Dots for the calendar week containing `today`. */
export function weekDots(
  daily: ReadonlyMap<LocalDate, DayActivity>,
  today: LocalDate,
  streak: StreakState,
  rule: StreakRule = 'any_activity',
  goal: DailyGoal = DEFAULT_GOAL,
  firstDayOfWeek = 1,
  todayPlan: PlanDayProgress | null = null,
): WeekDot[] {
  const start = previousOrSame(today, firstDayOfWeek);
  return Array.from({ length: 7 }, (_, i) => {
    const d = addDays(start, i);
    return {
      date: d,
      active: !isAfter(d, today) && qualifies(daily.get(d), rule, goal, d === today ? todayPlan : null),
      isToday: d === today,
      isFuture: isAfter(d, today),
      protected: streak.protectedDates.has(d),
    };
  });
}

// ------------------------------------------------------------------ coverage

export const chapterIdOf = (book: number, chapter: number): number => book * 1000 + chapter;

function totalsOf(cells: readonly CellState[]): CoverageTotals {
  const both = cells.filter((c) => c === 'both').length;
  return {
    chapters: cells.length,
    read: cells.filter((c) => c === 'read').length + both,
    listened: cells.filter((c) => c === 'listened').length + both,
    both,
  };
}

export function coverage(progress: Iterable<ChapterProgressRow>, books: readonly BookInfo[]): Coverage {
  const byId = new Map<number, ChapterProgressRow>();
  for (const p of progress) byId.set(p.chapterId, p);
  const rows: BookCoverage[] = [...books]
    .sort((a, b) => a.id - b.id)
    .map((b) => {
      const cells: CellState[] = [];
      for (let c = 1; c <= b.chapterCount; c++) {
        const p = byId.get(chapterIdOf(b.id, c));
        const r = p?.readAt != null;
        const l = p?.listenedAt != null;
        cells.push(r && l ? 'both' : r ? 'read' : l ? 'listened' : 'none');
      }
      return { book: b, totals: totalsOf(cells), cells };
    });
  const sum = (list: BookCoverage[]): CoverageTotals => ({
    chapters: list.reduce((a, x) => a + x.totals.chapters, 0),
    read: list.reduce((a, x) => a + x.totals.read, 0),
    listened: list.reduce((a, x) => a + x.totals.listened, 0),
    both: list.reduce((a, x) => a + x.totals.both, 0),
  });
  return {
    books: rows,
    oldTestament: sum(rows.filter((r) => !r.book.isNewTestament)),
    newTestament: sum(rows.filter((r) => r.book.isNewTestament)),
    whole: sum(rows),
  };
}

// ------------------------------------------------------------------ weekly summary

/** Top entry by count, ties to the lower key (Kotlin `sortedWith(compareByDescending value thenBy key)`). */
export function topByCount(keys: Iterable<number>): { key: number; count: number } | null {
  const counts = new Map<number, number>();
  for (const k of keys) counts.set(k, (counts.get(k) ?? 0) + 1);
  let best: { key: number; count: number } | null = null;
  for (const [key, count] of counts) {
    if (!best || count > best.count || (count === best.count && key < best.key)) best = { key, count };
  }
  return best;
}

/** Summary of the 7 days ending on `endDate` (inclusive). */
export function weeklySummary(
  daily: ReadonlyMap<LocalDate, DayActivity>,
  chapterEvents: readonly ChapterEvent[],
  endDate: LocalDate,
  zone: Zone,
): WeeklySummary {
  const start = minusDays(endDate, 6);
  const days: DayActivity[] = [];
  for (let i = 0; i < 7; i++) {
    const a = daily.get(addDays(start, i));
    if (a) days.push(a);
  }
  const chapters = new Set<number>();
  for (const e of chapterEvents) {
    const d = localDateOf(e.atMs, zone);
    if (compareDates(d, start) >= 0 && compareDates(d, endDate) <= 0) chapters.add(e.chapterId);
  }
  const top = topByCount([...chapters].map((c) => Math.trunc(c / 1000)));
  return {
    readMinutes: Math.trunc(days.reduce((a, x) => a + x.readSeconds, 0) / 60),
    listenMinutes: Math.trunc(days.reduce((a, x) => a + x.listenSeconds, 0) / 60),
    activeDays: days.filter((x) => isActive(x)).length,
    chaptersCompleted: chapters.size,
    topBook: top?.key ?? null,
    topBookChapters: top?.count ?? 0,
  };
}

export { readMinutes, listenMinutes, toEpochDay };
