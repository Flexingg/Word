/** Pure text builders: week comparison copy and the Year in Review share text. */
import { yearTotalMinutes, type YearSummary } from '../habit/yearInReview';
import { formatDuration } from './heatmap';

/** Gentle "this week vs last" sentence. Never negative in tone. */
export function weekComparison(thisMinutes: number, lastMinutes: number): string {
  const diff = thisMinutes - lastMinutes;
  if (thisMinutes === 0 && lastMinutes === 0) return 'A fresh week. Whenever you are ready, the Word is here.';
  if (lastMinutes === 0) return 'A lovely start to the week.';
  if (diff > 0) return `${formatDuration(diff)} more than last week. Wonderful.`;
  if (diff === 0) return 'The same as last week. Steady and faithful.';
  return `Last week was ${formatDuration(lastMinutes)}. Every minute counts, and there is time yet.`;
}

const plural = (n: number, one: string, many: string): string => `${n.toLocaleString('en-US')} ${n === 1 ? one : many}`;

export interface ShareNames {
  topBook?: string;
  busiestMonth?: string;
}

/** Plain-text summary for navigator.share / clipboard. */
export function yearShareText(s: YearSummary, names: ShareNames = {}): string {
  const lines = [`My ${s.year} in the Word`];
  lines.push(`${formatDuration(yearTotalMinutes(s))} in the Word (${formatDuration(s.readMinutes)} reading, ${formatDuration(s.listenMinutes)} listening)`);
  lines.push(plural(s.activeDays, 'day', 'days') + ' in the Word');
  lines.push(`${plural(s.chaptersRead, 'chapter', 'chapters')} read, ${plural(s.chaptersListened, 'chapter', 'chapters')} listened`);
  lines.push(`${plural(s.versesRead, 'verse', 'verses')} read, ${plural(s.versesListened, 'verse', 'verses')} listened`);
  if (s.longestStreak > 0) lines.push(`Longest streak: ${plural(s.longestStreak, 'day', 'days')}`);
  if (names.topBook) lines.push(`Most-visited book: ${names.topBook} (${plural(s.topBookChapters, 'chapter', 'chapters')})`);
  if (names.busiestMonth) lines.push(`Busiest month: ${names.busiestMonth} (${formatDuration(s.busiestMonthMinutes)})`);
  return lines.join('\n');
}
