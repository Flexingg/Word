/** Per-device "continue listening" memory (localStorage). Pure parse/serialize helpers plus thin storage wrappers. */
import type { ChapterRef } from '../stores/player';

export interface ResumePoint extends ChapterRef {
  positionMs: number;
  updatedAt: number;
}

export const RESUME_KEY = 'word.audio.last';

export function parseResume(raw: string | null): ResumePoint | null {
  if (!raw) return null;
  try {
    const v = JSON.parse(raw) as Partial<ResumePoint> | null;
    if (!v || typeof v.book !== 'number' || typeof v.chapter !== 'number') return null;
    if (v.book < 1 || v.book > 66 || v.chapter < 1) return null;
    return {
      book: Math.trunc(v.book),
      chapter: Math.trunc(v.chapter),
      positionMs: typeof v.positionMs === 'number' && v.positionMs > 0 ? Math.trunc(v.positionMs) : 0,
      updatedAt: typeof v.updatedAt === 'number' ? v.updatedAt : 0,
    };
  } catch {
    return null;
  }
}

/** Finished chapters resume from the start next time (Android `ProgressListeningEventSink.onChapterStop`). */
export function resumePosition(positionMs: number, durationMs: number): number {
  const done = durationMs > 0 && positionMs >= durationMs - 1000;
  return done ? 0 : Math.max(0, Math.trunc(positionMs));
}

export function loadResume(): ResumePoint | null {
  try {
    return parseResume(localStorage.getItem(RESUME_KEY));
  } catch {
    return null;
  }
}

export function saveResume(ref: ChapterRef, positionMs: number, durationMs: number): void {
  try {
    const point: ResumePoint = { book: ref.book, chapter: ref.chapter, positionMs: resumePosition(positionMs, durationMs), updatedAt: Date.now() };
    localStorage.setItem(RESUME_KEY, JSON.stringify(point));
  } catch {
    /* private mode / quota */
  }
}
