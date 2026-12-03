/** Ported 1:1 from Android StatsCalculatorTest, YearInReviewTest, VerseOfDayTest and MilestoneTest. */
import { describe, expect, it } from 'vitest';
import { addDays, dayOfWeek, isValidDate, localDateOf, minusDays, startOfDayMs, toEpochDay, fromEpochDay, previousOrSame, type LocalDate, type Zone } from './dates';
import {
  coverage,
  dailyActivity,
  goalProgress,
  heatmap,
  streaks,
  weekDots,
  weeklySummary,
  EMPTY_STREAK,
} from './stats';
import { ALL_MILESTONES, newlyAchieved, FIRST_BOOK, FIRST_CHAPTER, NEW_TESTAMENT, OLD_TESTAMENT, WHOLE_BIBLE } from './milestones';
import { summarizeYear, yearIsEmpty, yearsWithActivity } from './yearInReview';
import { parseVerseList, pickForDate, verseOfDayIndex } from './verseOfDay';
import { dayActivity, totalsAny, totalsComplete, totalsFraction, type BookInfo, type ChapterEvent, type ChapterProgressRow, type SessionKindId, type SessionRecord, type StreakRule, type DailyGoal } from './types';

const utc: Zone = 'UTC';
const ny: Zone = 'America/New_York';
const today: LocalDate = '2026-10-12';

/** Epoch ms of a local wall time (like `LocalDateTime.of(date, LocalTime.of(h, m)).atZone(zone)`). */
function ms(date: LocalDate, h = 9, m = 0, zone: Zone = utc): number {
  return startOfDayMs(date, zone) + (h * 60 + m) * 60_000 + zoneShift(date, h, m, zone);
}
/** Corrects for DST changes between midnight and the wall time. */
function zoneShift(date: LocalDate, h: number, m: number, zone: Zone): number {
  const naive = startOfDayMs(date, zone) + (h * 60 + m) * 60_000;
  // find the instant whose wall clock reads h:m on that date
  for (const delta of [0, -3_600_000, 3_600_000]) {
    const t = naive + delta;
    const parts = new Intl.DateTimeFormat('en-US', { timeZone: zone, hourCycle: 'h23', hour: '2-digit', minute: '2-digit' }).formatToParts(new Date(t));
    const hh = Number(parts.find((p) => p.type === 'hour')!.value);
    const mm = Number(parts.find((p) => p.type === 'minute')!.value);
    if (localDateOf(t, zone) === date && hh === h && mm === m) return delta;
  }
  return 0;
}

function session(date: LocalDate, seconds: number, kind: SessionKindId = 'read', zone: Zone = utc, h = 9): SessionRecord {
  const start = ms(date, h, 0, zone);
  return { startMs: start, endMs: start + seconds * 1000, kind, seconds };
}
function daily(days: [LocalDate, number][], zone: Zone = utc) {
  return dailyActivity(days.map(([d, s]) => session(d, s, 'read', zone)), [], [], zone);
}
const daysBack = (...offsets: number[]) => daily(offsets.map((o) => [minusDays(today, o), 600]));
const range = (a: number, b: number) => Array.from({ length: b - a + 1 }, (_, i) => a + i);

describe('dates', () => {
  it('epoch days, weekdays and zones', () => {
    expect(toEpochDay('1970-01-01')).toBe(0);
    expect(fromEpochDay(20_000)).toBe('2024-10-04');
    expect(dayOfWeek('2026-10-12')).toBe(1); // Monday
    expect(dayOfWeek('2026-10-18')).toBe(7);
    expect(previousOrSame('2026-10-14', 1)).toBe('2026-10-12');
    expect(previousOrSame('2026-10-14', 7)).toBe('2026-10-11');
    expect(isValidDate('2026-02-30')).toBe(false);
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01');
    expect(startOfDayMs('2026-03-08', ny) - startOfDayMs('2026-03-07', ny)).toBe(24 * 3_600_000);
    expect(startOfDayMs('2026-03-09', ny) - startOfDayMs('2026-03-08', ny)).toBe(23 * 3_600_000);
    expect(startOfDayMs('2026-11-02', ny) - startOfDayMs('2026-11-01', ny)).toBe(25 * 3_600_000);
  });
});

