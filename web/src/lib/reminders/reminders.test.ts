import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { startOfDayMs } from '../habit/dates';
import { applyBadge, resetBadge } from './badge';
import { dailyMessage, weeklyMessage } from './copy';
import { badgeCount, computeDue, duePrayerCount, reminderFiresOn, type DueInput, type PrayerLite } from './due';
import { FALLBACK_MINUTE, learnReminderTime } from './learner';
import { lastWeeklyDate, loadShown, markShown } from './store';
import { MAX_LATE_MS, WEEKLY_MINUTE, shouldShowLate, wallMs } from './time';

const UTC = 'UTC';
const NY = 'America/New_York';
const at = (date: string, h: number, m = 0, zone = UTC) => wallMs(date, h * 60 + m, zone);
const MIN = 60_000;

const base = (now: number, over: Partial<DueInput> = {}): DueInput => ({
  now,
  zone: UTC,
  habit: { remindersEnabled: true, reminderMode: 'fixed', fixedReminderMinute: 7 * 60 + 30, weeklySummary: true },
  goalMet: false,
  sessionStarts: [],
  target: 'John 3',
  streak: 0,
  prayers: [],
  weekly: { totalMinutes: 42, chaptersCompleted: 5, topBookName: 'John', topBookChapters: 3 },
  lastWeeklyDate: null,
  ...over,
});

describe('wallMs (DST and day boundaries)', () => {
  it('is plain arithmetic in UTC', () => {
    expect(wallMs('2026-10-12', 450, UTC)).toBe(Date.UTC(2026, 9, 12, 7, 30));
  });
  it('handles a normal New York day (EDT, UTC-4)', () => {
    expect(wallMs('2026-06-01', 450, NY)).toBe(Date.UTC(2026, 5, 1, 11, 30));
  });
  it('moves a time inside the spring-forward gap forward (02:30 does not exist on 2026-03-08)', () => {
    // 02:30 EST would be 07:30Z; the clock then reads 03:30 EDT.
    expect(wallMs('2026-03-08', 2 * 60 + 30, NY)).toBe(Date.UTC(2026, 2, 8, 7, 30));
  });
  it('keeps times after the gap correct on the spring-forward day (08:00 EDT = 12:00Z)', () => {
    expect(wallMs('2026-03-08', 8 * 60, NY)).toBe(Date.UTC(2026, 2, 8, 12, 0));
  });
  it('takes the first occurrence on the fall-back day (01:30 happens twice on 2026-11-01)', () => {
    expect(wallMs('2026-11-01', 90, NY)).toBe(Date.UTC(2026, 10, 1, 5, 30)); // 01:30 EDT, UTC-4
  });
  it('is correct after the fall-back (08:00 EST = 13:00Z)', () => {
    expect(wallMs('2026-11-01', 8 * 60, NY)).toBe(Date.UTC(2026, 10, 1, 13, 0));
  });
  it('clamps nonsense minutes into the day', () => {
    expect(wallMs('2026-10-12', 99999, UTC)).toBe(Date.UTC(2026, 9, 12, 23, 59));
    expect(wallMs('2026-10-12', -5, UTC)).toBe(startOfDayMs('2026-10-12', UTC));
  });
  it('shouldShowLate: not before, not more than 3 hours after', () => {
    expect(shouldShowLate(999, 1000)).toBe(false);
    expect(shouldShowLate(1000, 1000)).toBe(true);
    expect(shouldShowLate(1000 + MAX_LATE_MS, 1000)).toBe(true);
    expect(shouldShowLate(1001 + MAX_LATE_MS, 1000)).toBe(false);
  });
});

