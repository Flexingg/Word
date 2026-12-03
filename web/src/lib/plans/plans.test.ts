/** Ported 1:1 from Android PlansTest.kt (splitter, JSON, schedule, completion, rebalance). */
import { describe, expect, it } from 'vitest';
import { startOfDayMs, type LocalDate } from '../habit/dates';
import {
  autoCompleted,
  averageMsPerVerse,
  dateOf,
  daysBetweenInclusive,
  daysForChaptersPerDay,
  DEFAULT_MS_PER_VERSE,
  dayNumber,
  encodePlan,
  endDate,
  isBehind,
  isFinished,
  minutesWeight,
  missedDays,
  parsePlan,
  parseReference,
  PlanParseError,
  progress,
  split,
  splitByCount,
  status,
  toPlan,
  VIA_LISTEN,
} from './index';
import * as rebalance from './rebalance';
import { dayChapters, isEmptyDay, planDay, totalDays, type ChapterRef, type Plan } from './model';

const NAMES: Record<number, string> = { 1: 'Genesis', 2: 'Exodus', 19: 'Psalms', 20: 'Proverbs', 43: 'John', 45: 'Romans' };
const name = (id: number) => NAMES[id] ?? `Book${id}`;
const bookId = (n: string): number | undefined => {
  for (const [k, v] of Object.entries(NAMES)) if (v.toLowerCase() === n.toLowerCase() || (n === 'Psalm' && Number(k) === 19)) return Number(k);
  return undefined;
};
const ch = (book: number, from: number, to: number): ChapterRef[] => Array.from({ length: to - from + 1 }, (_, i) => ({ book, chapter: from + i }));
const nums = (cs: ChapterRef[]) => cs.map((c) => c.chapter);
const sum = (xs: number[]) => xs.reduce((a, b) => a + b, 0);

describe('PlanSplitter', () => {
  const genesis = ch(1, 1, 50);
  it('splits evenly by count when weights are equal', () => {
    const g = split(genesis, 10, () => 1);
    expect(g.length).toBe(10);
    expect(g.every((x) => x.length === 5)).toBe(true);
    expect(g.flat()).toEqual(genesis);
  });
  it('keeps order and covers every chapter exactly once', () => {
    const g = split(genesis, 7, (c) => 1 + (c.chapter % 5));
    expect(g.flat()).toEqual(genesis);
    expect(g.every((x) => x.length > 0)).toBe(true);
  });
  it('balances by weight, not count', () => {
    const g = split(ch(1, 1, 5), 2, (c) => (c.chapter === 1 ? 4 : 1));
    expect(nums(g[0]!)).toEqual([1]);
    expect(nums(g[1]!)).toEqual([2, 3, 4, 5]);
  });
  it('days are within a few percent of each other for realistic weights', () => {
    const verses: Record<number, number> = { 1: 31, 2: 25, 3: 24, 4: 26, 5: 32, 6: 22, 7: 24, 8: 22, 9: 29, 10: 32 };
    const chapters = [...ch(1, 1, 10), ...ch(2, 1, 10)];
    const w = (c: ChapterRef) => verses[c.chapter] ?? 20;
    const sums = split(chapters, 5, w).map((d) => sum(d.map(w)));
    const avg = sum(sums) / sums.length;
    expect((Math.max(...sums) - Math.min(...sums)) / avg).toBeLessThan(0.3);
  });
  it('more days than chapters gives one chapter per day', () => {
    const g = split(ch(1, 1, 3), 10, () => 1);
    expect(g.length).toBe(3);
    expect(g.every((x) => x.length === 1)).toBe(true);
  });
  it('one day holds everything', () => {
    expect(split(genesis, 1, () => 1).length).toBe(1);
    expect(split(genesis, 1, () => 1)[0]!.length).toBe(50);
  });
  it('empty and invalid inputs', () => {
    expect(split([], 5, () => 1)).toEqual([]);
    expect(split(genesis, 0, () => 1)).toEqual([]);
    expect(splitByCount(genesis, 0)).toEqual([]);
  });
  it('zero or missing weights never create empty days', () => {
    expect(split(ch(1, 1, 6), 3, () => 0).map((x) => x.length)).toEqual([2, 2, 2]);
    expect(split(ch(1, 1, 6), 3, () => NaN).length).toBe(3);
  });
  it('one huge chapter gets its own day', () => {
    const g = split(ch(19, 117, 119), 3, (c) => (c.chapter === 119 ? 100 : 1));
    expect(g.map((d) => nums(d))).toEqual([[117], [118], [119]]);
  });
  it('chapters per day', () => {
    const g = splitByCount(genesis, 3);
    expect(g.length).toBe(17);
    expect(g.at(-1)!.length).toBe(2);
    expect(daysForChaptersPerDay(50, 3)).toBe(17);
    expect(daysForChaptersPerDay(0, 3)).toBe(0);
  });
  it('daysBetween is inclusive', () => {
    expect(daysBetweenInclusive('2026-10-01', '2026-10-30')).toBe(30);
    expect(daysBetweenInclusive('2026-10-01', '2026-10-01')).toBe(1);
    expect(daysBetweenInclusive('2026-10-02', '2026-10-01')).toBe(0);
  });
  it('minutes weight falls back to verses', () => {
    expect(minutesWeight(10, 120_000, 9000)).toBeCloseTo(2, 9);
    expect(minutesWeight(10, null, 9000)).toBeCloseTo(1.5, 9);
    expect(minutesWeight(10, 0, 9000)).toBeCloseTo(1.5, 9);
    expect(averageMsPerVerse([[10, 100_000], [10, 100_000]])).toBeCloseTo(10_000, 9);
    expect(averageMsPerVerse([])).toBe(DEFAULT_MS_PER_VERSE);
  });
  it('balancing by minutes differs from by verses', () => {
    const chapters = ch(1, 1, 4);
    const verses = () => 10;
    const minutes = (c: ChapterRef) => (c.chapter === 2 ? 20 : 10);
    expect(split(chapters, 2, verses).map((x) => x.length)).toEqual([2, 2]);
    expect(split(chapters, 2, minutes).map((x) => x.length)).toEqual([2, 2]);
    const skew = (c: ChapterRef) => (c.chapter === 1 ? 30 : 10);
    expect(split(chapters, 2, skew).map((x) => x.length)).toEqual([1, 3]);
  });
  it('toPlan builds sections per run', () => {
    const plan = toPlan('p', 'P', 'd', 'i', [[...ch(1, 49, 50), ...ch(2, 1, 1)], ch(2, 2, 3)], name);
    expect(plan.days[0]!.sections[0]!.reference).toBe('Genesis 49-50');
    expect(plan.days[0]!.sections[1]!.reference).toBe('Exodus 1');
    expect(plan.days[1]!.sections[0]!.reference).toBe('Exodus 2-3');
    expect(plan.custom).toBe(true);
  });
});