describe('per-day totals', () => {
  it('reading and listening both count toward the day', () => {
    const d = dailyActivity([session(today, 300), session(today, 180, 'listen', utc, 20)], [], [], utc);
    const a = d.get(today)!;
    expect(a.readSeconds).toBe(300);
    expect(a.listenSeconds).toBe(180);
    expect(Math.trunc((a.readSeconds + a.listenSeconds) / 60)).toBe(8);
  });
  it('multiple sessions in a day add', () => {
    const d = dailyActivity([session(today, 120), session(today, 120, 'read', utc, 12), session(today, 120, 'read', utc, 18)], [], [], utc);
    expect(d.get(today)!.readSeconds).toBe(360);
    expect(d.size).toBe(1);
  });
  it('a session across local midnight is split by wall time', () => {
    const start = ms(minusDays(today, 1), 23, 50);
    const s: SessionRecord = { startMs: start, endMs: start + 20 * 60_000, kind: 'listen', seconds: 1200 };
    const d = dailyActivity([s], [], [], utc);
    expect(d.get(minusDays(today, 1))!.listenSeconds).toBe(600);
    expect(d.get(today)!.listenSeconds).toBe(600);
  });
  it('midnight boundary is local, not UTC', () => {
    const s = session(today, 600, 'read', ny, 23);
    expect([...dailyActivity([s], [], [], ny).keys()]).toEqual([today]);
    expect([...dailyActivity([s], [], [], utc).keys()]).toEqual([addDays(today, 1)]);
  });
  it('DST spring-forward day is 23 hours and the split still sums up', () => {
    const day = '2026-03-08';
    const start = ms(minusDays(day, 1), 23, 0, ny);
    const s: SessionRecord = { startMs: start, endMs: start + 3 * 3_600_000, kind: 'read', seconds: 3600 };
    const d = dailyActivity([s], [], [], ny);
    expect([...d.values()].reduce((a, x) => a + x.readSeconds, 0)).toBe(3600);
    expect(d.get(minusDays(day, 1))!.readSeconds).toBe(1200);
  });
  it('DST fall-back day has 25 hours', () => {
    const day = '2026-11-01';
    const d = dailyActivity([session(day, 300, 'read', ny)], [], [], ny);
    expect(d.get(day)!.readSeconds).toBe(300);
    expect(streaks(d, day).current).toBe(1);
  });
  it('streak across a DST change', () => {
    const days = range(0, 4).map((i) => addDays('2026-03-06', i));
    const d = dailyActivity(days.map((x) => session(x, 300, 'read', ny, 23)), [], [], ny);
    expect(streaks(d, days[4]!).current).toBe(5);
  });
  it('chapters and plan days per day', () => {
    const e: ChapterEvent[] = [
      { chapterId: 43003, atMs: ms(today), listened: false },
      { chapterId: 43003, atMs: ms(today, 20), listened: true },
      { chapterId: 43004, atMs: ms(today, 21), listened: true },
    ];
    const d = dailyActivity([], e, [ms(today), ms(today, 10)], utc);
    expect(d.get(today)!.chapters).toBe(2);
    expect(d.get(today)!.planDays).toBe(2);
  });
});

