/**
 * Which reminder occurrences were already shown on this device, so each shows once. Kept in localStorage per account;
 * entries older than two weeks are dropped. Every access is wrapped: storage can be blocked or full.
 */
const PREFIX = 'word.reminders.shown.v1:';
const KEEP_MS = 14 * 86_400_000;

type Shown = Record<string, number>;

const read = (uid: string): Shown => {
  try {
    const raw = localStorage.getItem(PREFIX + uid);
    const v: unknown = raw ? JSON.parse(raw) : {};
    return v && typeof v === 'object' && !Array.isArray(v) ? (v as Shown) : {};
  } catch {
    return {};
  }
};

export function loadShown(uid: string, now = Date.now()): Set<string> {
  return new Set(Object.entries(read(uid)).filter(([, at]) => typeof at === 'number' && now - at < KEEP_MS).map(([k]) => k));
}

export function markShown(uid: string, key: string, now = Date.now()): void {
  try {
    const all = Object.fromEntries(Object.entries(read(uid)).filter(([, at]) => typeof at === 'number' && now - at < KEEP_MS));
    all[key] = now;
    localStorage.setItem(PREFIX + uid, JSON.stringify(all));
  } catch {
    /* blocked storage: worst case a reminder shows again after a reload */
  }
}

/** The local date of the most recent weekly summary shown (key `weekly:yyyy-MM-dd`). */
export function lastWeeklyDate(shown: ReadonlySet<string>): string | null {
  let last: string | null = null;
  for (const k of shown) if (k.startsWith('weekly:') && (last === null || k.slice(7) > last)) last = k.slice(7);
  return last;
}
