/**
 * Canonical Firestore schema for Word user data: `users/{uid}/apps/word/{collection}/{docId}`.
 *
 * Mirrors the Android Room entities in `core/database/.../user/UserEntities.kt`. Conventions:
 *  - Times inside documents (`readAt`, `start`, `completedAt`, ...) are epoch milliseconds (numbers), as on Android.
 *  - `created` / `updated` are Firestore Timestamps (the rules require `updated`; notes also require `created`).
 *    The data layer exposes them as `Date`s. `updated` is always `serverTimestamp()`: last write wins per document.
 *  - `deleted: true` is a tombstone. Documents are never hard-deleted by the app; every layer filters tombstones.
 *  - Verse numbers are VerseIds (BBCCCVVV, see `lib/bible/verseId.ts`). Verse 0 anchors a whole chapter; a run of
 *    chapters ends at verse 999 of the last (`END_OF_CHAPTER`).
 *  - `kind` of a day note is `'day'`, the same id Android uses (NoteKind.DAY).
 *
 * The firestore.rules (platform repo, do not edit) accept only the collections listed in `COLLECTION_NAMES`.
 */

/** Fields every synced document has, added by the data layer (never part of a `put` payload). */
export interface SyncMeta {
  /** Firestore document id. */
  id: string;
  created: Date;
  updated: Date;
  deleted: boolean;
  /** True while the latest write on this doc has not been acknowledged by the server. */
  pending: boolean;
}

// ---- notes ------------------------------------------------------------------------------------------------------------

export type NoteKind = 'free' | 'verse' | 'chapter' | 'plan' | 'day' | 'book';
export const NOTE_KINDS: readonly NoteKind[] = ['free', 'verse', 'chapter', 'plan', 'day', 'book'];

/** doc id: uuid. Rules validate this collection strictly (title <= 500, bodyMd <= 200000, tags <= 50). */
export interface NoteData {
  kind: NoteKind;
  title: string;
  /** Markdown. */
  bodyMd: string;
  tags: string[];
  /** Verse notes: first verse id. Chapter notes: verse 0 of the chapter. */
  anchorStart?: number;
  anchorEnd?: number;
  /** ISO date yyyy-MM-dd of a `day` or `plan` note. */
  day?: string;
  /** Plan id and 1-based day of a `plan` note. */
  planId?: string;
  planDay?: number;
  /** Book note anchor fields (`kind === 'book'`). */
  bookId?: string;
  bookTitle?: string;
  bookSection?: number;
  bookStart?: number;
  bookEnd?: number;
  bookQuote?: string;
}

// ---- highlights / bookmarks / flags -------------------------------------------------------------------------------------

export type HighlightColorId = 'yellow' | 'green' | 'blue' | 'red' | 'purple' | 'orange';
export const HIGHLIGHT_COLORS: readonly HighlightColorId[] = ['yellow', 'green', 'blue', 'red', 'purple', 'orange'];

/** doc id: uuid. Whole-verse highlight over verseStart..verseEnd. */
export interface HighlightData {
  verseStart: number;
  verseEnd: number;
  color: HighlightColorId;
}

/** doc id: the verse id as a string (`"43003016"`), so there is one bookmark per verse. */
export interface BookmarkData {
  label: string;
}

/** doc id: the verse id as a string. A verse flagged while listening. verse 0 = chapter without timings: see positionMs. */
export interface VerseFlagData {
  positionMs?: number;
}

// ---- reading / listening activity ---------------------------------------------------------------------------------------

export type SessionKind = 'read' | 'listen';

/** doc id: uuid. Source of truth for stats, streaks and the daily goal. */
export interface SessionData {
  start: number;
  end: number;
  kind: SessionKind;
  verseStart: number;
  verseEnd: number;
  seconds: number;
}

/** doc id: chapter id BBCCC as a string (`"43003"` = John 3). */
export interface ChapterProgressData {
  readAt?: number;
  listenedAt?: number;
  readCount: number;
  listenCount: number;
}

// ---- plans ------------------------------------------------------------------------------------------------------------

export type PlanVia = 'read' | 'listen' | 'manual';
export interface PlanProgressEntry {
  completedAt: number;
  via: PlanVia;
}

/** doc id: the plan id (bundled plan id or a custom plan id). A subscription plus its progress. */
export interface PlanSubscriptionData {
  /** ISO date yyyy-MM-dd that day 1 falls on. */
  startDate: string;
  /** Android writes "subscription". */
  mode: string;
  /** Keyed by 1-based day number as a string. */
  progress: Record<string, PlanProgressEntry>;
  /** Rebalanced schedule (catch-up) as WordWideWeb plan JSON text, replacing the plan's readings for this user. */
  override?: string;
}

