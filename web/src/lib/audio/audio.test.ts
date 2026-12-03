import { describe, expect, it } from 'vitest';
import { verseAt, startOfVerse } from '../content';
import { books } from '../bible';
import { SleepTimerLogic, sleepLabel } from './sleepTimer';
import { ListeningTracker, isListened } from './listeningTracker';
import { advance, describeChapters, followingPlayable, precedingPlayable, restOfBook } from './queue';
import { afterPass, loopEnded, makeLoop, LOOP_TO_END, loopLabel } from './verseLoop';
import { parseResume, resumePosition } from './resume';
import { orderSources } from './sources';
import { planDayNumber, referencesToQueue } from './plan';
import { chapterListenedData, sessionDataFrom } from './sessions';
import { formatClock, formatSpeed } from './format';

const counts = books.books.map((b) => b.chapters);
const noGal = (r: { book: number; chapter: number }) => r.book !== 48; // Galatians has no audio

describe('verse from time', () => {
  const starts = [0, 4000, 9000, 15000];
  it('maps a position to the 1-based verse', () => {
    expect(verseAt(starts, 0)).toBe(1);
    expect(verseAt(starts, 3999)).toBe(1);
    expect(verseAt(starts, 4000)).toBe(2);
    expect(verseAt(starts, 14999)).toBe(3);
    expect(verseAt(starts, 99999)).toBe(4);
  });
  it('is null before verse 1 (intro) and without timings', () => {
    expect(verseAt([1200, 5000], 500)).toBeNull();
    expect(verseAt([], 100)).toBeNull();
  });
  it('finds the start of a verse', () => {
    expect(startOfVerse(starts, 3)).toBe(9000);
    expect(startOfVerse(starts, 9)).toBeNull();
  });
});

describe('sleep timer', () => {
  it('counts down and expires', () => {
    const t = new SleepTimerLogic();
    t.startMinutes(15, 1000);
    expect(t.state(1000)).toEqual({ kind: 'countdown', totalMs: 900_000, remainingMs: 900_000 });
    expect(t.isExpired(1000 + 899_999)).toBe(false);
    expect(t.isExpired(1000 + 900_000)).toBe(true);
    expect(t.state(10_000_000)).toMatchObject({ remainingMs: 0 });
  });
  it('clamps minutes to 1..600', () => {
    const t = new SleepTimerLogic();
    t.startMinutes(0, 0);
    expect(t.state(0)).toMatchObject({ totalMs: 60_000 });
    t.startMinutes(9999, 0);
    expect(t.state(0)).toMatchObject({ totalMs: 600 * 60_000 });
  });
  it('fades out linearly over the last 10 s', () => {
    const t = new SleepTimerLogic();
    t.startMinutes(1, 0);
    expect(t.volume(0)).toBe(1);
    expect(t.volume(50_000)).toBe(1);
    expect(t.volume(55_000)).toBeCloseTo(0.5);
    expect(t.volume(60_000)).toBe(0);
  });
  it('end of chapter stops once, then resets', () => {
    const t = new SleepTimerLogic();
    expect(t.onChapterEnded()).toBe(false);
    t.startEndOfChapter();
    expect(t.state(0)).toEqual({ kind: 'chapter' });
    expect(t.isExpired(1e12)).toBe(false);
    expect(t.onChapterEnded()).toBe(true);
    expect(t.state(0)).toEqual({ kind: 'off' });
    expect(t.onChapterEnded()).toBe(false);
  });
  it('cancel and labels', () => {
    const t = new SleepTimerLogic();
    t.startMinutes(30, 0);
    expect(sleepLabel(t.state(65_000))).toBe('28:55 left');
    t.cancel();
    expect(sleepLabel(t.state(0))).toBe('Off');
    t.startEndOfChapter();
    expect(sleepLabel(t.state(0))).toBe('End of chapter');
    expect(t.volume(0)).toBe(1);
  });
});

