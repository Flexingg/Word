/**
 * Writes for catechisms and their memory cards, on top of the synced data layer. No React in this file.
 *
 * Writes go to the local Firestore cache at once and sync later (offline too), so none of these wait for the server's
 * acknowledgement: an error that the server reports afterwards (a rules rejection) is shown as a toast by `track`.
 */
import { put, remove, type Doc, type MemoryCardData, type MemoryReviewData, type WriteResult } from '../../data';
import { newCatechismCard, newVerseCard } from '../../lib/catechism/cards';
import { applyCircleUpdate, clipCatechism, learnFromCircle, type CatechismData, type CatechismItem, type CircleCatechism } from '../../lib/catechism/model';
import { toast } from '../../lib/stores';

export type CatechismDoc = Doc<'catechisms'>;
export type CardDoc = Doc<'memoryCards'>;

/** Reports a rejected background write (the app keeps working on the local copy). */
export function track<T extends WriteResult | Promise<unknown>>(w: T): T {
  const p: Promise<unknown> = w instanceof Promise ? w : w.done;
  p.catch((e: unknown) => toast(`Could not sync: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' }));
  return w;
}

/** The catechism cards of one catechism, one per item (when two devices both made a card, the more reviewed one wins). */
export function cardsByItem(cards: readonly CardDoc[], catechismId: string): Map<string, CardDoc> {
  const out = new Map<string, CardDoc>();
  for (const c of cards) {
    if (c.kind !== 'catechism' || c.catechismId !== catechismId || !c.itemId) continue;
    const prev = out.get(c.itemId);
    if (!prev || c.reps > prev.reps || (c.reps === prev.reps && c.created < prev.created)) out.set(c.itemId, c);
  }
  return out;
}

const dataOf = (c: CatechismData): CatechismData => clipCatechism({ title: c.title, description: c.description, items: c.items, ...(c.source ? { source: c.source } : {}) });

export const createCatechism = (uid: string, data: CatechismData): string => track(put(uid, 'catechisms', dataOf(data))).id;

/** Replaces the data of an existing catechism (keeps `created`). */
export function saveCatechism(uid: string, id: string, data: CatechismData): void {
  track(put(uid, 'catechisms', dataOf(data), id));
}

/** Makes cards (new, due now) for the items that have none. Returns how many were created. */
export function ensureCards(uid: string, catechismId: string, items: readonly CatechismItem[], cards: readonly CardDoc[], now = Date.now()): number {
  const have = cardsByItem(cards, catechismId);
  const missing = items.filter((i) => !have.has(i.id));
  for (const i of missing) track(put(uid, 'memoryCards', newCatechismCard(catechismId, i.id, now)));
  return missing.length;
}

export function removeCardsOf(uid: string, catechismId: string, itemIds: ReadonlySet<string> | null, cards: readonly CardDoc[]): void {
  for (const c of cards) {
    if (c.kind === 'catechism' && c.catechismId === catechismId && (!itemIds || (c.itemId !== undefined && itemIds.has(c.itemId)))) track(remove(uid, 'memoryCards', c.id));
  }
}

/** Deletes a catechism (tombstone) and its cards. */
export function deleteCatechism(uid: string, id: string, cards: readonly CardDoc[]): void {
  removeCardsOf(uid, id, null, cards);
  track(remove(uid, 'catechisms', id));
}

/** "Learn this": copies a circle catechism into my catechisms and creates a card for every item. Returns the new id. */
export function learnCatechism(uid: string, cc: CircleCatechism, circleId: string, now = Date.now()): string {
  const id = track(put(uid, 'catechisms', clipCatechism(learnFromCircle(cc, circleId)))).id;
  for (const i of cc.items) track(put(uid, 'memoryCards', newCatechismCard(id, i.id, now)));
  return id;
}

/** "Catechism updated, apply?": takes the circle's newer version; cards of matched items keep their history. */
export function applyUpdate(uid: string, mine: CatechismDoc, cc: CircleCatechism, circleId: string, cards: readonly CardDoc[], now = Date.now()): { added: number; removed: number; changed: number } {
  const r = applyCircleUpdate(mine, cc, circleId);
  track(put(uid, 'catechisms', clipCatechism(r.data), mine.id));
  removeCardsOf(uid, mine.id, new Set(r.removed), cards);
  // Someone who memorizes this catechism gets the new questions in their deck.
  if (cards.some((c) => c.kind === 'catechism' && c.catechismId === mine.id)) {
    for (const itemId of r.added) track(put(uid, 'memoryCards', newCatechismCard(mine.id, itemId, now)));
  }
  return { added: r.added.length, removed: r.removed.length, changed: r.changed.length };
}

/** A card for one verse range ("Memorize this verse"). Returns false when one already exists. */
export function memorizeVerse(uid: string, start: number, end: number, cards: readonly CardDoc[], now = Date.now()): boolean {
  const first = Math.min(start, end);
  const last = Math.max(start, end);
  if (cards.some((c) => c.kind !== 'catechism' && c.verseStart === first && c.verseEnd === last)) return false;
  track(put(uid, 'memoryCards', newVerseCard(first, last, now)));
  return true;
}

/** Saves a graded card (new schedule and cloze stage) and logs the review. */
export function saveReview(uid: string, cardId: string, graded: { data: MemoryCardData; log: MemoryReviewData; logId: string }): void {
  track(put(uid, 'memoryCards', graded.data, cardId));
  track(put(uid, 'memoryReviews', graded.log, graded.logId));
}
