import { describe, expect, it, vi } from 'vitest';
import {
  buildLayerItems,
  chaptersOf,
  dayLabel,
  decodeDay,
  encodeDay,
  followLive,
  followTarget,
  layerForChapter,
  overlaps,
  parseLayerItems,
  personColor,
  rangeLabel,
  readPlan,
  readStudy,
  scheduleItemFromText,
  standing,
  standingLabel,
  throttleLatest,
} from './extras';

describe('verse ranges', () => {
  it('labels whole chapters and verse ranges', () => {
    expect(rangeLabel({ start: 43003001, end: 43003036 })).toBe('John 3');
    expect(rangeLabel({ start: 43003016, end: 43003018 })).toBe('John 3:16-18');
    expect(rangeLabel({ start: 43003016, end: 43004002 })).toBe('John 3:16-4:2');
  });
  it('overlaps and lists chapters', () => {
    expect(overlaps({ start: 1, end: 5 }, { start: 5, end: 9 })).toBe(true);
    expect(overlaps({ start: 1, end: 4 }, { start: 5, end: 9 })).toBe(false);
    expect(chaptersOf({ start: 19023001, end: 19025022 })).toEqual([{ book: 19, chapter: 23 }, { book: 19, chapter: 24 }, { book: 19, chapter: 25 }]);
  });
});

describe('studies', () => {
  it('parses a typed passage into a schedule item', () => {
    expect(scheduleItemFromText('Romans 1', 1)).toMatchObject({ start: 45001001, label: 'Romans 1', week: 1 });
    expect(scheduleItemFromText('nonsense', 1)).toBeNull();
  });
  it('maps a study doc defensively and clamps current', () => {
    const s = readStudy('s1', { title: 'Romans', description: '', schedule: [{ start: 45001001, end: 45001032, label: 'Romans 1', week: 1 }, { start: 'x' }], current: 9, createdBy: 'u' });
    expect(s.schedule).toHaveLength(1);
    expect(s.current).toBe(0);
    expect(s.follow).toBeNull();
  });
  it('reads follow and decides where followers jump', () => {
    const s = readStudy('s1', { title: 't', schedule: [], follow: { uid: 'a', name: 'Randall', start: 43003001, end: 43003036, verse: 43003016, at: 1000 } });
    expect(followTarget(s.follow!)).toEqual({ book: 43, chapter: 3, verse: 16 });
    expect(followTarget({ ...s.follow!, verse: null })).toEqual({ book: 43, chapter: 3, verse: 1 });
    expect(followLive(s.follow, 1000 + 3600_000)).toBe(true);
    expect(followLive(s.follow, 1000 + 3 * 3600_000)).toBe(false);
    expect(followLive(null)).toBe(false);
  });
});

describe('throttleLatest', () => {
  it('runs at most once per window with the latest args', () => {
    vi.useFakeTimers();
    let t = 0;
    const fn = vi.fn();
    const th = throttleLatest(fn, 2000, () => t);
    th(1);
    expect(fn).toHaveBeenCalledTimes(1);
    t = 500;
    th(2);
    th(3);
    expect(fn).toHaveBeenCalledTimes(1);
    t = 2000;
    vi.advanceTimersByTime(1500);
    expect(fn).toHaveBeenCalledTimes(2);
    expect(fn).toHaveBeenLastCalledWith(3);
    th.cancel();
    vi.useRealTimers();
  });
});

describe('plans together', () => {
  it('round-trips a day', () => {
    const s = encodeDay([{ book: 1, chapter: 1 }, { book: 1, chapter: 2 }, { book: 40, chapter: 1 }]);
    expect(s.split(';')).toHaveLength(3);
    expect(decodeDay(s)[0]).toEqual({ start: 1001001, end: 1001031 });
    expect(dayLabel(s)).toBe('Genesis 1-2, Matthew 1');
  });
  it('computes who is caught up', () => {
    expect(standing(4, 4, 30)).toEqual({ state: 'caught-up' });
    expect(standing(2, 4, 30)).toEqual({ state: 'behind', days: 2 });
    expect(standing(0, 0, 30)).toEqual({ state: 'not-started' });
    expect(standing(30, 40, 30)).toEqual({ state: 'finished' });
    expect(standing(30, 33, 40)).toEqual({ state: 'behind', days: 3 });
    expect(standingLabel({ state: 'behind', days: 1 })).toBe('1 day behind');
  });
  it('maps a plan doc', () => {
    const p = readPlan('p', { planRef: 'gospels-30', name: 'Gospels', days: ['a', 5], startDate: '2026-12-01', progress: { u1: { day: 3 }, u2: {} } });
    expect(p.days).toEqual(['a']);
    expect(p.progress).toEqual({ u1: 3 });
  });
});

describe('highlights layer', () => {
  it('builds and parses the items map', () => {
    const items = buildLayerItems([{ verseStart: 43003016, verseEnd: 43003017, color: 'yellow' }]);
    expect(items).toEqual({ '43003016-43003017': 'yellow' });
    expect(parseLayerItems(items)).toEqual([{ start: 43003016, end: 43003017 }]);
    expect(parseLayerItems({ bad: 'x' })).toEqual([]);
  });
  it('caps the number of items', () => {
    const many = Array.from({ length: 3500 }, (_, i) => ({ verseStart: i, verseEnd: i, color: 'blue' }));
    expect(Object.keys(buildLayerItems(many))).toHaveLength(3000);
  });
  it('colours per person and finds who marked a verse', () => {
    expect(personColor('b', ['a', 'b'])).toBe('var(--hl-green)');
    const layers = [{ uid: 'a', name: 'A', ranges: [{ start: 10, end: 12 }] }, { uid: 'b', name: 'B', ranges: [{ start: 12, end: 13 }] }];
    const m = layerForChapter(layers, [10, 11, 12, 13, 14]);
    expect(m.get(12)).toEqual(['a', 'b']);
    expect(m.get(14)).toBeUndefined();
  });
});
