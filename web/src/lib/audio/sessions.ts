import { verseId } from '../bible';
import type { SessionData } from '../../data/schema';
import type { SessionSnapshot } from './listeningTracker';

/**
 * A tracker snapshot as a `sessions` document (Android `HabitListeningEventSink.flush`): kind 'listen', verse range from
 * verse 1 of the first chapter to the last verse of the last chapter.
 */
export function sessionDataFrom(s: SessionSnapshot, verseCount: (book: number, chapter: number) => number): SessionData {
  return {
    start: s.startMs,
    end: s.endMs,
    kind: 'listen',
    verseStart: verseId(s.firstChapter.book, s.firstChapter.chapter, 1),
    verseEnd: verseId(s.lastChapter.book, s.lastChapter.chapter, Math.max(1, verseCount(s.lastChapter.book, s.lastChapter.chapter))),
    seconds: s.seconds,
  };
}

/** `chapterProgress` after a chapter was listened: keeps the read fields, sets listenedAt and bumps listenCount. */
export function chapterListenedData(
  prev: { readAt?: number; listenedAt?: number; readCount: number; listenCount: number } | undefined,
  nowMs: number,
): { readAt?: number; listenedAt: number; readCount: number; listenCount: number } {
  return {
    ...(prev?.readAt !== undefined ? { readAt: prev.readAt } : {}),
    listenedAt: nowMs,
    readCount: prev?.readCount ?? 0,
    listenCount: (prev?.listenCount ?? 0) + 1,
  };
}