describe('learnReminderTime (port of ReminderTimeLearner)', () => {
  const now = at('2026-10-12', 12);
  const day = (d: string, h: number, m: number) => at(d, h, m);
  it('falls back to 07:30 with fewer than 3 days of use', () => {
    expect(learnReminderTime([day('2026-10-11', 6, 0), day('2026-10-10', 6, 0)], UTC, now)).toEqual({ minute: FALLBACK_MINUTE, learned: false });
  });
  it('uses the median of the first session of each day, rounded down to 5 minutes', () => {
    const starts = [day('2026-10-11', 6, 47), day('2026-10-11', 20, 0), day('2026-10-10', 7, 12), day('2026-10-09', 9, 3)];
    expect(learnReminderTime(starts, UTC, now)).toEqual({ minute: 7 * 60 + 10, learned: true });
  });
  it('averages the two middle days for an even count', () => {
    const starts = [day('2026-10-11', 6, 0), day('2026-10-10', 7, 0), day('2026-10-09', 8, 0), day('2026-10-08', 9, 0)];
    expect(learnReminderTime(starts, UTC, now).minute).toBe(7 * 60 + 30);
  });
  it('keeps night owls and early birds inside 05:30..21:30', () => {
    const late = [day('2026-10-11', 23, 40), day('2026-10-10', 23, 50), day('2026-10-09', 23, 30)];
    expect(learnReminderTime(late, UTC, now).minute).toBe(21 * 60 + 30);
    const early = [day('2026-10-11', 3, 40), day('2026-10-10', 4, 0), day('2026-10-09', 4, 30)];
    expect(learnReminderTime(early, UTC, now).minute).toBe(5 * 60 + 30);
  });
  it('ignores sessions older than 14 days and in the future', () => {
    const starts = [day('2026-09-20', 6, 0), day('2026-09-21', 6, 0), day('2026-09-22', 6, 0), day('2026-10-13', 6, 0)];
    expect(learnReminderTime(starts, UTC, now).learned).toBe(false);
  });
  it('reads the time of day on the local wall clock', () => {
    const starts = [at('2026-10-11', 7, 5, NY), at('2026-10-10', 7, 10, NY), at('2026-10-09', 7, 0, NY)];
    expect(learnReminderTime(starts, NY, at('2026-10-12', 12, 0, NY))).toEqual({ minute: 7 * 60 + 5, learned: true });
    expect(learnReminderTime(starts, UTC, at('2026-10-12', 12, 0, NY)).minute).toBe(11 * 60 + 5);
  });
});

describe('daily reminder', () => {
  const day = '2026-10-12'; // a Monday
  it('is not due before its time', () => {
    expect(computeDue(base(at(day, 7, 29)), new Set())).toEqual([]);
  });
  it('is due at its time with Android wording and a link to Today', () => {
    const [d] = computeDue(base(at(day, 7, 30)), new Set());
    expect(d).toMatchObject({ key: `daily:${day}`, kind: 'daily', url: '/', dueAt: at(day, 7, 30) });
    expect(d?.body).toContain('John 3');
  });
  it('still shows when Word is opened up to 3 hours late, then gives up for the day', () => {
    expect(computeDue(base(at(day, 10, 30)), new Set())).toHaveLength(1);
    expect(computeDue(base(at(day, 10, 31)), new Set())).toHaveLength(0);
  });
  it('never repeats the same occurrence, but returns the next day', () => {
    const shown = new Set([`daily:${day}`]);
    expect(computeDue(base(at(day, 8)), shown)).toEqual([]);
    expect(computeDue(base(at('2026-10-13', 8)), shown)).toHaveLength(1);
  });
  it('is skipped when the goal is met or reminders are off', () => {
    expect(computeDue(base(at(day, 8), { goalMet: true }), new Set())).toEqual([]);
    expect(computeDue(base(at(day, 8), { habit: { ...base(0).habit, remindersEnabled: false } }), new Set())).toEqual([]);
  });
  it('uses the learned time in auto mode', () => {
    const starts = [at('2026-10-11', 18, 0), at('2026-10-10', 18, 5), at('2026-10-09', 18, 10)];
    const habit = { ...base(0).habit, reminderMode: 'auto' as const };
    expect(computeDue(base(at(day, 8), { habit, sessionStarts: starts }), new Set())).toEqual([]);
    expect(computeDue(base(at(day, 18, 5), { habit, sessionStarts: starts }), new Set())).toHaveLength(1);
  });
  it('uses the fixed time on a DST day (07:30 New York on 2026-03-08 = 11:30Z)', () => {
    const zone = NY;
    expect(computeDue(base(Date.UTC(2026, 2, 8, 11, 29), { zone }), new Set())).toEqual([]);
    expect(computeDue(base(Date.UTC(2026, 2, 8, 11, 30), { zone }), new Set())).toHaveLength(1);
  });
  it('uses the local day, not the UTC day, for the key', () => {
    // 23:00 on 2026-10-12 in New York is already 2026-10-13 in UTC.
    const zone = NY;
    const habit = { ...base(0).habit, fixedReminderMinute: 22 * 60 + 30 };
    const [d] = computeDue(base(at('2026-10-12', 23, 0, NY), { zone, habit }), new Set());
    expect(d?.key).toBe('daily:2026-10-12');
  });
});

