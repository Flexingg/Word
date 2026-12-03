/** Pure helpers for the activity heatmap. */
import { formatDate, monthOf, type LocalDate } from '../habit/dates';
import type { Heatmap } from '../habit/types';

export interface MonthLabel {
  /** Column index of the week the label sits above. */
  week: number;
  /** 1..12 */
  month: number;
}

/**
 * Month labels above the week columns: one at the first column whose first real day starts a new month,
 * skipping a label that would sit closer than `minGap` columns to the previous one (so they never overlap).
 */
export function monthLabels(weeks: Heatmap['weeks'], minGap = 3): MonthLabel[] {
  const out: MonthLabel[] = [];
  let lastMonth = -1;
  let lastWeek = -minGap;
  weeks.forEach((col, week) => {
    const cell = col.find((c) => c !== null);
    if (!cell) return;
    const month = monthOf(cell.date);
    if (month === lastMonth) return;
    lastMonth = month;
    if (week - lastWeek < minGap) return;
    out.push({ week, month });
    lastWeek = week;
  });
  return out;
}

export function minutesWord(minutes: number): string {
  return minutes === 1 ? '1 minute' : `${minutes} minutes`;
}

/** "12 Oct 2026: 18 minutes" */
export const heatCellLabel = (date: LocalDate, minutes: number): string => `${formatDate(date)}: ${minutesWord(minutes)}`;

/** Compact duration: "45 min", "2 h 5 min", "3 h". */
export function formatDuration(minutes: number): string {
  const m = Math.max(0, Math.trunc(minutes));
  if (m < 60) return `${m} min`;
  const h = Math.trunc(m / 60);
  const r = m % 60;
  return r === 0 ? `${h} h` : `${h} h ${r} min`;
}
