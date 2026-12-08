/** Pure model of catechisms (docs/catechism.md): limits, validation, sorting and the circle <-> personal mapping. */
import type { CatechismData, CatechismItem, CatechismSource } from '../../data/schema';

export type { CatechismItem, CatechismSource, CatechismData };

export const CAT_LIMITS = { title: 200, description: 4000, items: 500, question: 1000, answer: 8000 } as const;
/** The rules cap a synced document at 256 KiB; we stay below it so a write is never rejected for size. */
export const MAX_DOC_BYTES = 250 * 1024;

const clipTo = (s: string, max: number): string => {
  if (s.length <= max) return s;
  const cut = s.slice(0, max);
  const last = cut.charCodeAt(max - 1);
  return last >= 0xd800 && last <= 0xdbff ? cut.slice(0, -1) : cut;
};

/** Trims every field to the caps of the contract (title, description, 500 items, question, answer). */
export function clipCatechism<T extends { title: string; description: string; items: CatechismItem[] }>(c: T): T {
  return {
    ...c,
    title: clipTo(c.title.trim(), CAT_LIMITS.title),
    description: clipTo(c.description.trim(), CAT_LIMITS.description),
    items: c.items.slice(0, CAT_LIMITS.items).map((i) => ({ ...i, n: Math.trunc(i.n), q: clipTo(i.q.trim(), CAT_LIMITS.question), a: clipTo(i.a.trim(), CAT_LIMITS.answer) })),
  };
}

/** Approximate size of a catechism document in UTF-8 bytes (what the 256 KiB rule counts, give or take the envelope). */
export function docBytes(c: { title: string; description: string; items: readonly CatechismItem[] }): number {
  const enc = new TextEncoder();
  let n = enc.encode(c.title).length + enc.encode(c.description).length + 200;
  for (const i of c.items) n += enc.encode(i.q).length + enc.encode(i.a).length + i.id.length + 40;
  return n;
}

/** The label of an item: "Q12". */
export const qLabel = (i: Pick<CatechismItem, 'n'>): string => `Q${i.n}`;
/** Front of a catechism card: "Q1. What is the chief end of man?" */
export const cardFront = (i: Pick<CatechismItem, 'n' | 'q'>): string => `Q${i.n}. ${i.q}`;

export const nextNumber = (items: readonly CatechismItem[]): number => items.reduce((m, i) => Math.max(m, i.n), 0) + 1;

/** Items in reading order: by number, ties by their position in the list. */
export const sortedItems = (items: readonly CatechismItem[]): CatechismItem[] =>
  items.map((it, idx) => ({ it, idx })).sort((a, b) => a.it.n - b.it.n || a.idx - b.idx).map((x) => x.it);

// ---- circles ----------------------------------------------------------------------------------------------------------

/** `circles/{cid}/catechisms/{catId}` as the app reads it. */
export interface CircleCatechism {
  id: string;
  title: string;
  description: string;
  items: CatechismItem[];
  rev: number;
  publishedBy: string;
  publishedByName: string;
  createdMs: number | null;
  updatedMs: number | null;
}

const isObj = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);

export function readItems(v: unknown): CatechismItem[] {
  if (!Array.isArray(v)) return [];
  return v.flatMap((r): CatechismItem[] =>
    isObj(r) && typeof r.id === 'string' && typeof r.q === 'string' ? [{ id: r.id, n: typeof r.n === 'number' ? Math.trunc(r.n) : 0, q: r.q, a: typeof r.a === 'string' ? r.a : '' }] : [],
  );
}

const msOf = (v: unknown): number | null =>
  v && typeof v === 'object' && 'toMillis' in v && typeof (v as { toMillis: unknown }).toMillis === 'function' ? (v as { toMillis(): number }).toMillis() : typeof v === 'number' ? v : null;

export function readCircleCatechism(id: string, d: Record<string, unknown>): CircleCatechism {
  return {
    id,
    title: typeof d.title === 'string' ? d.title : '',
    description: typeof d.description === 'string' ? d.description : '',
    items: readItems(d.items),
    rev: typeof d.rev === 'number' ? Math.trunc(d.rev) : 1,
    publishedBy: typeof d.publishedBy === 'string' ? d.publishedBy : '',
    publishedByName: typeof d.publishedByName === 'string' ? d.publishedByName : '',
    createdMs: msOf(d.created),
    updatedMs: msOf(d.updated),
  };
}

/** `catechismOfWeek` of a circle doc: a snapshot of the question. */
export interface CatechismOfWeek {
  catechismId: string;
  itemId: string;
  n: number;
  q: string;
  setBy: string;
  atMs: number | null;
}

export function readCatechismOfWeek(v: unknown): CatechismOfWeek | null {
  if (!isObj(v) || typeof v.catechismId !== 'string' || typeof v.itemId !== 'string' || typeof v.q !== 'string') return null;
  return { catechismId: v.catechismId, itemId: v.itemId, n: typeof v.n === 'number' ? Math.trunc(v.n) : 0, q: v.q, setBy: typeof v.setBy === 'string' ? v.setBy : '', atMs: msOf(v.at) };
}

/** The fields of `circles/{cid}/catechisms/{catId}` for a publish (everything except `rev`, who and the timestamps). */
export function toCircleFields(c: { title: string; description: string; items: readonly CatechismItem[] }): { title: string; description: string; items: CatechismItem[] } {
  const clipped = clipCatechism({ title: c.title, description: c.description, items: c.items.map((i) => ({ ...i })) });
  return { title: clipped.title, description: clipped.description, items: clipped.items.map((i) => ({ id: i.id, n: i.n, q: i.q, a: i.a })) };
}

