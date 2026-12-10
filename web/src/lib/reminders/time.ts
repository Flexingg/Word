/** Wall-clock helpers for reminders (the equivalent of Android's `ReminderPlanner`, on the zone helpers of the habit math). */
import { localDateOf, startOfDayMs, zonedParts, type LocalDate, type Zone } from '../habit/dates';

/** A reminder that is more than this late is skipped (Android `ReminderPlanner.MAX_LATE_MS`). */
export const MAX_LATE_MS = 3 * 3_600_000;
/** The weekly summary is allowed to be later (Android uses 6 hours). */
export const WEEKLY_MAX_LATE_MS = 6 * 3_600_000;
/** Sunday evening, 18:30 (Android `ReminderPlanner.WEEKLY_TIME`). */
export const WEEKLY_MINUTE = 18 * 60 + 30;

/**
 * The instant of `minuteOfDay` (minutes after local midnight, on the wall clock) on a local date. A time that does not
 * exist (spring-forward gap) moves forward by the gap, like `ZonedDateTime.of`; a time that happens twice (fall-back)
 * takes the first occurrence.
 */
export function wallMs(date: LocalDate, minuteOfDay: number, zone: Zone): number {
  const m = Math.min(Math.max(Math.floor(minuteOfDay), 0), 24 * 60 - 1);
  const guess = startOfDayMs(date, zone) + m * 60_000;
  const p = zonedParts(guess, zone);
  const actual = p.hour * 60 + p.minute;
  if (localDateOf(guess, zone) === date && actual === m) return guess;
  // DST changed the clock between midnight and the target: shift by the difference and check again.
  const shifted = guess + (m - actual) * 60_000;
  const q = zonedParts(shifted, zone);
  if (localDateOf(shifted, zone) === date && q.hour * 60 + q.minute === m) return shifted;
  return guess; // nonexistent wall time: the instant after the gap
}

/** True when it is still fine to show a reminder that was due at `targetMs` (Android `shouldPostLate`). */
export const shouldShowLate = (now: number, targetMs: number, maxLate = MAX_LATE_MS): boolean => now >= targetMs && now - targetMs <= maxLate;
