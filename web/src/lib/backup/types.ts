/**
 * The `word-backup` JSON format, shared with Android (`core/data/.../backup/BackupModels.kt`, `BackupFile.CURRENT_VERSION`).
 * Field names, nullability and defaults mirror the Kotlin DTOs so a file written on one platform restores on the other.
 */

export const BACKUP_FORMAT = 'word-backup';
/** The format version this build reads and writes (Android `BackupFile.CURRENT_VERSION`). */
export const BACKUP_VERSION = 7;
/** Android: first version that carries memory verses / book study data / catechisms (these gate what REPLACE clears). */
export const MEMORY_VERSION = 6;
export const BOOKS_VERSION = 7;
export const CATECHISM_VERSION = 7;
/** Files bigger than this are refused before they are read (a real backup is a few MB at most). */
export const MAX_BACKUP_BYTES = 50 * 1024 * 1024;

export interface HighlightDto { id: number; verseStart: number; verseEnd: number; color: string; created: number; updated: number }
export interface BookmarkDto { id: number; verseId: number; label: string; created: number }
export interface NoteDto {
  id: string;
  kind: string;
  title: string;
  bodyMd: string;
  anchorStart: number | null;
  anchorEnd: number | null;
  tags: string[];
  created: number;
  updated: number;
  deleted: boolean;
  day: string | null;
  planId: string | null;
  planDay: number | null;
  bookId: string | null;
  bookTitle: string | null;
  bookSection: number | null;
  bookStart: number | null;
  bookEnd: number | null;
  bookQuote: string | null;
}
export interface SessionDto { start: number; end: number; kind: string; verseStart: number; verseEnd: number; seconds: number }
export interface ChapterProgressDto { chapterId: number; readAt: number | null; listenedAt: number | null; readCount: number; listenCount: number }
export interface PlanSubscribedDto { planId: string; startDate: string; mode: string }
export interface PlanProgressDto { planId: string; day: number; completedAt: number; via: string }
export interface CustomPlanDto { id: string; name: string; description: string; icon: string; json: string; created: number }
export interface PlanOverrideDto { planId: string; json: string; updated: number }
export interface MilestoneDto { id: string; achievedAt: number; seen: boolean }
export interface VerseFlagDto { verseId: number; positionMs: number | null; created: number }
/** Reading partners' check-ins. The web app has no such collection: read, counted and ignored, never written. */
export interface PartnerDto {
  partnerId: string;
  planId: string;
  name: string;
  planName: string;
  startDate: string;
  totalDays: number;
  completed: string;
  asOf: number;
  updated: number;
}
export interface PrayerGroupDto { id: string; name: string; sort: number; created: number }
export interface PrayerPersonDto { id: string; name: string; note: string; groupIds: string[]; created: number; updated: number }
export interface PrayerPassageDto { start: number; end: number }
export interface PrayerReminderDto { minuteOfDay: number; days: number; date: string | null; enabled: boolean }
export interface PrayerDto {
  id: string;
  title: string;
  details: string;
  personId: string | null;
  groupId: string | null;
  status: string;
  created: number;
  updated: number;
  answeredAt: number | null;
  answerNote: string;
  prayedCount: number;
  lastPrayed: number | null;
  passages: PrayerPassageDto[];
  reminders: PrayerReminderDto[];
}
export interface MemoryCardDto {
  id: string;
  verseStart: number;
  verseEnd: number;
  created: number;
  updated: number;
  deleted: boolean;
  due: number;
  stability: number;
  difficulty: number;
  reps: number;
  lapses: number;
  state: number;
  step: number;
  lastReview: number | null;
  clozeStage: number;
  kind: string;
  catechismId: string | null;
  itemId: string | null;
}
export interface MemoryReviewDto { cardId: string; reviewedAt: number; rating: number; state: number; elapsedDays: number; scheduledDays: number }
export interface CatechismItemDto { id: string; number: number; question: string; answerMd: string }
export interface CatechismDto {
  id: string;
  title: string;
  description: string;
  sourceCircle: string | null;
  sourceId: string | null;
  sourceRev: number | null;
  created: number;
  updated: number;
  deleted: boolean;
  items: CatechismItemDto[];
}
export interface BookHighlightDto {
  id: number;
  bookId: string;
  section: number;
  blockStart: number;
  blockEnd: number;
  color: string;
  created: number;
  updated: number;
  uuid: string;
}
export interface BookBookmarkDto { id: number; bookId: string; section: number; block: number; label: string; created: number }
export interface BookProgressDto { bookId: string; section: number; block: number; scrollOffset: number; readSections: string; updated: number }
export interface CrossLinkDto {
  id: string;
  sourceKind: string;
  sourceBookId: string | null;
  sourceSection: number | null;
  sourceStart: number;
  sourceEnd: number;
  targetKind: string;
  targetBookId: string | null;
  targetSection: number | null;
  targetStart: number;
  targetEnd: number;
  sourceLabel: string;
  targetLabel: string;
  note: string;
  created: number;
  updated: number;
}