describe('prayer reminders', () => {
  const pb = (now: number, over: Partial<DueInput> = {}) => base(now, { habit: { ...base(0).habit, remindersEnabled: false }, ...over });
  const prayer = (over: Partial<PrayerLite> = {}): PrayerLite => ({
    id: 'p1',
    title: 'Mum',
    details: 'Her surgery',
    who: 'Anna',
    answered: false,
    reminders: [{ minuteOfDay: 9 * 60, days: 0b1111111, enabled: true }],
    ...over,
  });
  const day = '2026-10-12';

  it('fires on matching weekdays only (bit 0 = Monday)', () => {
    const mondayOnly = prayer({ reminders: [{ minuteOfDay: 540, days: 0b0000001, enabled: true }] });
    expect(reminderFiresOn(mondayOnly.reminders[0]!, '2026-10-12')).toBe(true);
    expect(reminderFiresOn(mondayOnly.reminders[0]!, '2026-10-13')).toBe(false);
    const sunday = { minuteOfDay: 540, days: 0b1000000, enabled: true };
    expect(reminderFiresOn(sunday, '2026-10-18')).toBe(true);
  });
  it('is due with the person in the title and a link to the prayer', () => {
    const [d] = computeDue(pb(at(day, 9, 5), { prayers: [prayer()] }), new Set());
    expect(d).toMatchObject({ kind: 'prayer', title: 'Pray for Anna', url: '/prayer/p1', prayerId: 'p1', key: `prayer:p1:0:${day}` });
    expect(d?.body).toBe('Mum\nHer surgery');
  });
  it('says "Time to pray" for your own prayers', () => {
    const [d] = computeDue(pb(at(day, 9, 5), { prayers: [prayer({ who: null, details: '' })] }), new Set());
    expect(d?.title).toBe('Time to pray');
    expect(d?.body).toBe('Mum');
  });
  it('skips answered prayers and disabled reminders', () => {
    expect(computeDue(pb(at(day, 9, 5), { prayers: [prayer({ answered: true })] }), new Set())).toEqual([]);
    expect(computeDue(pb(at(day, 9, 5), { prayers: [prayer({ reminders: [{ minuteOfDay: 540, days: 127, enabled: false }] })] }), new Set())).toEqual([]);
  });
  it('a one-time reminder fires on its date only', () => {
    const once = prayer({ reminders: [{ minuteOfDay: 540, days: 0, date: '2026-10-12', enabled: true }] });
    expect(computeDue(pb(at('2026-10-12', 9, 1), { prayers: [once] }), new Set())).toHaveLength(1);
    expect(computeDue(pb(at('2026-10-13', 9, 1), { prayers: [once] }), new Set())).toEqual([]);
    expect(computeDue(pb(at('2026-10-11', 9, 1), { prayers: [once] }), new Set())).toEqual([]);
  });
  it('dedupes per reminder and day', () => {
    const two = prayer({ reminders: [{ minuteOfDay: 540, days: 127, enabled: true }, { minuteOfDay: 545, days: 127, enabled: true }] });
    const shown = new Set([`prayer:p1:0:${day}`]);
    const due = computeDue(pb(at(day, 9, 10), { prayers: [two] }), shown);
    expect(due.map((d) => d.key)).toEqual([`prayer:p1:1:${day}`]);
  });
  it('a reminder set for 23:30 still shows just after midnight, once', () => {
    const late = prayer({ reminders: [{ minuteOfDay: 23 * 60 + 30, days: 127, enabled: true }] });
    const due = computeDue(pb(at('2026-10-13', 0, 10), { prayers: [late] }), new Set());
    expect(due.map((d) => d.key)).toEqual(['prayer:p1:0:2026-10-12']);
  });
  it('orders several due reminders by their time', () => {
    const a = prayer({ id: 'a', reminders: [{ minuteOfDay: 9 * 60 + 30, days: 127, enabled: true }] });
    const b = prayer({ id: 'b', reminders: [{ minuteOfDay: 9 * 60, days: 127, enabled: true }] });
    expect(computeDue(pb(at(day, 9, 45), { prayers: [a, b] }), new Set()).map((d) => d.prayerId)).toEqual(['b', 'a']);
  });
});

