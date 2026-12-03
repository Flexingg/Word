/** Port of Android `VerseOfDay`: same date, same verse, on every device. */
import { toEpochDay, type LocalDate } from './dates';

/** Java `Math.floorMod`. */
const floorMod = (a: number, b: number): number => ((a % b) + b) % b;

export function verseOfDayIndex(date: LocalDate, size: number): number {
  if (size <= 0) throw new Error('empty list');
  return floorMod(toEpochDay(date), size);
}

export function pickForDate<T>(list: readonly T[], date: LocalDate): T {
  return list[verseOfDayIndex(date, list.length)] as T;
}

/** Parses the bundled list: one reference per line, blank lines and `#` comments ignored. */
export function parseVerseList(text: string): string[] {
  return text
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter((l) => l.length > 0 && !l.startsWith('#'));
}
