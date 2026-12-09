/** Memory cards of catechism items (and verses): creation, reviewing a card and building the review queue. Pure. */
import type { MemoryCardData, MemoryReviewData } from '../../data/schema';
import { nextStage, type Rating } from './cloze';
import { DAY_MS, Fsrs, NEW, formatInterval, newSchedule, type CardState, type FsrsCard } from './fsrs';

export const NEW_CARDS_PER_DAY = 5;
export const LEARN_AHEAD_MS = 20 * 60_000;

export interface Card extends MemoryCardData {
  id: string;
  created: Date;
}

export const fsrs = new Fsrs();

export const isCatechismCard = (c: Pick<MemoryCardData, 'kind'>): boolean => c.kind === 'catechism';

export const scheduleOf = (c: MemoryCardData): FsrsCard => ({
  due: c.due,
  state: (c.state >= 0 && c.state <= 3 ? c.state : 0) as CardState,
  step: c.step,
  stability: c.stability,
  difficulty: c.difficulty,
  lastReview: c.lastReview ?? null,
  reps: c.reps,
  lapses: c.lapses,
});

export const isNewCard = (c: MemoryCardData): boolean => c.state === NEW;

/** Fields of a fresh card for a catechism item, due now. */
export function newCatechismCard(catechismId: string, itemId: string, now: number): MemoryCardData {
  return { ...fromSchedule(newSchedule(now)), kind: 'catechism', catechismId, itemId, verseStart: 0, verseEnd: 0, clozeStage: 0 };
}

/** Fields of a fresh verse card (no `kind`, as on Android). */
export function newVerseCard(start: number, end: number, now: number): MemoryCardData {
  return { ...fromSchedule(newSchedule(now)), verseStart: Math.min(start, end), verseEnd: Math.max(start, end), clozeStage: 0 };
}

function fromSchedule(s: FsrsCard): Omit<MemoryCardData, 'verseStart' | 'verseEnd' | 'clozeStage'> {
  return {
    due: s.due,
    stability: s.stability,
    difficulty: s.difficulty,
    reps: s.reps,
    lapses: s.lapses,
    state: s.state,
    step: s.step,
    ...(s.lastReview !== null ? { lastReview: s.lastReview } : {}),
  };
}

/** The card's data after grading it, plus the review log entry (same as Android `MemoryRepository.review`). */
export function gradeCard(card: MemoryCardData & { id: string }, rating: Rating, now: number): { data: MemoryCardData; log: MemoryReviewData; logId: string } {
  const before = scheduleOf(card);
  const after = fsrs.review(before, rating, now);
  const data: MemoryCardData = {
    ...(card.kind ? { kind: card.kind } : {}),
    ...(card.catechismId !== undefined ? { catechismId: card.catechismId } : {}),
    ...(card.itemId !== undefined ? { itemId: card.itemId } : {}),
    verseStart: card.verseStart,
    verseEnd: card.verseEnd,
    ...fromSchedule(after),
    clozeStage: nextStage(card.clozeStage, rating, after.stability),
  };
  const log: MemoryReviewData = {
    cardId: card.id,
    reviewedAt: now,
    rating,
    state: before.state,
    elapsedDays: before.lastReview === null ? 0 : (now - before.lastReview) / DAY_MS,
    scheduledDays: (after.due - now) / DAY_MS,
  };
  return { data, log, logId: `${card.id}_${now}` };
}

/** Cards due at `now`, most overdue first, then up to `newAllowance` new cards in the order they were added. */
export function buildQueue<T extends MemoryCardData & { created: Date }>(cards: readonly T[], now: number, newAllowance: number): T[] {
  const due = cards.filter((c) => !isNewCard(c) && c.due <= now).sort((a, b) => a.due - b.due);
  const fresh = cards.filter(isNewCard).sort((a, b) => a.created.getTime() - b.created.getTime()).slice(0, Math.max(0, newAllowance));
  return [...due, ...fresh];
}

/** How many new cards were started (first reviewed) since `startOfDay`, from the review log. */
export const newCardsStartedSince = (reviews: readonly Pick<MemoryReviewData, 'reviewedAt' | 'state'>[], startOfDay: number): number =>
  reviews.filter((r) => r.state === NEW && r.reviewedAt >= startOfDay).length;

/** The cards still to show in one sitting; a graded card that falls due again within the learn-ahead window re-enters it. */
export class ReviewQueue<T extends { due: number; isNew: boolean }> {
  private queue: T[];
  constructor(cards: readonly T[]) {
    this.queue = [...cards];
  }
  get current(): T | undefined {
    return this.queue[0];
  }
  get remaining(): number {
    return this.queue.length;
  }
  answered(updated: T, now: number): void {
    this.queue.shift();
    if (updated.due <= now + LEARN_AHEAD_MS) {
      const at = this.queue.findIndex((c) => c.isNew || c.due > updated.due);
      this.queue.splice(at < 0 ? this.queue.length : at, 0, updated);
    }
  }
}

export interface SessionSummary {
  reviewed: number;
  byRating: Record<Rating, number>;
  newCards: number;
}
export const emptySummary = (): SessionSummary => ({ reviewed: 0, byRating: { 1: 0, 2: 0, 3: 0, 4: 0 }, newCards: 0 });
export const addToSummary = (s: SessionSummary, rating: Rating, wasNew: boolean): SessionSummary => ({
  reviewed: s.reviewed + 1,
  byRating: { ...s.byRating, [rating]: s.byRating[rating] + 1 },
  newCards: s.newCards + (wasNew ? 1 : 0),
});

/** "New", "Due now", "Due in 3d", with "Memorized" for mature cards (Android `Deck.status`, plus the memorized mark). */
export function statusLabel(c: MemoryCardData, now: number): string {
  if (isNewCard(c)) return 'New';
  if (c.due <= now) return 'Due now';
  return `Due in ${formatInterval(c.due - now)}`;
}

/** Cards of one catechism (or all catechisms when `catechismId` is undefined) that are due now (never counts new cards). */
export const dueCount = (cards: readonly MemoryCardData[], now: number, catechismId?: string): number =>
  cards.filter((c) => c.kind === 'catechism' && (!catechismId || c.catechismId === catechismId) && !isNewCard(c) && c.due <= now).length;