describe('goals', () => {
  it('minutes goal', () => {
    const g: DailyGoal = { type: 'minutes', value: 5 };
    expect(goalProgress(daily([[today, 299]]).get(today), g).met).toBe(false);
    const p = goalProgress(daily([[today, 300]]).get(today), g);
    expect(p.met).toBe(true);
    expect(p.fraction).toBe(1);
    expect(goalProgress(daily([[today, 150]]).get(today), g).fraction).toBeCloseTo(0.5, 3);
  });
  it('chapters goal counts read and listened', () => {
    const d = dailyActivity([], [{ chapterId: 1001, atMs: ms(today), listened: false }, { chapterId: 1002, atMs: ms(today), listened: true }], [], utc);
    expect(goalProgress(d.get(today), { type: 'chapters', value: 2 }).met).toBe(true);
    expect(goalProgress(d.get(today), { type: 'chapters', value: 3 }).met).toBe(false);
  });
  it('plan goal and its fallback', () => {
    const g: DailyGoal = { type: 'plan', value: 0 };
    expect(goalProgress(null, g, { done: 1, total: 2 }).fraction).toBe(0.5);
    expect(goalProgress(null, g, { done: 2, total: 2 }).met).toBe(true);
    expect(goalProgress(null, g, { done: 0, total: 0 }).met).toBe(false);
    expect(goalProgress(daily([[today, 90]]).get(today), g, { done: 0, total: 0 }).met).toBe(true);
  });
  it('goal-met rule needs the goal but any-activity does not', () => {
    const d = daily([[minusDays(today, 1), 90], [today, 90]]);
    const goal: DailyGoal = { type: 'minutes', value: 5 };
    expect(streaks(d, today, 'any_activity', goal).current).toBe(2);
    expect(streaks(d, today, 'goal_met', goal).current).toBe(0);
  });
  it('too short to count as active, unless a chapter was finished', () => {
    expect(streaks(daily([[today, 20]]), today).current).toBe(0);
    const d = dailyActivity([session(today, 20)], [{ chapterId: 1001, atMs: ms(today), listened: false }], [], utc);
    expect(streaks(d, today).current).toBe(1);
  });
});

describe('streaks and grace days', () => {
  it('no activity, no streak', () => {
    const s = streaks(new Map(), today);
    expect(s).toEqual(EMPTY_STREAK);
    expect([s.current, s.longest, s.graceHeld]).toEqual([0, 0, 0]);
  });
  it('consecutive days build a streak', () => {
    const s = streaks(daysBack(0, 1, 2), today);
    expect([s.current, s.longest, s.todayDone]).toEqual([3, 3, true]);
  });
  it('today not yet done does not break the streak', () => {
    const s = streaks(daysBack(1, 2, 3), today);
    expect([s.current, s.todayDone]).toEqual([3, false]);
  });
  it('a missed day without grace resets the streak', () => {
    const s = streaks(daysBack(0, 1, 3, 4, 5), today);
    expect([s.current, s.longest, s.graceHeld, s.runs.length]).toEqual([2, 3, 0, 2]);
  });
  it('seven-day streak earns one grace', () => {
    const s = streaks(daysBack(...range(0, 6)), today);
    expect([s.current, s.graceHeld, s.graceEarnedToday, s.daysToNextGrace]).toEqual([7, 1, true, 7]);
  });
  it('grace is capped at two', () => {
    const s = streaks(daysBack(...range(0, 22)), today);
    expect([s.graceHeld, s.current]).toEqual([2, 23]);
  });
  it('a grace day protects a missed day', () => {
    const s = streaks(daysBack(0, 1, 3, 4, 5, 6, 7, 8, 9), today);
    expect([...s.protectedDates]).toEqual([minusDays(today, 2)]);
    expect([s.current, s.graceHeld, s.runs.length]).toEqual([9, 0, 1]);
  });
  it('protected yesterday is reported', () => {
    const s = streaks(daysBack(2, 3, 4, 5, 6, 7, 8), today);
    expect([s.protectedYesterday, s.current, s.graceHeld]).toEqual([true, 7, 0]);
  });
  it('two missed days consume two graces', () => {
    const s = streaks(daysBack(0, ...range(3, 16)), today);
    expect(new Set(s.protectedDates)).toEqual(new Set([minusDays(today, 1), minusDays(today, 2)]));
    expect([s.current, s.graceHeld]).toEqual([15, 0]);
  });
  it('three missed days break after the graces run out', () => {
    const s = streaks(daysBack(0, ...range(4, 17)), today);
    expect([s.current, s.longest, s.graceHeld]).toEqual([1, 14, 0]);
  });
  it('grace is not spent while a streak is zero', () => {
    const s = streaks(daysBack(0, 5, 6), today);
    expect(s.current).toBe(1);
    expect(s.protectedDates.size).toBe(0);
  });
  it('longest survives a reset', () => {
    const s = streaks(daysBack(0, 10, 11, 12, 13, 14), today);
    expect([s.current, s.longest]).toEqual([1, 5]);
  });
  it('goal-met rule with minutes goal', () => {
    const d = daily([[today, 600], [minusDays(today, 1), 300], [minusDays(today, 2), 120]]);
    expect(streaks(d, today, 'goal_met', { type: 'minutes', value: 5 }).current).toBe(2);
  });
  it('plan goal streak uses plan days in history and today progress', () => {
    const d = dailyActivity([], [], [ms(minusDays(today, 1))], utc);
    const goal: DailyGoal = { type: 'plan', value: 0 };
    const rule: StreakRule = 'goal_met';
    expect(streaks(d, today, rule, goal, { done: 2, total: 2 }).current).toBe(2);
    expect(streaks(d, today, rule, goal, { done: 1, total: 2 }).current).toBe(1);
  });
});

