/** Pure helpers for the Bible coverage map. */
import { totalsComplete, type BookCoverage, type CellState, type Coverage, type CoverageTotals } from '../habit/types';

export interface CoverageSection {
  id: 'OT' | 'NT';
  label: string;
  totals: CoverageTotals;
  books: BookCoverage[];
}

/** Splits the coverage into Old / New Testament sections (book order preserved). */
export function coverageSections(cov: Coverage): CoverageSection[] {
  return [
    { id: 'OT', label: 'Old Testament', totals: cov.oldTestament, books: cov.books.filter((b) => !b.book.isNewTestament) },
    { id: 'NT', label: 'New Testament', totals: cov.newTestament, books: cov.books.filter((b) => b.book.isNewTestament) },
  ];
}

/** Chapters read or listened (or both): the "n" of "n/total". */
export const coveredCount = (t: CoverageTotals): number => t.read + t.listened - t.both;

export const finishedBooks = (cov: Coverage): number => cov.books.filter((b) => totalsComplete(b.totals)).length;

const STATE_WORD: Record<CellState, string> = { none: 'not yet', read: 'read', listened: 'listened', both: 'read and listened' };
export const stateWord = (s: CellState): string => STATE_WORD[s];

/** Accessible name of one chapter cell, e.g. "John 3, read". */
export const chapterCellLabel = (bookName: string, chapter: number, state: CellState): string => `${bookName} ${chapter}, ${STATE_WORD[state]}`;

/** Whole percent 0..100 (floor, so 100 only when complete). */
export const percentOf = (t: CoverageTotals): number => (t.chapters === 0 ? 0 : Math.floor((coveredCount(t) / t.chapters) * 100));