describe('listening tracker (session accounting)', () => {
  const john11 = { book: 43, chapter: 11 };
  const john12 = { book: 43, chapter: 12 };
  const dur = 300_000;

  it('counts only time audio was playing', () => {
    const t = new ListeningTracker();
    t.onChapterStart(john11, 0);
    t.onPlayingChanged(0, john11, true, 0, dur);
    t.onPosition(5_000, john11, 5_000, dur);
    t.onPosition(10_000, john11, 10_000, dur);
    t.onPlayingChanged(12_000, john11, false, 12_000, dur);
    t.onPosition(100_000, john11, 12_000, dur);
    t.onPlayingChanged(200_000, john11, true, 12_000, dur);
    t.onPosition(205_000, john11, 17_000, dur);
    expect(t.snapshot()?.seconds).toBe(17);
  });
  it('a short pause keeps one session, a long one starts another', () => {
    const t = new ListeningTracker();
    t.onChapterStart(john11, 0);
    t.onPlayingChanged(1_000, john11, true, 0, dur);
    t.onPlayingChanged(11_000, john11, false, 10_000, dur);
    t.onPlayingChanged(70_000, john11, true, 10_000, dur);
    t.onPlayingChanged(80_000, john11, false, 20_000, dur);
    expect(t.snapshot()).toMatchObject({ startMs: 1_000, seconds: 20 });
    t.onPlayingChanged(80_000 + 6 * 60_000, john11, true, 20_000, dur);
    t.onPlayingChanged(90_000 + 6 * 60_000, john11, false, 30_000, dur);
    expect(t.snapshot()).toMatchObject({ startMs: 80_000 + 6 * 60_000, seconds: 10 });
  });
  it('a session spans chapters', () => {
    const t = new ListeningTracker();
    t.onChapterStart(john11, 0);
    t.onPlayingChanged(0, john11, true, 0, dur);
    t.onPosition(5_000, john11, 5_000, dur);
    t.onChapterStop(john11, dur, dur);
    t.onChapterStart(john12, 0);
    t.onPosition(10_000, john12, 5_000, dur);
    expect(t.snapshot()).toMatchObject({ firstChapter: john11, lastChapter: john12, seconds: 10 });
  });
  it('nothing played, no session; a frozen tab is not credited', () => {
    expect(new ListeningTracker().snapshot()).toBeNull();
    const a = new ListeningTracker();
    a.onPlayingChanged(0, john11, true, 0, dur);
    a.onPlayingChanged(500, john11, false, 500, dur);
    expect(a.snapshot()).toBeNull();
    const b = new ListeningTracker();
    b.onPlayingChanged(0, john11, true, 0, dur);
    b.onPosition(5_000, john11, 5_000, dur);
    b.onPosition(600_000, john11, 6_000, dur);
    expect(b.snapshot()?.seconds).toBe(5);
  });
  it('listened needs real play, not just a seek to the end', () => {
    const t = new ListeningTracker();
    t.onChapterStart(john11, 0);
    t.onPlayingChanged(0, john11, true, 0, dur);
    t.onPosition(1_000, john11, 1_000, dur);
    t.onPosition(2_000, john11, 280_000, dur);
    expect(t.shouldMarkListened(john11)).toBe(false);
  });
  it('listened after playing through; resuming near the end still counts; unknown duration is trusted', () => {
    const t = new ListeningTracker();
    t.onChapterStart(john11, 0);
    t.onPlayingChanged(0, john11, true, 0, dur);
    let pos = 0;
    let now = 0;
    for (let i = 0; i < 54; i++) t.onPosition((now += 5_000), john11, (pos += 5_000), dur);
    expect(t.shouldMarkListened(john11)).toBe(true);
    const r = new ListeningTracker();
    r.onChapterStart(john11, 250_000);
    r.onPlayingChanged(0, john11, true, 250_000, dur);
    pos = 250_000;
    now = 0;
    for (let i = 0; i < 8; i++) r.onPosition((now += 5_000), john11, (pos += 5_000), dur);
    expect(r.shouldMarkListened(john11)).toBe(true);
    const u = new ListeningTracker();
    u.onChapterStart(john11, 0);
    expect(u.shouldMarkListened(john11)).toBe(true);
  });
  it('90% threshold', () => {
    expect(isListened(269_999, 300_000)).toBe(false);
    expect(isListened(270_000, 300_000)).toBe(true);
    expect(isListened(10, 0)).toBe(false);
  });
});