describe('heatmap and week dots', () => {
  it('covers six months and levels', () => {
    const d = daily([[today, 40 * 60], [minusDays(today, 1), 3 * 60], [minusDays(today, 100), 10 * 60]]);
    const h = heatmap(d, today, 26, 1);
    expect(h.weeks.length).toBe(26);
    expect(h.weeks.every((w) => w.length === 7)).toBe(true);
    expect(dayOfWeek(h.firstDay)).toBe(1);
    const cells = h.weeks.flat().filter((c) => c !== null);
    const at = (x: LocalDate) => cells.find((c) => c!.date === x)!;
    expect(at(today).level).toBe(4);
    expect(at(minusDays(today, 1)).level).toBe(1);
    expect(at(minusDays(today, 100)).level).toBe(2);
    expect(at(minusDays(today, 5)).level).toBe(0);
    expect(h.activeDays).toBe(3);
    expect(h.totalMinutes).toBe(53);
    expect(h.weeks.at(-1)![6]).toBeNull();
    expect(h.weeks.at(-1)![0]).not.toBeNull();
  });
  it('week dots mark active, today, future and protected', () => {
    const d = daysBack(0, 1);
    const s = streaks(d, today);
    const dots = weekDots(d, today, s, 'any_activity', { type: 'minutes', value: 5 }, 7); // Sun 11 .. Sat 17
    expect(dots.length).toBe(7);
    expect(dots[0]!.active && dots[1]!.active && dots[1]!.isToday).toBe(true);
    expect(dots[2]!.isFuture).toBe(true);
  });
});

describe('coverage', () => {
  const books: BookInfo[] = [
    { id: 1, name: 'Genesis', chapterCount: 3, isNewTestament: false },
    { id: 2, name: 'Exodus', chapterCount: 2, isNewTestament: false },
    { id: 40, name: 'Matthew', chapterCount: 2, isNewTestament: true },
  ];
  it('read, listened, both', () => {
    const p: ChapterProgressRow[] = [
      { chapterId: 1001, readAt: 5, listenedAt: null },
      { chapterId: 1002, readAt: null, listenedAt: 6 },
      { chapterId: 1003, readAt: 1, listenedAt: 2 },
      { chapterId: 40001, readAt: 1, listenedAt: null },
    ];
    const c = coverage(p, books);
    const gen = c.books[0]!;
    expect(gen.cells).toEqual(['read', 'listened', 'both']);
    expect(gen.totals).toEqual({ chapters: 3, read: 2, listened: 2, both: 1 });
    expect(totalsAny(gen.totals)).toBe(3);
    expect(totalsComplete(gen.totals)).toBe(true);
    expect(c.oldTestament).toEqual({ chapters: 5, read: 2, listened: 2, both: 1 });
    expect(c.newTestament).toEqual({ chapters: 2, read: 1, listened: 0, both: 0 });
    expect(c.whole.chapters).toBe(7);
    expect(totalsAny(c.whole)).toBe(4);
    expect(totalsFraction(c.books[2]!.totals)).toBe(0.5);
  });
  it('empty coverage', () => {
    const c = coverage([], books);
    expect(totalsAny(c.whole)).toBe(0);
    expect(totalsComplete(c.whole)).toBe(false);
  });
});

