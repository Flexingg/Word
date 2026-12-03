/** Date arithmetic and status of a subscribed plan, and automatic completion: port of Android `PlanSchedule` / `PlanCompletion`. */
import { addDays, daysBetween, localDateOf, startOfDayMs, type LocalDate, type Zone } from '../habit/dates';
import { chapterKey, dayChapters, isEmptyDay, planDay, type ChapterRef, type DayStatus, type Plan } from './model';

/** 1-based plan day for `today`; 0 or negative before the start date. */
export const dayNumber = (start: LocalDate, today: LocalDate): number => daysBetween(start, today) + 1;
export const dateOf = (start: LocalDate, day: number): LocalDate => addDays(start, day - 1);
export const endDate = (plan: Plan, start: LocalDate): LocalDate => dateOf(start, plan.days.length);

/** Days before `todayDay` that have readings and are not completed. */
export function missedDays(plan: Plan, completed: ReadonlySet<number>, todayDay: number): number[] {
  return plan.days.filter((d) => d.day < todayDay && !isEmptyDay(d) && !completed.has(d.day)).map((d) => d.day);
}

/** The catch-up banner shows from this many missed days. */
export const BEHIND_THRESHOLD = 2;

export const isBehind = (plan: Plan, completed: ReadonlySet<number>, todayDay: number): boolean =>
  missedDays(plan, completed, todayDay).length >= BEHIND_THRESHOLD;

export function status(plan: Plan, day: number, completed: ReadonlySet<number>, todayDay: number): DayStatus {
  const d = planDay(plan, day);
  if (!d || isEmptyDay(d)) return 'moved';
  if (completed.has(day)) return 'done';
  if (day === todayDay) return 'today';
  if (day < todayDay) return 'missed';
  return 'upcoming';
}

export const isFinished = (plan: Plan, completed: ReadonlySet<number>): boolean =>
  plan.days.filter((d) => !isEmptyDay(d)).every((d) => completed.has(d.day));

/** Fraction of non-empty days completed. */
export function progress(plan: Plan, completed: ReadonlySet<number>): number {
  const real = plan.days.filter((d) => !isEmptyDay(d));
  return real.length === 0 ? 0 : real.filter((d) => completed.has(d.day)).length / real.length;
}

/** Chapter times from chapterProgress used to complete plan days automatically. */
export interface ChapterTimes {
  readAt?: number | null;
  listenedAt?: number | null;
}

export const VIA_READ = 'read';
export const VIA_LISTEN = 'listen';
export const VIA_MANUAL = 'manual';
export type CompletionVia = 'read' | 'listen' | 'manual';

/**
 * Plan days that have just been completed by reading or listening: every chapter of the day was read or listened at or
 * after that day's local midnight. `alreadyDone` days are skipped. Returns day -> via ("listen" when every chapter was
 * listened to and not every chapter was read, otherwise "read").
 */
export function autoCompleted(
  plan: Plan,
  start: LocalDate,
  today: LocalDate,
  zone: Zone,
  times: (c: ChapterRef) => ChapterTimes | undefined,
  alreadyDone: ReadonlySet<number>,
): Map<number, 'read' | 'listen'> {
  const todayDay = dayNumber(start, today);
  const out = new Map<number, 'read' | 'listen'>();
  for (const d of plan.days) {
    if (d.day > todayDay || d.day < 1 || isEmptyDay(d) || alreadyDone.has(d.day)) continue;
    const since = startOfDayMs(dateOf(start, d.day), zone);
    let allRead = true;
    let allListen = true;
    let ok = true;
    for (const c of dayChapters(d)) {
      const t = times(c);
      const r = t?.readAt != null && t.readAt >= since;
      const l = t?.listenedAt != null && t.listenedAt >= since;
      if (!r && !l) {
        ok = false;
        break;
      }
      if (!r) allRead = false;
      if (!l) allListen = false;
    }
    if (ok) out.set(d.day, allListen && !allRead ? 'listen' : 'read');
  }
  return out;
}

export const epochToDate = localDateOf;
export { chapterKey };