describe('PlanJson', () => {
  const sample = JSON.stringify({
    id: 'x', name: 'X', description: 'd', totalDays: 2, startMode: 'subscription', icon: 'menu_book',
    readings: [
      { day: 1, sections: [{ label: 'OT', reference: 'Genesis 1' }, { label: 'Psalms', reference: 'Psalms 23' }] },
      { day: 2, sections: [{ label: 'Gospel', reference: 'John 1-3' }] },
    ],
  });
  it('parses the WordWideWeb format', () => {
    const p = parsePlan(sample, bookId);
    expect(p.id).toBe('x');
    expect(totalDays(p)).toBe(2);
    expect(dayChapters(p.days[0]!)).toEqual([{ book: 1, chapter: 1 }, { book: 19, chapter: 23 }]);
    expect(dayChapters(p.days[1]!)).toEqual([{ book: 43, chapter: 1 }, { book: 43, chapter: 2 }, { book: 43, chapter: 3 }]);
  });
  it('references with verses, ranges and lists', () => {
    expect(parseReference('Psalm 119:1-88', bookId)).toEqual([{ book: 19, chapter: 119 }]);
    expect(parseReference('Genesis 1-2; Exodus 1', bookId)).toEqual([{ book: 1, chapter: 1 }, { book: 1, chapter: 2 }, { book: 2, chapter: 1 }]);
    expect(parseReference('John 1–2', bookId).length).toBe(2);
  });
  it('rejects bad references', () => {
    for (const bad of ['Nonsense 1', 'Genesis', 'Genesis 0', 'Genesis 3-2', '', 'Genesis x']) {
      expect(() => parseReference(bad, bookId), bad).toThrow(PlanParseError);
    }
    expect(() => parseReference('Genesis 51', bookId, () => 50)).toThrow(PlanParseError);
  });
  it('rejects malformed plans', () => {
    for (const bad of ['not json', '{}', '{"id":"a","name":"b","readings":[{"day":2,"sections":[]}]}']) {
      expect(() => parsePlan(bad, bookId), bad).toThrow(PlanParseError);
    }
  });
  it('round trips', () => {
    const p = parsePlan(sample, bookId);
    expect(parsePlan(encodePlan(p), bookId)).toEqual(p);
  });
  it('empty moved days survive the round trip', () => {
    const p0 = parsePlan(sample, bookId);
    const p: Plan = { ...p0, days: [{ day: 1, sections: [] }, p0.days[1]!] };
    expect(isEmptyDay(parsePlan(encodePlan(p), bookId).days[0]!)).toBe(true);
  });
});

