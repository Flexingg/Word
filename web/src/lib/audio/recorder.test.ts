import { describe, expect, it } from 'vitest';
import { ListeningRecorder, type RecorderIO } from './recorder';
import type { ChapterProgressData, SessionData } from '../../data/schema';

function fakeIO() {
  let now = 1_000_000;
  const sessions = new Map<string, SessionData>();
  const progress = new Map<string, ChapterProgressData>();
  let modes = 0;
  let n = 0;
  const io: RecorderIO = {
    now: () => now,
    newId: () => `s${++n}`,
    verseCount: () => 36,
    putSession: (id, d) => void sessions.set(id, d),
    progressOf: (id) => progress.get(id),
    putProgress: (id, d) => void progress.set(id, d),
    markListenMode: () => void modes++,
  };
  return { io, sessions, progress, advance: (ms: number) => (now += ms), modes: () => modes };
}

const john3 = { book: 43, chapter: 3 };
const dur = 300_000;

describe('listening recorder', () => {
  it('writes one growing listen session and marks the chapter listened at 90%', () => {
    const f = fakeIO();
    const r = new ListeningRecorder(f.io);
    r.start(john3, 0);
    r.playingChanged(john3, true, 0, dur);
    let pos = 0;
    for (let i = 0; i < 60; i++) {
      f.advance(5000);
      pos += 5000;
      r.tick(john3, pos, dur);
    }
    expect(f.sessions.size).toBe(1);
    const s = [...f.sessions.values()][0]!;
    expect(s).toMatchObject({ kind: 'listen', verseStart: 43003001, verseEnd: 43003036, seconds: 300 });
    expect(f.progress.get('43003')).toMatchObject({ listenCount: 1, readCount: 0 });
    expect(f.modes()).toBe(1);
    // ticking on after 90% does not count the chapter twice
    f.advance(5000);
    r.tick(john3, pos, dur);
    expect(f.progress.get('43003')!.listenCount).toBe(1);
  });

  it('a seek to the end does not mark the chapter listened', () => {
    const f = fakeIO();
    const r = new ListeningRecorder(f.io);
    r.start(john3, 0);
    r.playingChanged(john3, true, 0, dur);
    f.advance(1000);
    r.tick(john3, 1000, dur);
    f.advance(1000);
    r.tick(john3, 290_000, dur);
    r.ended(john3, dur);
    expect(f.progress.size).toBe(0);
  });

  it('keeps read fields when a listen is recorded and saves on pause', () => {
    const f = fakeIO();
    f.progress.set('43003', { readAt: 5, readCount: 2, listenCount: 0 });
    const r = new ListeningRecorder(f.io);
    r.start(john3, 0);
    r.playingChanged(john3, true, 0, dur);
    let pos = 0;
    for (let i = 0; i < 60; i++) {
      f.advance(5000);
      pos += 5000;
      r.tick(john3, pos, dur);
    }
    r.ended(john3, dur);
    expect(f.progress.get('43003')).toMatchObject({ readAt: 5, readCount: 2, listenCount: 1 });
    r.playingChanged(john3, false, dur, dur);
    expect(f.sessions.size).toBe(1);
  });

  it('a new session after a long pause gets a new document id', () => {
    const f = fakeIO();
    const r = new ListeningRecorder(f.io);
    r.start(john3, 0);
    r.playingChanged(john3, true, 0, dur);
    f.advance(5000);
    r.tick(john3, 5000, dur);
    r.playingChanged(john3, false, 5000, dur);
    f.advance(6 * 60_000);
    r.playingChanged(john3, true, 5000, dur);
    f.advance(4000);
    r.tick(john3, 9000, dur);
    r.playingChanged(john3, false, 9000, dur);
    expect(f.sessions.size).toBe(2);
  });
});
