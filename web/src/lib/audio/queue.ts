/** Chapter navigation and queue advance (Android `ChapterQueue`), pure. */
import type { ChapterRef, QueueItem } from '../stores/player';

export type HasAudio = (ref: ChapterRef) => boolean;

/** Chapter counts indexed by book id - 1. */
export type ChapterCounts = readonly number[];

export function nextChapter(c: ChapterRef, counts: ChapterCounts): ChapterRef | null {
  if (c.chapter < (counts[c.book - 1] ?? 0)) return { book: c.book, chapter: c.chapter + 1 };
  if (c.book < counts.length) return { book: c.book + 1, chapter: 1 };
  return null;
}

export function previousChapter(c: ChapterRef, counts: ChapterCounts): ChapterRef | null {
  if (c.chapter > 1) return { book: c.book, chapter: c.chapter - 1 };
  if (c.book > 1) return { book: c.book - 1, chapter: counts[c.book - 2] ?? 1 };
  return null;
}

export interface Step {
  /** The playable chapter, or null at the end/start of the Bible. */
  ref: ChapterRef | null;
  /** Chapters without audio that were passed over on the way. */
  skipped: ChapterRef[];
}

/** The next chapter that has audio after `from`, with the silent ones skipped over. */
export function followingPlayable(from: ChapterRef, counts: ChapterCounts, hasAudio: HasAudio): Step {
  const skipped: ChapterRef[] = [];
  let cur: ChapterRef | null = from;
  while ((cur = nextChapter(cur, counts))) {
    if (hasAudio(cur)) return { ref: cur, skipped };
    skipped.push(cur);
  }
  return { ref: null, skipped };
}

export function precedingPlayable(from: ChapterRef, counts: ChapterCounts, hasAudio: HasAudio): Step {
  const skipped: ChapterRef[] = [];
  let cur: ChapterRef | null = from;
  while ((cur = previousChapter(cur, counts))) {
    if (hasAudio(cur)) return { ref: cur, skipped };
    skipped.push(cur);
  }
  return { ref: null, skipped };
}

/** Chapters from `from` (exclusive) to the end of its book that have audio: "play through the book". */
export function restOfBook(from: ChapterRef, counts: ChapterCounts, hasAudio: HasAudio): QueueItem[] {
  const out: QueueItem[] = [];
  const total = counts[from.book - 1] ?? 0;
  for (let c = from.chapter + 1; c <= total; c++) if (hasAudio({ book: from.book, chapter: c })) out.push({ book: from.book, chapter: c });
  return out;
}

export interface Advance {
  item: QueueItem | null;
  /** The queue after consuming the item. */
  queue: QueueItem[];
  skipped: ChapterRef[];
}

/**
 * What plays when the current chapter ends (or the user taps next): the head of the queue, otherwise (when
 * `continuous`) the next playable chapter in the Bible. Queue items without audio are skipped.
 */
export function advance(
  current: ChapterRef | null,
  queue: readonly QueueItem[],
  continuous: boolean,
  counts: ChapterCounts,
  hasAudio: HasAudio,
): Advance {
  const skipped: ChapterRef[] = [];
  const rest = [...queue];
  while (rest.length > 0) {
    const head = rest.shift() as QueueItem;
    if (hasAudio(head)) return { item: head, queue: rest, skipped };
    skipped.push({ book: head.book, chapter: head.chapter });
  }
  if (continuous && current) {
    const step = followingPlayable(current, counts, hasAudio);
    skipped.push(...step.skipped);
    if (step.ref) return { item: step.ref, queue: [], skipped };
  }
  return { item: null, queue: [], skipped };
}

/** `[Gal 1, Gal 2, Gal 3]` -> "Galatians 1–3"; groups consecutive chapters per book. */
export function describeChapters(chapters: readonly ChapterRef[], bookName: (book: number) => string): string {
  const parts: string[] = [];
  let i = 0;
  while (i < chapters.length) {
    let j = i;
    const a = chapters[i] as ChapterRef;
    while (j + 1 < chapters.length) {
      const nx = chapters[j + 1] as ChapterRef;
      const cu = chapters[j] as ChapterRef;
      if (nx.book === a.book && nx.chapter === cu.chapter + 1) j++;
      else break;
    }
    const name = bookName(a.book);
    parts.push(j === i ? `${name} ${a.chapter}` : `${name} ${a.chapter}–${(chapters[j] as ChapterRef).chapter}`);
    i = j + 1;
  }
  return parts.join(', ');
}