/** A DataStore value: `type` is boolean, int, long, float, double, string or stringSet. */
export interface PrefDto { type: string; value: string; values: string[] }

export interface BackupData {
  highlights: HighlightDto[];
  bookmarks: BookmarkDto[];
  notes: NoteDto[];
  sessions: SessionDto[];
  chapterProgress: ChapterProgressDto[];
  plansSubscribed: PlanSubscribedDto[];
  planProgress: PlanProgressDto[];
  customPlans: CustomPlanDto[];
  planOverrides: PlanOverrideDto[];
  milestones: MilestoneDto[];
  verseFlags: VerseFlagDto[];
  partners: PartnerDto[];
  prayerGroups: PrayerGroupDto[];
  prayerPeople: PrayerPersonDto[];
  prayers: PrayerDto[];
  memoryCards: MemoryCardDto[];
  memoryReviews: MemoryReviewDto[];
  bookHighlights: BookHighlightDto[];
  bookBookmarks: BookBookmarkDto[];
  bookProgress: BookProgressDto[];
  crossLinks: CrossLinkDto[];
  catechisms: CatechismDto[];
  /** DataStore name to key to value. Android reads `reader`, `audio` and `habit`; the web adds `web` (ignored by Android). */
  settings: Record<string, Record<string, PrefDto>>;
}

export interface BackupFile {
  format: string;
  version: number;
  createdAt: string;
  appVersion: string;
  data: BackupData;
}

/** The lists of [BackupData] (everything except `settings`), in file order. */
export const LIST_KEYS = [
  'highlights', 'bookmarks', 'notes', 'sessions', 'chapterProgress', 'plansSubscribed', 'planProgress', 'customPlans', 'planOverrides',
  'milestones', 'verseFlags', 'partners', 'prayerGroups', 'prayerPeople', 'prayers', 'memoryCards', 'memoryReviews', 'bookHighlights',
  'bookBookmarks', 'bookProgress', 'crossLinks', 'catechisms',
] as const satisfies readonly (keyof BackupData)[];
export type ListKey = (typeof LIST_KEYS)[number];

export function emptyData(): BackupData {
  return {
    highlights: [], bookmarks: [], notes: [], sessions: [], chapterProgress: [], plansSubscribed: [], planProgress: [], customPlans: [],
    planOverrides: [], milestones: [], verseFlags: [], partners: [], prayerGroups: [], prayerPeople: [], prayers: [], memoryCards: [],
    memoryReviews: [], bookHighlights: [], bookBookmarks: [], bookProgress: [], crossLinks: [], catechisms: [], settings: {},
  };
}

export class BackupError extends Error {
  override name = 'BackupError';
}

export type RestoreMode = 'merge' | 'replace';