describe('session and progress documents', () => {
  it('maps a snapshot to a listen session over verse 1 .. last verse', () => {
    const d = sessionDataFrom(
      { startMs: 1, endMs: 9, seconds: 8, firstChapter: { book: 43, chapter: 3 }, lastChapter: { book: 43, chapter: 4 } },
      (b, c) => books.verseCount(b, c),
    );
    expect(d).toEqual({ start: 1, end: 9, kind: 'listen', verseStart: 43003001, verseEnd: 43004054, seconds: 8 });
  });
  it('chapterProgress keeps read fields and bumps listenCount', () => {
    expect(chapterListenedData(undefined, 5)).toEqual({ listenedAt: 5, readCount: 0, listenCount: 1 });
    expect(chapterListenedData({ readAt: 2, readCount: 3, listenCount: 4, listenedAt: 1 }, 9)).toEqual({
      readAt: 2,
      listenedAt: 9,
      readCount: 3,
      listenCount: 5,
    });
  });
});

describe('queue advance', () => {
  it('navigates across book boundaries and skips Galatians', () => {
    expect(followingPlayable({ book: 47, chapter: 13 }, counts, noGal).ref).toEqual({ book: 49, chapter: 1 });
    expect(followingPlayable({ book: 47, chapter: 13 }, counts, noGal).skipped).toHaveLength(6);
    expect(precedingPlayable({ book: 49, chapter: 1 }, counts, noGal).ref).toEqual({ book: 47, chapter: 13 });
    expect(followingPlayable({ book: 66, chapter: 22 }, counts, noGal).ref).toBeNull();
    expect(precedingPlayable({ book: 1, chapter: 1 }, counts, noGal).ref).toBeNull();
  });
  it('queue head wins over continuous play', () => {
    const a = advance({ book: 43, chapter: 3 }, [{ book: 19, chapter: 23 }, { book: 1, chapter: 1 }], true, counts, noGal);
    expect(a.item).toEqual({ book: 19, chapter: 23 });
    expect(a.queue).toEqual([{ book: 1, chapter: 1 }]);
  });
  it('continues to the next chapter only when continuous play is on', () => {
    expect(advance({ book: 43, chapter: 3 }, [], true, counts, noGal).item).toEqual({ book: 43, chapter: 4 });
    expect(advance({ book: 43, chapter: 3 }, [], false, counts, noGal).item).toBeNull();
  });
  it('skips queued chapters without audio and reports them', () => {
    const a = advance({ book: 43, chapter: 3 }, [{ book: 48, chapter: 1 }, { book: 48, chapter: 2 }, { book: 49, chapter: 1 }], false, counts, noGal);
    expect(a.item).toEqual({ book: 49, chapter: 1 });
    expect(a.skipped).toHaveLength(2);
  });
  it('plays through the rest of a book', () => {
    const q = restOfBook({ book: 43, chapter: 19 }, counts, noGal);
    expect(q.map((x) => x.chapter)).toEqual([20, 21]);
    expect(restOfBook({ book: 48, chapter: 1 }, counts, noGal)).toEqual([]);
  });
  it('describes chapter runs', () => {
    const name = (b: number) => books.name(b);
    expect(describeChapters([{ book: 43, chapter: 1 }, { book: 43, chapter: 2 }, { book: 43, chapter: 4 }, { book: 44, chapter: 1 }], name)).toBe(
      'John 1–2, John 4, Acts 1',
    );
    expect(describeChapters([], name)).toBe('');
  });
});

