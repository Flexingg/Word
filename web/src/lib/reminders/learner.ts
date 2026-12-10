/** "Learn my usual time": port of Android `ReminderTimeLearner`. */
import { localDateOf, minusDays, zonedParts, type Zone } from '../habit/dates';

export interface LearnedTime {
  /** Minutes after local midnight. */
  minute: number;
  learned: boolean;
}

export const FALLBACK_MINUTE = 7 * 60 + 30;
export const WINDOW_DAYS = 14;
export const MIN_DAYS = 3;
const EARLIEST = 5 * 60 + 30;
const LATEST = 21 * 60 + 30;

/**
 * The median of the first session start of each local day over the last 14 days (at least 3 distinct days), rounded down
 * to 5 minutes and kept between 05:30 and 21:30. Falls back to 07:30.
 */
export function learnReminderTime(sessionStartsMs: readonly number[], zone: Zone, nowMs: number): LearnedTime {
  const today = localDateOf(nowMs, zone);
  const firstDay = minusDays(today, WINDOW_DAYS - 1);
  const firstPerDay = new Map<string, number>();
  for (const ms of sessionStartsMs) {
    const d = localDateOf(ms, zone);
    if (d < firstDay || d > today) continue;
    const p = zonedParts(ms, zone);
    const minute = p.hour * 60 + p.minute;
    const old = firstPerDay.get(d);
    if (old === undefined || minute < old) firstPerDay.set(d, minute);
  }
  if (firstPerDay.size < MIN_DAYS) return { minute: FALLBACK_MINUTE, learned: false };
  const minutes = [...firstPerDay.values()].sort((a, b) => a - b);
  const n = minutes.length;
  const median = n % 2 === 1 ? minutes[(n - 1) / 2]! : Math.trunc((minutes[n / 2 - 1]! + minutes[n / 2]!) / 2);
  const rounded = Math.trunc(median / 5) * 5;
  return { minute: Math.min(Math.max(rounded, EARLIEST), LATEST), learned: true };
}