/** doc id: uuid. A plan the user built; `json` is the WordWideWeb plan format text (content `PlanContent`). */
export interface CustomPlanData {
  name: string;
  description: string;
  icon: string;
  json: string;
}

/** doc id: the milestone id (e.g. `first_chapter`, `streak_7`). */
export interface MilestoneData {
  achievedAt: number;
  /** The user dismissed its banner. */
  seen: boolean;
}

// ---- prayer -------------------------------------------------------------------------------------------------------------

export type PrayerStatus = 'active' | 'answered';

export interface PrayerVerseRange {
  start: number;
  end: number;
}

/** A reminder to pray: at `minuteOfDay` on weekdays in `days` (bit 0 Monday .. bit 6 Sunday), or once on `date` when days is 0. */
export interface PrayerReminder {
  minuteOfDay: number;
  days: number;
  date?: string;
  enabled: boolean;
}

/** doc id: uuid. For a person when personId is set, for a group when only groupId is, else the user's own prayer life. */
export interface PrayerData {
  title: string;
  details: string;
  personId?: string;
  groupId?: string;
  status: PrayerStatus;
  answeredAt?: number;
  answerNote: string;
  prayedCount: number;
  lastPrayed?: number;
  verses: PrayerVerseRange[];
  reminders: PrayerReminder[];
}

/** doc id: uuid. Someone the user prays for. */
export interface PrayerPersonData {
  name: string;
  note: string;
  groupIds: string[];
}

/** doc id: uuid. */
export interface PrayerGroupData {
  name: string;
  sort: number;
}

// ---- imported books study & cross-links ---------------------------------------------------------------------------------

/** doc id: uuid. Paragraph-range highlight inside an imported book section. */
export interface BookHighlightData {
  bookId: string;
  section: number;
  blockStart: number;
  blockEnd: number;
  color: HighlightColorId;
}

/** doc id: `<bookId>:<section>:<block>`. */
export interface BookBookmarkData {
  bookId: string;
  section: number;
  block: number;
  label: string;
}

/** doc id: `bookId`. */
export interface BookProgressData {
  section: number;
  block: number;
  scrollOffset: number;
  readSections: number[];
}

export type LinkEndpointKind = 'bible' | 'book';

/** doc id: uuid. Bidirectional manual cross-link between Bible and Book or Book and Book. */
export interface CrossLinkData {
  sourceKind: LinkEndpointKind;
  sourceBookId?: string;
  sourceSection?: number;
  sourceStart: number;
  sourceEnd: number;
  targetKind: LinkEndpointKind;
  targetBookId?: string;
  targetSection?: number;
  targetStart: number;
  targetEnd: number;
  sourceLabel: string;
  targetLabel: string;
  note: string;
}

// ---- catechisms and memory cards ----------------------------------------------------------------------------------------
// Contract: docs/catechism.md (data) and Android `memory_cards` / `catechisms` (Room). Memory cards are scheduled by FSRS-6
// (lib/catechism/fsrs.ts); times are epoch ms; `state` is 0 new, 1 learning, 2 review, 3 relearning.

/** One numbered question/answer of a catechism. `id` is stable across edits (it ties memory cards to the item). */
export interface CatechismItem {
  id: string;
  n: number;
  /** <= 1000 characters. */
  q: string;
  /** Markdown (the notes dialect), <= 8000 characters. */
  a: string;
}

/** Where a learned catechism came from: the circle, its circle catechism id and the `rev` that was applied. */
export interface CatechismSource {
  circle: string;
  id: string;
  rev: number;
}

/** doc id: uuid. Rules: title <= 200, description <= 4000, items <= 500. */
export interface CatechismData {
  title: string;
  description: string;
  items: CatechismItem[];
  source?: CatechismSource;
}

export type MemoryCardKind = 'verse' | 'catechism';
export const MEMORY_CARD_KINDS: readonly MemoryCardKind[] = ['verse', 'catechism'];

/** doc id: uuid. A doc without `kind` is a verse card; catechism cards have verseStart = verseEnd = 0. */
export interface MemoryCardData {
  kind?: MemoryCardKind;
  catechismId?: string;
  itemId?: string;
  verseStart: number;
  verseEnd: number;
  due: number;
  stability: number;
  difficulty: number;
  reps: number;
  lapses: number;
  state: number;
  step: number;
  lastReview?: number;
  /** 0 (read it) to 4 (first letters only). */
  clozeStage: number;
}

