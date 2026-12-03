import { describe, expect, it } from 'vitest';
import type { Coverage, CoverageTotals, Heatmap } from '../habit/types';
import { chapterCellLabel, coverageSections, finishedBooks, percentOf } from './coverage';
import { formatDuration, heatCellLabel, monthLabels } from './heatmap';
import { weekComparison, yearShareText } from './share';
import type { YearSummary } from '../habit/yearInReview';

const t = (chapters: number, read: number, listened: number, both: number): CoverageTotals => ({ chapters, read, listened, both });

describe('coverage', () => {
  const book = (id: number, nt: boolean, totals: CoverageTotals) => ({
    book: { id, name: `B${id}`, chapterCount: totals.chapters, isNewTestament: nt },
    totals,
    cells: [],
  });
  const cov: Coverage = {
    books: [book(1, false, t(2, 2, 0, 0)), book(2, false, t(3, 1, 0, 0)), book(43, true, t(1, 1, 1, 1))],
    oldTestament: t(5, 3, 0, 0),
    newTestament: t(1, 1, 1, 1),
    whole: t(6, 4, 1, 1),
  };
  it('splits books into testaments', () => {
    const [ot, nt] = coverageSections(cov);
    expect(ot!.books.map((b) => b.book.id)).toEqual([1, 2]);
    expect(nt!.books.map((b) => b.book.id)).toEqual([43]);
  });
  it('counts finished books and percentages', () => {
    expect(finishedBooks(cov)).toBe(2);
    expect(percentOf(t(3, 2, 0, 0))).toBe(66);
    expect(percentOf(t(0, 0, 0, 0))).toBe(0);
  });
  it('labels cells', () => {
    expect(chapterCellLabel('John', 3, 'read')).toBe('John 3, read');
    expect(chapterCellLabel('John', 3, 'both')).toBe('John 3, read and listened');
  });
});

describe('heatmap', () => {
  const cell = (date: string) => ({ date, minutes: 0, level: 0 });
  it('places month labels without crowding', () => {
    const weeks: Heatmap['weeks'] = [
      [cell('2026-01-26'), null],
      [cell('2026-02-02')],
      [cell('2026-02-09')],
      [cell('2026-02-16')],
      [cell('2026-02-23')],
      [cell('2026-03-02')],
    ];
    expect(monthLabels(weeks)).toEqual([
      { week: 0, month: 1 },
      { week: 5, month: 3 },
    ]);
  });
  it('skips empty columns', () => {
    expect(monthLabels([[null], [cell('2026-05-04')]])).toEqual([{ week: 1, month: 5 }]);
  });
  it('formats labels and durations', () => {
    expect(heatCellLabel('2026-10-12', 1)).toContain('1 minute');
    expect(heatCellLabel('2026-10-12', 18)).toContain('18 minutes');
    expect(formatDuration(0)).toBe('0 min');
    expect(formatDuration(60)).toBe('1 h');
    expect(formatDuration(125)).toBe('2 h 5 min');
  });
});

describe('share', () => {
  const s: YearSummary = {
    year: 2026,
    readMinutes: 90,
    listenMinutes: 30,
    activeDays: 12,
    chaptersRead: 5,
    chaptersListened: 1,
    versesRead: 120,
    versesListened: 20,
    longestStreak: 7,
    topBook: 43,
    topBookChapters: 4,
    busiestMonth: 10,
    busiestMonthMinutes: 80,
  };
  it('builds the year text', () => {
    const text = yearShareText(s, { topBook: 'John', busiestMonth: 'October' });
    expect(text).toContain('My 2026 in the Word');
    expect(text).toContain('2 h in the Word');
    expect(text).toContain('Most-visited book: John (4 chapters)');
    expect(text).toContain('Busiest month: October');
    expect(yearShareText({ ...s, longestStreak: 0 })).not.toContain('Longest streak');
  });
  it('compares weeks kindly', () => {
    expect(weekComparison(30, 10)).toContain('20 min more');
    expect(weekComparison(5, 10)).not.toMatch(/less|behind|miss/i);
    expect(weekComparison(0, 0)).toMatch(/fresh week/);
    expect(weekComparison(10, 10)).toMatch(/same/);
  });
});
