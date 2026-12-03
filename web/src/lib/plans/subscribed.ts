/** A plan the user follows: effective schedule (after any catch-up) plus progress. Port of Android `SubscribedPlan` / `TodayPlanReading`. */
import { startOfDayMs, type LocalDate, type Zone } from '../habit/dates';
import type { PlanDayProgress } from '../habit/types';
import { chapterKey, dayChapters, isEmptyDay, planDay, type ChapterRef, type Plan, type PlanDay } from './model';
import * as sched from './schedule';
import type { ChapterTimes } from './schedule';

export interface SubscribedPlan {
  plan: Plan;
  startDate: LocalDate;
  /** Completed day number -> how (read, listen, manual). */
  completed: ReadonlyMap<number, string>;
  today: LocalDate;
}

export const todayDayOf = (sp: SubscribedPlan): number => sched.dayNumber(sp.startDate, sp.today);
export const completedDaysOf = (sp: SubscribedPlan): Set<number> => new Set(sp.completed.keys());
export const endDateOf = (sp: SubscribedPlan): LocalDate => sched.endDate(sp.plan, sp.startDate);
export const hasStarted = (sp: SubscribedPlan): boolean => todayDayOf(sp) >= 1;
export const missedDaysOf = (sp: SubscribedPlan): number[] => sched.missedDays(sp.plan, completedDaysOf(sp), todayDayOf(sp));
export const isBehindOf = (sp: SubscribedPlan): boolean => sched.isBehind(sp.plan, completedDaysOf(sp), todayDayOf(sp));
export const isFinishedOf = (sp: SubscribedPlan): boolean => sched.isFinished(sp.plan, completedDaysOf(sp));
export const progressOf = (sp: SubscribedPlan): number => sched.progress(sp.plan, completedDaysOf(sp));
export const statusOf = (sp: SubscribedPlan, day: number) => sched.status(sp.plan, day, completedDaysOf(sp), todayDayOf(sp));

/** Today's readings, or undefined when nothing is scheduled (not started, finished, or a moved day). */
export function todayReadingOf(sp: SubscribedPlan): PlanDay | undefined {
  const n = todayDayOf(sp);
  if (n < 1 || n > sp.plan.days.length) return undefined;
  const d = planDay(sp.plan, n);
  return d && !isEmptyDay(d) ? d : undefined;
}

export interface SubDoc {
  id: string;
  startDate: string;
  progress: Record<string, { completedAt: number; via: string }>;
  override?: string;
}

/**
 * Subscribed plans from the catalog and the `plans` docs. `parseOverride` turns the stored rebalanced schedule text into a
 * plan (null when invalid, then the base plan is used).
 */
export function buildSubscribed(
  catalog: readonly Plan[],
  subs: readonly SubDoc[],
  parseOverride: (json: string) => Plan | null,
  today: LocalDate,
): SubscribedPlan[] {
  const out: SubscribedPlan[] = [];
  for (const s of subs) {
    const base = catalog.find((p) => p.id === s.id);
    if (!base || !/^\d{4}-\d{2}-\d{2}$/.test(s.startDate)) continue;
    const ov = s.override ? parseOverride(s.override) : null;
    const plan = ov ? { ...ov, custom: base.custom } : base;
    const completed = new Map<number, string>();
    for (const [k, v] of Object.entries(s.progress ?? {})) {
      const day = Number(k);
      if (Number.isInteger(day)) completed.set(day, v.via);
    }
    out.push({ plan, startDate: s.startDate, completed, today });
  }
  return out;
}

/** A plan day for the Today screen: which chapters are already done. */
export interface TodayPlanReading {
  sub: SubscribedPlan;
  day: PlanDay;
  doneChapters: ReadonlySet<number>;
}

export const readingComplete = (r: TodayPlanReading): boolean =>
  r.sub.completed.has(r.day.day) || dayChapters(r.day).every((c) => r.doneChapters.has(chapterKey(c)));
export const readingChapters = (r: TodayPlanReading): ChapterRef[] => dayChapters(r.day);
export const nextUndone = (r: TodayPlanReading): ChapterRef | undefined =>
  readingComplete(r) ? undefined : (dayChapters(r.day).find((c) => !r.doneChapters.has(chapterKey(c))) ?? dayChapters(r.day)[0]);

/** Today's readings of every subscribed plan, with the chapters already read / listened since that day began. */
export function todayReadings(
  subs: readonly SubscribedPlan[],
  times: (c: ChapterRef) => ChapterTimes | undefined,
  zone: Zone,
): TodayPlanReading[] {
  const out: TodayPlanReading[] = [];
  for (const sp of subs) {
    const day = todayReadingOf(sp);
    if (!day) continue;
    const since = startOfDayMs(sched.dateOf(sp.startDate, day.day), zone);
    const done = new Set<number>();
    for (const c of dayChapters(day)) {
      const t = times(c);
      if ((t?.readAt != null && t.readAt >= since) || (t?.listenedAt != null && t.listenedAt >= since)) done.add(chapterKey(c));
    }
    out.push({ sub: sp, day, doneChapters: done });
  }
  return out;
}

/** Chapters done vs due today over all plans (for the "today's plan reading" goal). */
export function todayProgress(list: readonly TodayPlanReading[]): PlanDayProgress {
  const total = list.reduce((a, r) => a + dayChapters(r.day).length, 0);
  const done = list.reduce((a, r) => a + (readingComplete(r) ? dayChapters(r.day).length : dayChapters(r.day).filter((c) => r.doneChapters.has(chapterKey(c))).length), 0);
  return { done, total };
}

export type ProgressMap = Record<string, { completedAt: number; via: 'read' | 'listen' }>;

/**
 * Progress map with `day` marked done. The shared schema only carries `read | listen` (Android's `manual` is read back as
 * `read`), so a hand-made mark is stored as `read`.
 */
export function markedDay(progress: Readonly<ProgressMap>, day: number, now: number, via: 'read' | 'listen' = 'read'): ProgressMap {
  return { ...progress, [String(day)]: { completedAt: now, via } };
}

/** Progress map with `day` taken back (a hand-made mark removed). */
export function unmarkedDay(progress: Readonly<ProgressMap>, day: number): ProgressMap {
  const next = { ...progress };
  delete next[String(day)];
  return next;
}
