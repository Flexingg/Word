/**
 * Local-date arithmetic for the habit math. A local date is an ISO string `yyyy-MM-dd` (the same text the Firestore
 * `plans.startDate` uses), a zone is an IANA id (`UTC`, `America/New_York`). Day boundaries are local midnights computed
 * from the zone rules, so DST days (23 or 25 hours) work like Android's `java.time`.
 */
export type LocalDate = string;
export type Zone = string;

const DAY_MS = 86_400_000;

export function browserZone(): Zone {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
  } catch {
    return 'UTC';
  }
}

const p2 = (n: number) => String(n).padStart(2, '0');

export function isoDate(year: number, month: number, day: number): LocalDate {
  const y = year < 0 ? `-${String(-year).padStart(6, '0')}` : String(year).padStart(4, '0');
  return `${y}-${p2(month)}-${p2(day)}`;
}

export function parseDate(d: LocalDate): { year: number; month: number; day: number } {
  const m = /^(-?\d+)-(\d{2})-(\d{2})$/.exec(d);
  if (!m) throw new Error(`Bad date ${d}`);
  return { year: Number(m[1]), month: Number(m[2]), day: Number(m[3]) };
}

export function isValidDate(d: string): boolean {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(d);
  if (!m) return false;
  const t = new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3])));
  return t.getUTCFullYear() === Number(m[1]) && t.getUTCMonth() === Number(m[2]) - 1 && t.getUTCDate() === Number(m[3]);
}

/** Days since 1970-01-01 (Java `LocalDate.toEpochDay`). */
export function toEpochDay(d: LocalDate): number {
  const { year, month, day } = parseDate(d);
  const t = new Date(0);
  t.setUTCFullYear(year, month - 1, day);
  t.setUTCHours(0, 0, 0, 0);
  return Math.round(t.getTime() / DAY_MS);
}

export function fromEpochDay(n: number): LocalDate {
  const t = new Date(n * DAY_MS);
  return isoDate(t.getUTCFullYear(), t.getUTCMonth() + 1, t.getUTCDate());
}

export const addDays = (d: LocalDate, n: number): LocalDate => fromEpochDay(toEpochDay(d) + n);
export const minusDays = (d: LocalDate, n: number): LocalDate => addDays(d, -n);
/** `ChronoUnit.DAYS.between(a, b)`. */
export const daysBetween = (a: LocalDate, b: LocalDate): number => toEpochDay(b) - toEpochDay(a);
export const isAfter = (a: LocalDate, b: LocalDate): boolean => toEpochDay(a) > toEpochDay(b);
export const isBefore = (a: LocalDate, b: LocalDate): boolean => toEpochDay(a) < toEpochDay(b);
export const compareDates = (a: LocalDate, b: LocalDate): number => toEpochDay(a) - toEpochDay(b);

/** ISO day of week: 1 = Monday .. 7 = Sunday. */
export function dayOfWeek(d: LocalDate): number {
  const w = (((toEpochDay(d) + 3) % 7) + 7) % 7; // 1970-01-01 was a Thursday (4)
  return w + 1;
}

/** `TemporalAdjusters.previousOrSame(firstDay)` (firstDay: 1 = Monday .. 7 = Sunday). */
export function previousOrSame(d: LocalDate, firstDay: number): LocalDate {
  const back = (dayOfWeek(d) - firstDay + 7) % 7;
  return addDays(d, -back);
}

export const yearOf = (d: LocalDate): number => parseDate(d).year;
export const monthOf = (d: LocalDate): number => parseDate(d).month;

// ---- zones --------------------------------------------------------------------------------------------------------

const fmtCache = new Map<string, Intl.DateTimeFormat>();
function formatter(zone: Zone): Intl.DateTimeFormat {
  let f = fmtCache.get(zone);
  if (!f) {
    f = new Intl.DateTimeFormat('en-US', {
      timeZone: zone,
      hourCycle: 'h23',
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
    });
    fmtCache.set(zone, f);
  }
  return f;
}

/** Wall-clock parts of an instant in a zone. */
export function zonedParts(ms: number, zone: Zone): { year: number; month: number; day: number; hour: number; minute: number; second: number } {
  const out: Record<string, number> = {};
  for (const p of formatter(zone).formatToParts(new Date(ms))) {
    if (p.type !== 'literal') out[p.type] = Number(p.value);
  }
  // en-US formats years before 1 CE with an era; the app never goes there.
  return { year: out.year!, month: out.month!, day: out.day!, hour: out.hour! % 24, minute: out.minute!, second: out.second! };
}

/** The local date of an instant (Java `Instant.atZone(zone).toLocalDate()`). */
export function localDateOf(ms: number, zone: Zone): LocalDate {
  if (zone === 'UTC') {
    const t = new Date(ms);
    return isoDate(t.getUTCFullYear(), t.getUTCMonth() + 1, t.getUTCDate());
  }
  const p = zonedParts(ms, zone);
  return isoDate(p.year, p.month, p.day);
}

/** Offset (ms, local minus UTC) of a zone at an instant. */
export function offsetMs(ms: number, zone: Zone): number {
  const p = zonedParts(ms, zone);
  const asUtc = Date.UTC(p.year, p.month - 1, p.day, p.hour, p.minute, p.second);
  return asUtc - Math.floor(ms / 1000) * 1000;
}

/** Epoch ms of the first instant of a local day (Java `atStartOfDay(zone)`, also for zones whose midnight is skipped). */
export function startOfDayMs(date: LocalDate, zone: Zone): number {
  const { year, month, day } = parseDate(date);
  const wall = new Date(0);
  wall.setUTCFullYear(year, month - 1, day);
  wall.setUTCHours(0, 0, 0, 0);
  const wallMs = wall.getTime();
  if (zone === 'UTC') return wallMs;
  // Two-pass: guess with the offset at the wall time, then correct with the offset at the guess.
  let guess = wallMs - offsetMs(wallMs, zone);
  guess = wallMs - offsetMs(guess, zone);
  // Midnight that does not exist (spring-forward at 00:00): the instant maps to an earlier local date; step to the first valid one.
  let guard = 0;
  while (localDateOf(guess, zone) < date && guard++ < 26) guess += 15 * 60_000;
  // Fall-back at midnight can make an earlier instant also map to this date: walk back while still on the same date.
  guard = 0;
  while (localDateOf(guess - 15 * 60_000, zone) === date && guard++ < 200) guess -= 15 * 60_000;
  return guess;
}

/** Today's local date and the current instant. */
export function todayIn(zone: Zone, nowMs = Date.now()): LocalDate {
  return localDateOf(nowMs, zone);
}

/** Milliseconds until the next local midnight (+1s), clamped to 1s..25h; used to refresh "today" at midnight. */
export function msUntilMidnight(zone: Zone, nowMs = Date.now()): number {
  const next = startOfDayMs(addDays(localDateOf(nowMs, zone), 1), zone);
  return Math.min(Math.max(next - nowMs + 1000, 1000), 25 * 3_600_000);
}

/** Formats `2026-10-12` for people ("12 Oct 2026"), in the browser's locale. */
export function formatDate(d: LocalDate, opts: Intl.DateTimeFormatOptions = { day: 'numeric', month: 'short', year: 'numeric' }): string {
  const { year, month, day } = parseDate(d);
  return new Intl.DateTimeFormat(undefined, { ...opts, timeZone: 'UTC' }).format(new Date(Date.UTC(year, month - 1, day)));
}