describe('PlanSchedule', () => {
  const start = '2026-10-01';
  const plan = toPlan('p', 'P', '', '', ch(1, 1, 10).map((c) => [c]), name, false);
  it('day numbers', () => {
    expect(dayNumber(start, start)).toBe(1);
    expect(dayNumber(start, '2026-10-06')).toBe(6);
    expect(dayNumber(start, '2026-09-30')).toBe(0);
    expect(endDate(plan, start)).toBe('2026-10-10');
    expect(dateOf(start, 3)).toBe('2026-10-03');
  });
  it('missed and behind', () => {
    expect(missedDays(plan, new Set([3]), 5)).toEqual([1, 2, 4]);
    expect(isBehind(plan, new Set([3]), 5)).toBe(true);
    expect(isBehind(plan, new Set([1, 2, 3]), 5)).toBe(false);
    expect(isBehind(plan, new Set(), 2)).toBe(false); // one missed day is fine
  });
  it('statuses', () => {
    const done = new Set([1]);
    expect(status(plan, 1, done, 3)).toBe('done');
    expect(status(plan, 2, done, 3)).toBe('missed');
    expect(status(plan, 3, done, 3)).toBe('today');
    expect(status(plan, 4, done, 3)).toBe('upcoming');
  });
  it('progress', () => {
    expect(progress(plan, new Set([1, 2, 3]))).toBeCloseTo(0.3, 3);
    expect(isFinished(plan, new Set(Array.from({ length: 10 }, (_, i) => i + 1)))).toBe(true);
  });
});

describe('PlanCompletion', () => {
  const zone = 'UTC';
  const start: LocalDate = '2026-10-01';
  const at = (d: LocalDate, h = 12) => startOfDayMs(d, zone) + h * 3_600_000;
  const plan = toPlan('p', 'P', '', '', [ch(43, 1, 2), ch(43, 3, 3), ch(43, 4, 4)], name, false);
  const lookup = (m: Map<string, { readAt?: number; listenedAt?: number }>) => (c: ChapterRef) => m.get(`${c.book}:${c.chapter}`);

  it('read or listened after the day start completes it', () => {
    const times = new Map([['43:1', { readAt: at(start) }], ['43:2', { listenedAt: at(start, 15) }]]);
    expect(autoCompleted(plan, start, start, zone, lookup(times), new Set())).toEqual(new Map([[1, 'read']]));
  });
  it('all listened is via listen', () => {
    const r = autoCompleted(plan, start, start, zone, () => ({ listenedAt: at(start) }), new Set());
    expect(r).toEqual(new Map([[1, VIA_LISTEN]]));
  });
  it('before the day start does not count', () => {
    const r = autoCompleted(plan, start, start, zone, () => ({ readAt: at('2026-09-30') }), new Set());
    expect(r.size).toBe(0);
  });
  it('catch-up reading counts for earlier days', () => {
    const today = '2026-10-03';
    const r = autoCompleted(plan, start, today, zone, () => ({ readAt: at(today) }), new Set());
    expect(new Set(r.keys())).toEqual(new Set([1, 2, 3]));
  });
  it('future days and done days are skipped', () => {
    const r = autoCompleted(plan, start, '2026-10-02', zone, () => ({ readAt: at('2026-10-06') }), new Set([1]));
    expect(new Set(r.keys())).toEqual(new Set([2]));
  });
  it('moved days are ignored', () => {
    const p: Plan = { ...plan, days: [{ day: 1, sections: [] }, ...plan.days.slice(1)] };
    const r = autoCompleted(p, start, '2026-10-03', zone, () => ({ readAt: at(start) }), new Set());
    expect(r.has(1)).toBe(false);
  });
});

