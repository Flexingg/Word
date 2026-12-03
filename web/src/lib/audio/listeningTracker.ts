/**
 * Listening accounting (port of Android `ListeningTracker`, `ListeningEventSink`), pure and clock-free.
 *
 *  - Session seconds are wall-clock time during which audio was really playing; pauses do not count. A session continues
 *    across chapters and short pauses and ends after a pause of more than `sessionGapMs` (5 min).
 *  - A chapter counts as listened at 90% of its duration (`isListened`) but only if at least `minCoveredFraction` (10%)
 *    of it was played through, so seeking straight to the end does not count (`shouldMarkListened`).
 */
import type { ChapterRef } from '../stores/player';

export const LISTENED_FRACTION = 0.9;

export function isListened(positionMs: number, durationMs: number): boolean {
  return durationMs > 0 && positionMs >= durationMs * LISTENED_FRACTION;
}

const MAX_NORMAL_ADVANCE_MS = 30_000;
const MAX_ACCRUE_MS = 15_000;

export interface SessionSnapshot {
  startMs: number;
  endMs: number;
  seconds: number;
  firstChapter: ChapterRef;
  lastChapter: ChapterRef;
}

const same = (a: ChapterRef | null, b: ChapterRef) => a !== null && a.book === b.book && a.chapter === b.chapter;

export class ListeningTracker {
  private hasSession = false;
  private sessionStart = 0;
  private sessionMs = 0;
  private first: ChapterRef | null = null;
  private last: ChapterRef | null = null;
  private lastActivity = 0;

  private playing = false;
  private lastWall = 0;

  private current: ChapterRef | null = null;
  private coveredMs = 0;
  private lastPos = 0;
  private lastDur = 0;

  constructor(
    private readonly sessionGapMs = 5 * 60_000,
    private readonly minCoveredFraction = 0.1,
  ) {}

  onChapterStart(chapter: ChapterRef, positionMs: number): void {
    this.current = chapter;
    this.coveredMs = 0;
    this.lastPos = positionMs;
    this.lastDur = 0;
    if (this.hasSession) this.last = chapter;
  }

  /** Playback started or stopped. Returns true when the session changed and should be saved. */
  onPlayingChanged(nowMs: number, chapter: ChapterRef, isPlaying: boolean, positionMs: number, durationMs: number): boolean {
    this.trackPosition(chapter, positionMs, durationMs);
    if (isPlaying === this.playing) return false;
    if (this.playing) this.accrue(nowMs, chapter);
    this.playing = isPlaying;
    this.lastWall = nowMs;
    if (isPlaying) {
      if (!this.hasSession || nowMs - this.lastActivity > this.sessionGapMs) this.startSession(nowMs, chapter);
      this.lastActivity = nowMs;
    }
    return true;
  }

  /** Periodic report while playing. */
  onPosition(nowMs: number, chapter: ChapterRef, positionMs: number, durationMs: number): void {
    this.trackPosition(chapter, positionMs, durationMs);
    if (this.playing) this.accrue(nowMs, chapter);
  }

  onChapterStop(chapter: ChapterRef, positionMs: number, durationMs: number): void {
    this.trackPosition(chapter, positionMs, durationMs);
  }

  /** Whether `chapter`, reported listened by the player, was really played through. */
  shouldMarkListened(chapter: ChapterRef): boolean {
    return !same(this.current, chapter) || this.lastDur <= 0 || this.coveredMs >= this.lastDur * this.minCoveredFraction;
  }

  /** The session to persist, or null when less than a second was played. */
  snapshot(): SessionSnapshot | null {
    const f = this.first;
    if (!f || !this.hasSession || this.sessionMs < 1000) return null;
    return {
      startMs: this.sessionStart,
      endMs: Math.max(this.lastActivity, this.sessionStart),
      seconds: Math.floor(this.sessionMs / 1000),
      firstChapter: f,
      lastChapter: this.last ?? f,
    };
  }

  private trackPosition(chapter: ChapterRef, positionMs: number, durationMs: number): void {
    if (!same(this.current, chapter)) {
      this.current = chapter;
      this.coveredMs = 0;
      this.lastPos = positionMs;
    }
    if (durationMs > 0) this.lastDur = durationMs;
    const d = positionMs - this.lastPos;
    // Normal playback moves forward a few seconds between reports; seeks are larger jumps (or backwards).
    if (d >= 1 && d <= MAX_NORMAL_ADVANCE_MS) this.coveredMs += d;
    this.lastPos = positionMs;
    this.last = chapter;
  }

  private startSession(nowMs: number, chapter: ChapterRef): void {
    this.hasSession = true;
    this.sessionStart = nowMs;
    this.sessionMs = 0;
    this.first = chapter;
    this.last = chapter;
  }

  private accrue(nowMs: number, chapter: ChapterRef): void {
    const dt = nowMs - this.lastWall;
    // A huge gap means the tab was frozen or the clock jumped; do not credit it.
    if (dt >= 1 && dt <= MAX_ACCRUE_MS) this.sessionMs += dt;
    this.lastWall = nowMs;
    this.lastActivity = nowMs;
    this.last = chapter;
  }
}