describe('weekly summary', () => {
  it('finds the top book', () => {
    const d = daily([[today, 1800], [minusDays(today, 3), 1080], [minusDays(today, 9), 3600]]);
    const listen = dailyActivity([session(today, 600, 'listen')], [], [], utc);
    for (const [k, v] of listen) d.set(k, { ...d.get(k)!, listenSeconds: v.listenSeconds });
    const e: ChapterEvent[] = [
      { chapterId: 45001, atMs: ms(today), listened: false },
      { chapterId: 45002, atMs: ms(minusDays(today, 1)), listened: false },
      { chapterId: 45003, atMs: ms(minusDays(today, 2)), listened: true },
      { chapterId: 43001, atMs: ms(today), listened: false },
      { chapterId: 45004, atMs: ms(minusDays(today, 10)), listened: false },
    ];
    const w = weeklySummary(d, e, today, utc);
    expect(w.readMinutes).toBe(48);
    expect(w.listenMinutes).toBe(10);
    expect(w.readMinutes + w.listenMinutes).toBe(58);
    expect(w.topBook).toBe(45);
    expect(w.topBookChapters).toBe(3);
    expect(w.chaptersCompleted).toBe(4);
    expect(w.activeDays).toBe(2);
  });
});

describe('year in review', () => {
  const dayOf = (y: number, m: number, d: number, read = 0, listen = 0): [LocalDate, ReturnType<typeof dayActivity>] => {
    const date = `${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
    return [date, dayActivity(date, { readSeconds: read, listenSeconds: listen })];
  };
  const at = (y: number, m: number, d: number) => startOfDayMs(`${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`, utc);

  it('summarizes only the requested year', () => {
    const daily = new Map([dayOf(2025, 12, 31, 600), dayOf(2026, 3, 1, 1200, 600), dayOf(2026, 3, 2, 600), dayOf(2026, 7, 4, 0, 600)]);
    const events: ChapterEvent[] = [
      { chapterId: 43003, atMs: at(2026, 3, 1), listened: false },
      { chapterId: 43003, atMs: at(2026, 7, 4), listened: false },
      { chapterId: 43004, atMs: at(2026, 3, 2), listened: true },
      { chapterId: 19023, atMs: at(2026, 7, 4), listened: true },
      { chapterId: 1001, atMs: at(2025, 12, 31), listened: false },
    ];
    const runs = [
      { start: '2025-12-20', end: '2026-01-05', length: 17 },
      { start: '2026-03-01', end: '2026-03-02', length: 2 },
    ];
    const s = summarizeYear(2026, daily, events, runs, new Map([[43003, 36], [43004, 54], [19023, 6]]), utc);
    expect(s.readMinutes).toBe(30);
    expect(s.listenMinutes).toBe(20);
    expect(s.activeDays).toBe(3);
    expect(s.chaptersRead).toBe(1);
    expect(s.chaptersListened).toBe(2);
    expect(s.versesRead).toBe(36);
    expect(s.versesListened).toBe(60);
    expect(s.longestStreak).toBe(5);
    expect(s.topBook).toBe(43);
    expect(s.topBookChapters).toBe(2);
    expect(s.busiestMonth).toBe(3);
    expect(s.busiestMonthMinutes).toBe(40);
  });
  it('empty year', () => {
    const s = summarizeYear(2026, new Map(), [], [], new Map(), utc);
    expect(yearIsEmpty(s)).toBe(true);
    expect(s.topBook).toBeNull();
    expect(s.busiestMonth).toBeNull();
    expect(s.longestStreak).toBe(0);
  });
  it('years listed newest first', () => {
    const daily = new Map([dayOf(2024, 5, 1, 300)]);
    expect(yearsWithActivity(daily, [{ chapterId: 1001, atMs: at(2026, 1, 2), listened: false }], utc)).toEqual([2026, 2024]);
  });
});

describe('verse of the day', () => {
  const list = Array.from({ length: 365 }, (_, i) => `Ref ${i + 1}`);
  it('same date, same verse', () => {
    expect(pickForDate(list, '2026-10-12')).toBe(pickForDate(list, '2026-10-12'));
  });
  it('consecutive days cycle through the whole list', () => {
    const seen = new Set(range(0, 364).map((i) => pickForDate(list, addDays('2026-01-01', i))));
    expect(seen.size).toBe(365);
    expect(pickForDate(list, '2026-01-01')).not.toBe(pickForDate(list, '2026-01-02'));
    expect(pickForDate(list, '2026-01-01')).toBe(pickForDate(list, addDays('2026-01-01', 365)));
  });
  it('works before the epoch', () => {
    const i = verseOfDayIndex('1960-05-05', 365);
    expect(i >= 0 && i <= 364).toBe(true);
  });
  it('parses the list ignoring comments and blanks', () => {
    expect(parseVerseList('# c\n\nJohn 3:16\n  Psalm 23  \n')).toEqual(['John 3:16', 'Psalm 23']);
  });
  it('the Android epoch-day index is reproduced (2026-10-12)', () => {
    // 2026-10-12 is epoch day 20738; 20738 mod 365 = 298 (same as Math.floorMod on Android).
    expect(toEpochDay('2026-10-12')).toBe(20738);
    expect(verseOfDayIndex('2026-10-12', 365)).toBe(298);
  });
});

describe('milestones', () => {
  const books: BookInfo[] = [
    { id: 1, name: 'Genesis', chapterCount: 2, isNewTestament: false },
    { id: 40, name: 'Matthew', chapterCount: 1, isNewTestament: true },
  ];
  const cov = (...ids: number[]) => coverage(ids.map((id) => ({ chapterId: id, readAt: 1, listenedAt: null })), books);
  it('first chapter', () => {
    expect(newlyAchieved(cov(1001), 0, new Set()).map((m) => m.id)).toEqual([FIRST_CHAPTER]);
  });
  it('first book and new testament', () => {
    const m = newlyAchieved(cov(40001), 0, new Set()).map((x) => x.id);
    expect(m).toContain(FIRST_BOOK);
    expect(m).toContain(NEW_TESTAMENT);
    expect(m).not.toContain(OLD_TESTAMENT);
  });
  it('whole Bible, firing only once', () => {
    const all = newlyAchieved(cov(1001, 1002, 40001), 0, new Set());
    expect(all.some((m) => m.id === WHOLE_BIBLE)).toBe(true);
    expect(newlyAchieved(cov(1001, 1002, 40001), 0, new Set(all.map((m) => m.id)))).toEqual([]);
  });
  it('streak milestones', () => {
    expect(newlyAchieved(cov(), 31, new Set()).map((m) => m.id)).toEqual(['streak_7', 'streak_30']);
    expect(newlyAchieved(cov(), 365, new Set()).some((m) => m.id === 'streak_365')).toBe(true);
  });
  it('ids match Android', () => {
    expect(ALL_MILESTONES.map((m) => m.id)).toEqual([
      'first_chapter', 'first_book', 'old_testament', 'new_testament', 'whole_bible', 'streak_7', 'streak_30', 'streak_100', 'streak_365',
    ]);
  });
});