describe('PlanRebalance', () => {
  // 10 days, one chapter of John per day (John 1..10).
  const plan = toPlan('p', 'P', '', '', Array.from({ length: 10 }, (_, i) => ch(43, i + 1, i + 1)), name, false);
  const chaptersOf = (p: Plan) => p.days.flatMap(dayChapters).map((c) => c.chapter);

  it('spread keeps the end date and every chapter', () => {
    const r = rebalance.spread(plan, new Set([3, 4]), 5, name);
    expect(totalDays(r)).toBe(10);
    expect(isEmptyDay(planDay(r, 1)!) && isEmptyDay(planDay(r, 2)!)).toBe(true);
    expect(new Set(r.days.filter((d) => !isEmptyDay(d) && d.day < 5).map((d) => d.day))).toEqual(new Set([3, 4]));
    const remaining = r.days.filter((d) => d.day >= 5).flatMap(dayChapters).map((c) => c.chapter);
    expect(remaining).toEqual([1, 2, 5, 6, 7, 8, 9, 10]);
    // 8 chapters over 6 open days: no day gets more than 2.
    expect(r.days.filter((d) => d.day >= 5).every((d) => dayChapters(d).length >= 1 && dayChapters(d).length <= 2)).toBe(true);
    expect(missedDays(r, new Set([3, 4]), 5).length).toBe(0);
  });
  it('spread is a no-op when nothing is missed', () => {
    expect(rebalance.spread(plan, new Set([1, 2, 3, 4]), 5, name)).toEqual(plan);
  });
  it('spread balances by weight', () => {
    const r = rebalance.spread(plan, new Set(), 9, name, (c) => (c.chapter === 1 ? 10 : 1));
    expect(nums(dayChapters(planDay(r, 9)!))).toEqual([1]);
    expect(nums(dayChapters(planDay(r, 10)!))).toEqual([2, 3, 4, 5, 6, 7, 8, 9, 10]);
  });
  it('spread skips read-ahead days', () => {
    const r = rebalance.spread(plan, new Set([8]), 5, name);
    expect(nums(dayChapters(planDay(r, 8)!))).toEqual([8]);
    expect(r.days.filter((d) => d.day !== 8).flatMap(dayChapters).some((c) => c.chapter === 8)).toBe(false);
  });
  it('spread after the plan end falls back to shifting', () => {
    const r = rebalance.spread(plan, new Set([1, 2, 3, 4, 5, 6, 7, 8]), 11, name);
    expect(nums(dayChapters(planDay(r, 11)!))).toEqual([9]);
    expect(nums(dayChapters(planDay(r, 12)!))).toEqual([10]);
    expect(totalDays(r)).toBe(12);
  });
  it('shift moves the end date by the missed count', () => {
    const r = rebalance.shiftEndDate(plan, new Set([3, 4]), 5, name);
    expect(totalDays(r)).toBe(12); // 2 missed days
    expect(nums(dayChapters(planDay(r, 5)!))).toEqual([1]);
    expect(nums(dayChapters(planDay(r, 6)!))).toEqual([2]);
    expect(nums(dayChapters(planDay(r, 7)!))).toEqual([5]);
    expect(nums(dayChapters(planDay(r, 12)!))).toEqual([10]);
    expect(isEmptyDay(planDay(r, 1)!) && isEmptyDay(planDay(r, 2)!)).toBe(true);
    expect(endDate(r, '2026-01-01')).toBe('2026-01-12');
  });
  it('shift keeps read-ahead days in place', () => {
    const r = rebalance.shiftEndDate(plan, new Set([7]), 5, name);
    expect(nums(dayChapters(planDay(r, 7)!))).toEqual([7]);
    expect(chaptersOf(r).sort((a, b) => a - b)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9, 10]);
  });
  it('shift is a no-op when nothing is missed', () => {
    expect(rebalance.shiftEndDate(plan, new Set(), 1, name)).toEqual(plan);
  });
  it('neither option loses or duplicates chapters', () => {
    const done = new Set([2, 3]);
    for (const r of [rebalance.spread(plan, done, 7, name), rebalance.shiftEndDate(plan, done, 7, name)]) {
      expect(chaptersOf(r).sort((a, b) => a - b)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9, 10]);
      expect(planDay(r, 7)).toBeDefined();
    }
  });
});