describe('verse loop', () => {
  const starts = [0, 4000, 9000, 15000];
  const ch = { book: 43, chapter: 3 };
  it('builds a range from verse timings', () => {
    const l = makeLoop(ch, starts, 2, 3, 3);
    expect(l).toMatchObject({ firstVerse: 2, lastVerse: 3, startMs: 4000, endMs: 15000, repeats: 3 });
    expect(makeLoop(ch, starts, 4, 2, 0)).toMatchObject({ firstVerse: 2, lastVerse: 4, endMs: LOOP_TO_END });
    expect(makeLoop(ch, null, 1, 2, 3)).toBeNull();
    expect(loopLabel(l!)).toBe('vv. 2–3');
    expect(loopLabel(makeLoop(ch, starts, 2, 2, 0)!)).toBe('v. 2');
  });
  it('counts passes and stops after the requested number', () => {
    let l = makeLoop(ch, starts, 1, 1, 2)!;
    l = afterPass(l)!;
    expect(l.completed).toBe(1);
    expect(afterPass(l)).toBeNull();
    const inf = makeLoop(ch, starts, 1, 1, 0)!;
    expect(afterPass(afterPass(inf)!)).not.toBeNull();
  });
  it('detects the end of the range', () => {
    const l = makeLoop(ch, starts, 2, 2, 0)!;
    expect(loopEnded(l, 8999, 20000)).toBe(false);
    expect(loopEnded(l, 9000, 20000)).toBe(true);
    const toEnd = makeLoop(ch, starts, 4, 4, 0)!;
    expect(loopEnded(toEnd, 19800, 20000)).toBe(true);
    expect(loopEnded(toEnd, 16000, 20000)).toBe(false);
    expect(loopEnded(toEnd, 0, 20000, true)).toBe(true);
    expect(loopEnded(l, 0, 20000, true)).toBe(false);
  });
});

describe('resume memory', () => {
  it('parses stored values defensively', () => {
    expect(parseResume(null)).toBeNull();
    expect(parseResume('nope')).toBeNull();
    expect(parseResume('{"book":99,"chapter":1}')).toBeNull();
    expect(parseResume('{"book":43,"chapter":3,"positionMs":12000.7,"updatedAt":5}')).toEqual({ book: 43, chapter: 3, positionMs: 12000, updatedAt: 5 });
  });
  it('a finished chapter resumes from the start', () => {
    expect(resumePosition(299_500, 300_000)).toBe(0);
    expect(resumePosition(120_000, 300_000)).toBe(120_000);
    expect(resumePosition(5, 0)).toBe(5);
  });
});

describe('audio sources', () => {
  const urls = ['https://x/a.opus', 'https://x/a.mp3'];
  it('prefers opus, falls back to mp3 when opus cannot play', () => {
    expect(orderSources(urls, () => 'probably')).toEqual(urls);
    expect(orderSources(urls, (m) => (m.includes('opus') ? '' : 'maybe'))).toEqual([urls[1], urls[0]]);
  });
});

describe('plan day to queue', () => {
  it('computes the day number from local dates', () => {
    expect(planDayNumber('2026-12-01', new Date(2026, 11, 1, 23, 59))).toBe(1);
    expect(planDayNumber('2026-12-01', new Date(2026, 11, 3, 0, 1))).toBe(3);
    expect(planDayNumber('2026-12-05', new Date(2026, 11, 3))).toBe(-1);
    expect(planDayNumber('garbage', new Date())).toBe(0);
  });
  it('expands references to chapters', () => {
    const q = referencesToQueue(['John 3:16-18', 'Genesis 1-3', 'John 3', 'Psalm 23:2'], (b) => books.chapterCount(b));
    expect(q.map((x) => `${x.book}:${x.chapter}:${x.fromVerse ?? ''}`)).toEqual(['43:3:16', '1:1:', '1:2:', '1:3:', '19:23:2']);
  });
});

describe('format', () => {
  it('clock and speed', () => {
    expect(formatClock(187_000)).toBe('3:07');
    expect(formatClock(3_729_000)).toBe('1:02:09');
    expect(formatClock(-5)).toBe('0:00');
    expect(formatSpeed(1.25)).toBe('1.25×');
    expect(formatSpeed(2)).toBe('2×');
  });
});
