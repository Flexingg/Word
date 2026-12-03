/** Port of Android `Milestones.kt`: same ids, titles and rules. */
import { totalsAny, totalsComplete, type Coverage } from './types';

export interface Milestone {
  id: string;
  title: string;
  message: string;
}

export const FIRST_CHAPTER = 'first_chapter';
export const FIRST_BOOK = 'first_book';
export const OLD_TESTAMENT = 'old_testament';
export const NEW_TESTAMENT = 'new_testament';
export const WHOLE_BIBLE = 'whole_bible';
export const streakMilestoneId = (days: number): string => `streak_${days}`;
export const STREAK_DAYS = [7, 30, 100, 365] as const;

export const ALL_MILESTONES: readonly Milestone[] = [
  { id: FIRST_CHAPTER, title: 'First chapter', message: 'You finished your first chapter. Every journey starts with one.' },
  { id: FIRST_BOOK, title: 'First book complete', message: 'A whole book of the Bible, read or heard. Well done.' },
  { id: OLD_TESTAMENT, title: 'Old Testament complete', message: 'All 929 chapters of the Old Testament. What a journey.' },
  { id: NEW_TESTAMENT, title: 'New Testament complete', message: 'All 260 chapters of the New Testament. Beautiful.' },
  { id: WHOLE_BIBLE, title: 'The whole Bible', message: 'Every chapter, cover to cover. Thanks be to God.' },
  { id: streakMilestoneId(7), title: '7 days in the Word', message: 'A full week, one day after another.' },
  { id: streakMilestoneId(30), title: '30 days in the Word', message: 'A month of showing up. That is a real rhythm.' },
  { id: streakMilestoneId(100), title: '100 days in the Word', message: 'A hundred days. The habit is yours now.' },
  { id: streakMilestoneId(365), title: 'A year in the Word', message: '365 days. Quietly, faithfully, all year.' },
];

export const milestoneById = (id: string): Milestone | undefined => ALL_MILESTONES.find((m) => m.id === id);

/**
 * Milestones reached by the current coverage and longest streak that are not in `achieved` yet.
 * "Completed" means every chapter was read or listened.
 */
export function newlyAchieved(cov: Coverage, longestStreak: number, achieved: ReadonlySet<string>): Milestone[] {
  const reached = new Set<string>();
  if (totalsAny(cov.whole) >= 1) reached.add(FIRST_CHAPTER);
  if (cov.books.some((b) => totalsComplete(b.totals))) reached.add(FIRST_BOOK);
  if (totalsComplete(cov.oldTestament)) reached.add(OLD_TESTAMENT);
  if (totalsComplete(cov.newTestament)) reached.add(NEW_TESTAMENT);
  if (totalsComplete(cov.whole)) reached.add(WHOLE_BIBLE);
  for (const d of STREAK_DAYS) if (longestStreak >= d) reached.add(streakMilestoneId(d));
  return ALL_MILESTONES.filter((m) => reached.has(m.id) && !achieved.has(m.id));
}
