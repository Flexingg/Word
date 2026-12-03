/** The window of loaded chapters of the continuous reader (pure, unit tested). */
import { books } from '../bible';

export interface ChapterKey {
  book: number;
  chapter: number;
}

export const MAX_LOADED = 7;
export const KEEP = 3;

export const keyOf = (c: ChapterKey) => `${c.book}:${c.chapter}`;
export const sameChapter = (a: ChapterKey, b: ChapterKey) => a.book === b.book && a.chapter === b.chapter;

export function nextOf(c: ChapterKey): ChapterKey | undefined {
  return books.nextChapter(c.book, c.chapter) ?? undefined;
}
export function prevOf(c: ChapterKey): ChapterKey | undefined {
  return books.prevChapter(c.book, c.chapter) ?? undefined;
}

/** Appends the chapter after the last one, then trims to a window around `current`. */
export function extendForward(list: readonly ChapterKey[], current: ChapterKey): ChapterKey[] {
  const last = list[list.length - 1];
  const n = last && nextOf(last);
  return n ? trim([...list, n], current) : [...list];
}

export function extendBackward(list: readonly ChapterKey[], current: ChapterKey): ChapterKey[] {
  const first = list[0];
  const p = first && prevOf(first);
  return p ? trim([p, ...list], current) : [...list];
}

export function trim(list: ChapterKey[], current: ChapterKey): ChapterKey[] {
  if (list.length <= MAX_LOADED) return list;
  const i = list.findIndex((c) => sameChapter(c, current));
  if (i < 0) return list;
  return list.slice(Math.max(0, i - KEEP), Math.min(list.length, i + KEEP + 1));
}
