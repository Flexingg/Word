/**
 * Reading tracker (port of Android `ReadingTracker` + `HabitDao.markRead`): turns "which verses are on screen, once a
 * second while the reader is active" into reading sessions and "chapter read" decisions. Pure; the caller decides when
 * the user is active (visible tab, interacted within IDLE_MS) and only ticks then.
 */
export interface TrackerConfig {
  wordsPerMinute: number;
  /** A gap longer than this between ticks ends the session. */
  sessionGapMs: number;
  dwellFraction: number;
  minDwellSeconds: number;
  endDwellSeconds: number;
  endDwellFraction: number;
  minVersesSeenFraction: number;
}

export const DEFAULT_TRACKER_CONFIG: TrackerConfig = {
  wordsPerMinute: 230,
  sessionGapMs: 5 * 60_000,
  dwellFraction: 0.5,
  minDwellSeconds: 10,
  endDwellSeconds: 20,
  endDwellFraction: 0.25,
  minVersesSeenFraction: 0.8,
};

/** No interaction for this long pauses reading time. */
export const IDLE_MS = 90_000;
/** Sessions shorter than this are not saved. */
export const MIN_SESSION_SECONDS = 5;
/** Reading a chapter again within this window does not bump `readCount`. */
export const COUNT_GAP_MS = 60 * 60 * 1000;
const MAX_TICK_MS = 2500;
const NOMINAL_TICK_MS = 1000;

export interface ChapterMeta {
  verseCount: number;
  wordCount: number;
}

/** Verses firstVerse..lastVerse of a chapter that are on screen (1-based verse numbers). */
export interface Visible {
  book: number;
  chapter: number;
  firstVerse: number;
  lastVerse: number;
}

export interface Snapshot {
  startMs: number;
  endMs: number;
  seconds: number;
  /** Verse ids (BBCCCVVV). */
  verseStart: number;
  verseEnd: number;
}

export interface TickUpdate {
  session: Snapshot | null;
  newlyRead: { book: number; chapter: number }[];
  /** A session that just ended because of a long gap. */
  closed: Snapshot | null;
}

interface ChapterState {
  dwellMs: number;
  seen: Set<number>;
  sawLast: boolean;
  read: boolean;
}

const vid = (b: number, c: number, v: number) => b * 1_000_000 + c * 1000 + v;

export class ReadingTracker {
  private chapters = new Map<string, ChapterState>();
  private lastTickMs = -1;
  private startMs = 0;
  private activeMs = 0;
  private minVerse = Infinity;
  private maxVerse = -Infinity;
  private open = false;

  constructor(private readonly config: TrackerConfig = DEFAULT_TRACKER_CONFIG) {}

  private snapshot(endMs: number): Snapshot {
    return {
      startMs: this.startMs,
      endMs,
      seconds: Math.floor(this.activeMs / 1000),
      verseStart: this.minVerse === Infinity ? 0 : this.minVerse,
      verseEnd: this.maxVerse === -Infinity ? 0 : this.maxVerse,
    };
  }

  /** The session in progress without ticking (for flushing on pause), or null. */
  current(): Snapshot | null {
    return this.open ? this.snapshot(this.lastTickMs) : null;
  }

  /** Forgets the open session so the next tick starts a new one. */
  endSession(): Snapshot | null {
    const s = this.current();
    this.open = false;
    return s;
  }

  tick(nowMs: number, visible: readonly Visible[], meta: (book: number, chapter: number) => ChapterMeta | undefined): TickUpdate {
    let closed: Snapshot | null = null;
    if (this.open && nowMs - this.lastTickMs > this.config.sessionGapMs) {
      closed = this.snapshot(this.lastTickMs);
      this.open = false;
    }
    if (!this.open) {
      this.open = true;
      this.startMs = nowMs;
      this.activeMs = 0;
      this.minVerse = Infinity;
      this.maxVerse = -Infinity;
    }
    const dt = this.lastTickMs < 0 || nowMs - this.lastTickMs > MAX_TICK_MS ? NOMINAL_TICK_MS : nowMs - this.lastTickMs;
    this.lastTickMs = nowMs;
    this.activeMs += dt;

    const newlyRead: { book: number; chapter: number }[] = [];
    for (const v of visible) {
      if (v.lastVerse < v.firstVerse) continue;
      this.minVerse = Math.min(this.minVerse, vid(v.book, v.chapter, v.firstVerse));
      this.maxVerse = Math.max(this.maxVerse, vid(v.book, v.chapter, v.lastVerse));
      const m = meta(v.book, v.chapter);
      if (!m) continue;
      const key = `${v.book}:${v.chapter}`;
      let st = this.chapters.get(key);
      if (!st) this.chapters.set(key, (st = { dwellMs: 0, seen: new Set(), sawLast: false, read: false }));
      if (st.read) continue;
      st.dwellMs += dt;
      for (let n = v.firstVerse; n <= v.lastVerse; n++) st.seen.add(n);
      if (v.lastVerse >= m.verseCount) st.sawLast = true;
      let seen = 0;
      for (const n of st.seen) if (n >= 1 && n <= m.verseCount) seen++;
      if (this.isRead(m, st.dwellMs / 1000, seen, st.sawLast)) {
        st.read = true;
        newlyRead.push({ book: v.book, chapter: v.chapter });
      }
    }
    return { session: this.snapshot(nowMs), newlyRead, closed };
  }

  /**
   * A chapter counts as read when 80% of its verses were on screen at some point and the reader dwelt at least half the
   * estimated reading time (min 10 s), or reached the last verse and dwelt 20 s (and 25% of the estimate).
   */
  isRead(m: ChapterMeta, dwellSeconds: number, versesSeen: number, reachedEnd: boolean): boolean {
    const c = this.config;
    if (m.verseCount <= 0) return false;
    if (versesSeen < m.verseCount * c.minVersesSeenFraction) return false;
    const est = this.estimatedSeconds(m.wordCount);
    const enough = dwellSeconds >= Math.max(c.minDwellSeconds, est * c.dwellFraction);
    const endRule = reachedEnd && dwellSeconds >= Math.max(c.endDwellSeconds, est * c.endDwellFraction);
    return enough || endRule;
  }

  estimatedSeconds(words: number): number {
    return (words * 60) / this.config.wordsPerMinute;
  }
}

/** True when a session snapshot should be persisted: at 5 s, then every 15 s (Android cadence). */
export function shouldSaveSnapshot(seconds: number): boolean {
  return seconds === MIN_SESSION_SECONDS || (seconds > 0 && seconds % 15 === 0);
}

/** Next `chapterProgress` data after a chapter was read at `at` (Android `markRead`): count bumps once per hour. */
export function markRead(
  old: { readAt?: number; readCount: number; listenedAt?: number; listenCount: number } | undefined,
  at: number,
  gapMs = COUNT_GAP_MS,
): { readAt: number; readCount: number; listenedAt?: number; listenCount: number } {
  const bump = old?.readAt === undefined || at - old.readAt >= gapMs;
  const out: { readAt: number; readCount: number; listenedAt?: number; listenCount: number } = {
    readAt: at,
    readCount: (old?.readCount ?? 0) + (bump ? 1 : 0),
    listenCount: old?.listenCount ?? 0,
  };
  if (old?.listenedAt !== undefined) out.listenedAt = old.listenedAt;
  return out;
}