describe('weekly summary', () => {
  const sunday = '2026-10-18';
  it('is due on Sunday 18:30, up to 6 hours late', () => {
    expect(computeDue(base(at(sunday, 18, 29)), new Set()).filter((d) => d.kind === 'weekly')).toEqual([]);
    const [d] = computeDue(base(at(sunday, 18, 30), { goalMet: true }), new Set());
    expect(d).toMatchObject({ kind: 'weekly', url: '/progress', key: `weekly:${sunday}`, title: 'Your week in the Word' });
    expect(d?.body).toBe('You spent 42 min in the Word this week, 3 chapters in John.');
    expect(computeDue(base(at(sunday, 18, 30) + 6 * 60 * MIN, { goalMet: true }), new Set())).toHaveLength(1);
    expect(computeDue(base(at(sunday, 18, 30) + 6 * 60 * MIN + 1, { goalMet: true }), new Set())).toHaveLength(0);
  });
  it('shows just after midnight when Word was closed all evening, only once', () => {
    const now = at('2026-10-19', 0, 20);
    expect(computeDue(base(now, { goalMet: true }), new Set()).map((d) => d.key)).toEqual([`weekly:${sunday}`]);
    expect(computeDue(base(now, { goalMet: true }), new Set([`weekly:${sunday}`]))).toEqual([]);
  });
  it('needs 6 days since the last one, a switched-on setting and some activity', () => {
    expect(computeDue(base(at(sunday, 19), { goalMet: true, lastWeeklyDate: '2026-10-13' }), new Set())).toEqual([]);
    expect(computeDue(base(at(sunday, 19), { goalMet: true, lastWeeklyDate: '2026-10-12' }), new Set())).toHaveLength(1);
    expect(computeDue(base(at(sunday, 19), { goalMet: true, habit: { ...base(0).habit, weeklySummary: false } }), new Set())).toEqual([]);
    expect(computeDue(base(at(sunday, 19), { goalMet: true, weekly: { totalMinutes: 0, chaptersCompleted: 0, topBookName: null, topBookChapters: 0 } }), new Set())).toEqual([]);
  });
  it('the 18:30 time is on the wall clock in DST zones', () => {
    const zone = NY;
    expect(wallMs('2026-11-01', WEEKLY_MINUTE, zone)).toBe(Date.UTC(2026, 10, 1, 23, 30)); // EST, UTC-5
  });
});

