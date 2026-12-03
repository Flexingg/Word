/**
 * Turns playback events into the `sessions` / `chapterProgress` documents Android writes (HabitListeningEventSink):
 * a LISTEN session of the time audio really played (saved every few seconds and on pause/stop), and `chapterProgress`
 * (listenedAt, listenCount + 1) once a chapter is listened to (90% and really played through).
 * The side effects go through `RecorderIO` so the logic is unit tested without Firebase.
 */
import { ListeningTracker, isListened } from './listeningTracker';
import { chapterListenedData, sessionDataFrom } from './sessions';
import type { ChapterRef } from '../stores/player';
import type { ChapterProgressData, SessionData } from '../../data/schema';

export interface RecorderIO {
  now(): number;
  /** Create or replace a session doc. */
  putSession(id: string, data: SessionData): void;
  /** The current chapterProgress doc (undefined when there is none or it is unknown). */
  progressOf(chapterId: string): ChapterProgressData | undefined;
  putProgress(chapterId: string, data: ChapterProgressData): void;
  verseCount(book: number, chapter: number): number;
  newId(): string;
  /** Called once when listening starts (Android keeps "last mode" = listen). */
  markListenMode(): void;
}

export const SESSION_SAVE_EVERY_MS = 10_000;

export class ListeningRecorder {
  private tracker = new ListeningTracker();
  private sessionId: string | null = null;
  private sessionStart = -1;
  private lastSave = 0;
  private listenedFired = false;
  private modeMarked = false;

  constructor(private readonly io: RecorderIO) {}

  start(chapter: ChapterRef, positionMs: number): void {
    this.listenedFired = false;
    this.tracker.onChapterStart(chapter, positionMs);
  }

  playingChanged(chapter: ChapterRef, isPlaying: boolean, positionMs: number, durationMs: number): void {
    if (isPlaying && !this.modeMarked) {
      this.modeMarked = true;
      this.io.markListenMode();
    }
    if (this.tracker.onPlayingChanged(this.io.now(), chapter, isPlaying, positionMs, durationMs)) this.save();
  }

  /** About once a second while playing. */
  tick(chapter: ChapterRef, positionMs: number, durationMs: number): void {
    const now = this.io.now();
    this.tracker.onPosition(now, chapter, positionMs, durationMs);
    if (!this.listenedFired && isListened(positionMs, durationMs)) this.markListened(chapter);
    if (now - this.lastSave >= SESSION_SAVE_EVERY_MS) this.save();
  }

  /** The chapter was left (skipped, replaced, stopped). */
  stop(chapter: ChapterRef, positionMs: number, durationMs: number): void {
    this.tracker.onChapterStop(chapter, positionMs, durationMs);
    this.save();
  }

  /** The chapter played to its end: counts as listened if it was really played. */
  ended(chapter: ChapterRef, durationMs: number): void {
    this.tracker.onChapterStop(chapter, durationMs, durationMs);
    if (!this.listenedFired) this.markListened(chapter);
    this.save();
  }

  private markListened(chapter: ChapterRef): void {
    this.listenedFired = true;
    if (!this.tracker.shouldMarkListened(chapter)) return;
    const id = String(chapter.book * 1000 + chapter.chapter);
    this.io.putProgress(id, chapterListenedData(this.io.progressOf(id), this.io.now()));
  }

  /** Persist the session if anything was played. */
  save(): void {
    this.lastSave = this.io.now();
    const snap = this.tracker.snapshot();
    if (!snap) return;
    if (this.sessionId === null || snap.startMs !== this.sessionStart) {
      this.sessionId = this.io.newId();
      this.sessionStart = snap.startMs;
    }
    this.io.putSession(this.sessionId, sessionDataFrom(snap, this.io.verseCount));
  }
}