/** "Learn this": the personal catechism copied from a circle one. Item ids are kept so later updates match by id. */
export function learnFromCircle(cc: CircleCatechism, circleId: string): CatechismData {
  return {
    title: cc.title,
    description: cc.description,
    items: cc.items.map((i) => ({ ...i })),
    source: { circle: circleId, id: cc.id, rev: cc.rev },
  };
}

export const hasUpdate = (mine: Pick<CatechismData, 'source'>, cc: Pick<CircleCatechism, 'rev'>): boolean => !!mine.source && cc.rev > mine.source.rev;

export interface AppliedUpdate {
  data: CatechismData;
  /** Items that did not exist before (they get new cards when the user already memorizes this catechism). */
  added: string[];
  /** Items the publisher removed (their cards go too). */
  removed: string[];
  /** Items whose question or answer changed (their cards keep the review history). */
  changed: string[];
}

/**
 * "Catechism updated, apply?": the personal catechism after taking the circle's newer version. Items are matched by item id,
 * then by number (a publisher who retyped the file got new ids); matched items keep their id, so their memory cards and
 * review history stay. New items are added and missing ones removed. `source.rev` moves to the circle's.
 */
export function applyCircleUpdate(mine: CatechismData, cc: CircleCatechism, circleId: string): AppliedUpdate {
  const byId = new Map(mine.items.map((i) => [i.id, i]));
  const byNumber = new Map(mine.items.map((i) => [i.n, i]));
  const used = new Set<string>();
  const added: string[] = [];
  const changed: string[] = [];
  const items = cc.items.map((ci): CatechismItem => {
    const old = [byId.get(ci.id), byNumber.get(ci.n)].find((o) => o && !used.has(o.id));
    if (!old) {
      added.push(ci.id);
      return { ...ci };
    }
    used.add(old.id);
    if (old.q !== ci.q || old.a !== ci.a || old.n !== ci.n) changed.push(old.id);
    return { id: old.id, n: ci.n, q: ci.q, a: ci.a };
  });
  const removed = mine.items.filter((i) => !used.has(i.id)).map((i) => i.id);
  return {
    data: { title: cc.title, description: cc.description, items, source: { circle: circleId, id: cc.id, rev: cc.rev } },
    added: added.filter((id) => items.some((i) => i.id === id)),
    removed,
    changed,
  };
}

/** A significant update worth an activity: a different title or description, items added or removed, or text changed. */
export const isSignificant = (a: AppliedUpdate | { added: unknown[]; removed: unknown[]; changed: unknown[] }): boolean => a.added.length + a.removed.length + a.changed.length > 0;

/** Which of my catechisms is the one published (by me) or learned (from) circle catechism `cc` in circle `cid`. */
export function personalFor<T extends { id: string; source?: CatechismSource }>(mine: readonly T[], cid: string, cc: Pick<CircleCatechism, 'id'>): T | undefined {
  return mine.find((m) => m.source?.circle === cid && m.source.id === cc.id) ?? mine.find((m) => m.id === cc.id);
}

// ---- progress ---------------------------------------------------------------------------------------------------------

/** Card fields the progress count needs. */
export interface CardLite {
  kind?: string;
  catechismId?: string;
  itemId?: string;
  state: number;
  stability: number;
}

/** "Memorized": a card in the review state with stability of 21 days or more, the same test as verses. */
export const isMemorized = (c: Pick<CardLite, 'state' | 'stability'>): boolean => c.state === 2 && c.stability >= 21;

/** Number of memorized cards of catechism `catechismId` (only items that still exist count). */
export function memorizedCount(cards: readonly CardLite[], catechismId: string, items: readonly Pick<CatechismItem, 'id'>[]): number {
  const ids = new Set(items.map((i) => i.id));
  return cards.filter((c) => c.kind === 'catechism' && c.catechismId === catechismId && c.itemId !== undefined && ids.has(c.itemId) && isMemorized(c)).length;
}

/**
 * The `catechisms` map of my progress doc for circle `cid`: circle catechism id -> memorized count, for each circle catechism
 * that I published or learned.
 */
export function progressMap(
  cid: string,
  circleCatechismIds: readonly string[],
  mine: readonly { id: string; items: readonly Pick<CatechismItem, 'id'>[]; source?: CatechismSource }[],
  cards: readonly CardLite[],
): Record<string, number> {
  const out: Record<string, number> = {};
  // The rules cap the map at 50 entries.
  for (const catId of circleCatechismIds.slice(0, 50)) {
    const m = personalFor(mine, cid, { id: catId });
    if (m) out[catId] = memorizedCount(cards, m.id, m.items);
  }
  return out;
}

/** "12 of 107 memorized" */
export const progressText = (count: number, total: number): string => `${count} of ${total} memorized`;

// ---- activity summaries -----------------------------------------------------------------------------------------------

export const catechismSummaries = {
  shared: (name: string, title: string) => `${name} shared the ${title}`,
  updated: (name: string, title: string) => `${name} updated the ${title}`,
  questionOfWeek: (name: string, n: number, q: string) => `${name} set the question of the week: Q${n}. ${q}`,
};

/** True when publishing `next` over `prev` changes something members would care about (title, description or any item). */
export function circleChanged(prev: Pick<CircleCatechism, 'title' | 'description' | 'items'>, next: { title: string; description: string; items: readonly CatechismItem[] }): boolean {
  if (prev.title !== next.title || prev.description !== next.description || prev.items.length !== next.items.length) return true;
  return next.items.some((n, i) => {
    const p = prev.items[i]!;
    return p.id !== n.id || p.n !== n.n || p.q !== n.q || p.a !== n.a;
  });
}
