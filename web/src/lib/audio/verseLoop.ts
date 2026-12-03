/** Verse loop for memorization (Android `VerseLoopState`): repeat a verse range N times (0 = until cancelled). */
import type { ChapterRef } from '../stores/player';

export const LOOP_TO_END = -1;
export const LOOP_REPEAT_CHOICES = [0, 3, 5, 10] as const;

export interface VerseLoop {
  chapter: ChapterRef;
  firstVerse: number;
  lastVerse: number;
  startMs: number;
  /** LOOP_TO_END when the range runs to the end of the chapter audio. */
  endMs: number;
  /** Total number of passes (0 = until cancelled). */
  repeats: number;
  completed: number;
}

/**
 * Builds a loop over verses first..last from the chapter's verse start times; null when timings are missing or the range
 * is invalid. `durationMs` is only used to sanity-check the range.
 */
export function makeLoop(
  chapter: ChapterRef,
  starts: readonly number[] | null,
  firstVerse: number,
  lastVerse: number,
  repeats: number,
): VerseLoop | null {
  if (!starts || starts.length === 0) return null;
  const first = Math.max(1, Math.min(firstVerse, lastVerse));
  const last = Math.min(starts.length, Math.max(firstVerse, lastVerse));
  if (first > starts.length) return null;
  const startMs = starts[first - 1] ?? 0;
  const endMs = last >= starts.length ? LOOP_TO_END : (starts[last] ?? LOOP_TO_END);
  return { chapter, firstVerse: first, lastVerse: last, startMs, endMs, repeats: Math.max(0, repeats), completed: 0 };
}

export const isInfinite = (l: VerseLoop) => l.repeats <= 0;
export const loopPass = (l: VerseLoop) => l.completed + 1;
export const loopLabel = (l: VerseLoop) => (l.firstVerse === l.lastVerse ? `v. ${l.firstVerse}` : `vv. ${l.firstVerse}–${l.lastVerse}`);

/** The loop after one more pass finished, or null when the requested number of passes is done. */
export function afterPass(l: VerseLoop): VerseLoop | null {
  const next = { ...l, completed: l.completed + 1 };
  return !isInfinite(l) && next.completed >= l.repeats ? null : next;
}

/** True when playback at `positionMs` has reached the end of the range (`durationMs` resolves LOOP_TO_END). */
export function loopEnded(l: VerseLoop, positionMs: number, durationMs: number, endedEvent = false): boolean {
  if (endedEvent) return l.endMs === LOOP_TO_END;
  const end = l.endMs === LOOP_TO_END ? durationMs - 250 : l.endMs;
  return end > l.startMs && positionMs >= end;
}