/** doc id: `<cardId>_<reviewedAt>`. The review log (one doc per graded review). */
export interface MemoryReviewData {
  cardId: string;
  reviewedAt: number;
  rating: number;
  state: number;
  elapsedDays: number;
  scheduledDays: number;
}

// ---- registry ---------------------------------------------------------------------------------------------------------

export interface CollectionMap {
  notes: NoteData;
  highlights: HighlightData;
  bookmarks: BookmarkData;
  sessions: SessionData;
  chapterProgress: ChapterProgressData;
  plans: PlanSubscriptionData;
  customPlans: CustomPlanData;
  milestones: MilestoneData;
  verseFlags: VerseFlagData;
  prayers: PrayerData;
  prayerPeople: PrayerPersonData;
  prayerGroups: PrayerGroupData;
  bookHighlights: BookHighlightData;
  bookBookmarks: BookBookmarkData;
  bookProgress: BookProgressData;
  crossLinks: CrossLinkData;
  catechisms: CatechismData;
  memoryCards: MemoryCardData;
  memoryReviews: MemoryReviewData;
}

export type CollectionName = keyof CollectionMap;

export const COLLECTION_NAMES = [
  'notes',
  'highlights',
  'bookmarks',
  'sessions',
  'chapterProgress',
  'plans',
  'customPlans',
  'milestones',
  'verseFlags',
  'prayers',
  'prayerPeople',
  'prayerGroups',
  'bookHighlights',
  'bookBookmarks',
  'bookProgress',
  'crossLinks',
  'catechisms',
  'memoryCards',
  'memoryReviews',
] as const satisfies readonly CollectionName[];

/** A document as the app sees it: the data fields plus sync metadata. */
export type Doc<N extends CollectionName> = CollectionMap[N] & SyncMeta;

// ---- settings (the `users/{uid}/apps/word` document itself) ---------------------------------------------------------

export type ThemeMode = 'system' | 'light' | 'dark' | 'amoled';
export type GoalType = 'minutes' | 'chapters' | 'plan';
export type StreakRule = 'any_activity' | 'goal_met';
export type ReminderTimeMode = 'auto' | 'fixed';
export type LastMode = 'read' | 'listen';

/** Where the user left off reading (also the `/read` redirect target). */
export interface ReadingPosition {
  book: number;
  chapter: number;
  verse: number;
  /** Pixels from the top of the verse block, best effort. */
  scrollOffset: number;
  /** epoch ms of the last change; the newest position wins across devices. */
  updatedAt: number;
}

export interface WordSettings {
  appearance: {
    theme: ThemeMode;
    /** Opaque instead of frosted glass chrome. */
    reduceTransparency: boolean;
    /** Force reduced motion even when the OS does not ask for it. */
    reduceMotion: boolean;
  };
  reader: {
    fontSize: number; // px, 14..34
    lineHeight: number; // multiplier, 1.2..2.2
    fontFamily: 'serif' | 'sans';
    showVerseNumbers: boolean;
    showHeadings: boolean;
    /** Tap a word to open the lexicon. */
    strongsTap: boolean;
    /** Highlight and scroll to the verse being read aloud. */
    followAlong: boolean;
    /** Paragraph mode (false = one verse per line). */
    paragraphs: boolean;
  };
  audio: {
    /** Keep playing into the next chapter. */
    continuous: boolean;
    speed: number; // 0.5..2.5
  };
  habit: {
    goalType: GoalType;
    goalValue: number;
    streakRule: StreakRule;
    remindersEnabled: boolean;
    reminderMode: ReminderTimeMode;
    /** minutes after midnight for fixed reminders (default 07:30). */
    fixedReminderMinute: number;
    weeklySummary: boolean;
  };
  /** Last read location; maintained by the reading-position store. */
  readerPosition?: ReadingPosition;
  /** Last mode the user used: decides the Continue card. */
  lastMode?: LastMode;
}

export const DEFAULT_SETTINGS: WordSettings = {
  appearance: { theme: 'system', reduceTransparency: false, reduceMotion: false },
  reader: {
    fontSize: 19,
    lineHeight: 1.6,
    fontFamily: 'serif',
    showVerseNumbers: true,
    showHeadings: true,
    strongsTap: true,
    followAlong: true,
    paragraphs: true,
  },
  audio: { continuous: true, speed: 1 },
  habit: {
    goalType: 'minutes',
    goalValue: 5,
    streakRule: 'any_activity',
    remindersEnabled: true,
    reminderMode: 'auto',
    fixedReminderMinute: 7 * 60 + 30,
    weeklySummary: true,
  },
};

/** Recursive Partial for settings patches. */
export type DeepPartial<T> = { [K in keyof T]?: T[K] extends object ? DeepPartial<T[K]> : T[K] };