describe('copy', () => {
  it('rotates through the four Android messages by day', () => {
    const titles = ['2026-10-12', '2026-10-13', '2026-10-14', '2026-10-15'].map((d) => dailyMessage(d, null, 0).title);
    expect(new Set(titles).size).toBe(4);
  });
  it('mentions a streak of 3 or more on the fourth message only', () => {
    const days = ['2026-10-12', '2026-10-13', '2026-10-14', '2026-10-15'];
    const withStreak = days.map((d) => dailyMessage(d, 'John 3', 5).body).filter((b) => b.includes('5 days running'));
    expect(withStreak).toHaveLength(1);
  });
  it('weekly: pluralises and falls back when only chapters were completed', () => {
    expect(weeklyMessage({ totalMinutes: 5, chaptersCompleted: 1, topBookName: 'John', topBookChapters: 1 })?.body).toBe('You spent 5 min in the Word this week, 1 chapter in John.');
    expect(weeklyMessage({ totalMinutes: 0, chaptersCompleted: 2, topBookName: null, topBookChapters: 0 })?.body).toBe('You made progress in the Word this week.');
  });
});

describe('badge count', () => {
  const p = (over: Partial<PrayerLite> = {}): PrayerLite => ({ id: 'x', title: 't', who: null, answered: false, reminders: [{ minuteOfDay: 8 * 60, days: 127, enabled: true }], ...over });
  const now = at('2026-10-12', 10);
  it('counts active prayers whose reminder time today has passed and that were not prayed today', () => {
    expect(duePrayerCount([p()], now, UTC)).toBe(1);
    expect(duePrayerCount([p()], at('2026-10-12', 7), UTC)).toBe(0); // not yet 08:00
    expect(duePrayerCount([p({ lastPrayed: at('2026-10-12', 9) })], now, UTC)).toBe(0);
    expect(duePrayerCount([p({ lastPrayed: at('2026-10-11', 23) })], now, UTC)).toBe(1);
    expect(duePrayerCount([p({ answered: true }), p({ reminders: [] })], now, UTC)).toBe(0);
  });
  it('adds memory cards and never goes negative', () => {
    expect(badgeCount(3, 2)).toBe(5);
    expect(badgeCount(-1, 0)).toBe(0);
    expect(badgeCount(2.9, 0)).toBe(2);
  });
  describe('applyBadge', () => {
    afterEach(() => resetBadge(undefined));
    it('sets the count, clears at zero and skips repeats', () => {
      const nav = { setAppBadge: vi.fn(async () => undefined), clearAppBadge: vi.fn(async () => undefined) };
      resetBadge(undefined);
      expect(applyBadge(4, nav as never)).toBe(true);
      applyBadge(4, nav as never);
      expect(nav.setAppBadge).toHaveBeenCalledTimes(1);
      expect(nav.setAppBadge).toHaveBeenCalledWith(4);
      applyBadge(0, nav as never);
      expect(nav.clearAppBadge).toHaveBeenCalledTimes(1);
    });
    it('does nothing (and says so) without the Badging API', () => {
      expect(applyBadge(3, {} as never)).toBe(false);
      expect(applyBadge(3, undefined)).toBe(false);
    });
  });
});

describe('shown store (dedupe across reloads)', () => {
  const mem = new Map<string, string>();
  beforeEach(() => {
    mem.clear();
    vi.stubGlobal('localStorage', { getItem: (k: string) => mem.get(k) ?? null, setItem: (k: string, v: string) => void mem.set(k, v) });
  });
  afterEach(() => vi.unstubAllGlobals());
  it('remembers keys per account and forgets old ones', () => {
    const now = Date.UTC(2026, 9, 12);
    markShown('u1', 'daily:2026-10-12', now);
    markShown('u1', 'weekly:2026-10-11', now - 20 * 86_400_000);
    expect([...loadShown('u1', now)]).toEqual(['daily:2026-10-12']);
    expect(loadShown('u2', now).size).toBe(0);
  });
  it('survives broken storage', () => {
    vi.stubGlobal('localStorage', { getItem: () => '{not json', setItem: () => { throw new Error('full'); } });
    expect(loadShown('u1').size).toBe(0);
    expect(() => markShown('u1', 'k')).not.toThrow();
  });
  it('finds the last weekly date', () => {
    expect(lastWeeklyDate(new Set(['daily:2026-10-12', 'weekly:2026-10-04', 'weekly:2026-10-11']))).toBe('2026-10-11');
    expect(lastWeeklyDate(new Set())).toBeNull();
  });
});
