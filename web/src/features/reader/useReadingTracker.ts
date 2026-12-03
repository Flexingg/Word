import { useEffect, useRef } from 'react';
import { useCollection, useWriter } from '../../data';
import { chapterId } from '../../lib/bible';
import { IDLE_MS, MIN_SESSION_SECONDS, ReadingTracker, markRead, shouldSaveSnapshot, type ChapterMeta, type Snapshot, type Visible } from '../../lib/reader/tracker';

interface Options {
  /** Verses currently on screen, per chapter. */
  getVisible: () => Visible[];
  meta: (book: number, chapter: number) => ChapterMeta | undefined;
}

/**
 * Android-parity reading tracking: once a second while the page is visible and the user interacted within 90 s, feeds the
 * visible verses to the tracker. Writes growing `sessions` docs (same id per session) and `chapterProgress` when a chapter
 * counts as read. Pauses and flushes when the tab is hidden or the reader unmounts.
 */
export function useReadingTracker({ getVisible, meta }: Options): void {
  const sessions = useWriter('sessions');
  const progress = useWriter('chapterProgress');
  const { docs: progressDocs } = useCollection('chapterProgress');
  const progressRef = useRef(progressDocs);
  progressRef.current = progressDocs;
  const api = useRef({ sessions, progress, getVisible, meta });
  api.current = { sessions, progress, getVisible, meta };

  useEffect(() => {
    const tracker = new ReadingTracker();
    let lastInteraction = Date.now();
    let sessionId: { start: number; id: string } | null = null;
    let lastSaved = -1;

    const save = (snap: Snapshot) => {
      if (snap.seconds < MIN_SESSION_SECONDS) return;
      lastSaved = snap.seconds;
      if (!sessionId || sessionId.start !== snap.startMs) sessionId = { start: snap.startMs, id: crypto.randomUUID() };
      api.current.sessions
        .put(
          { start: snap.startMs, end: Math.max(snap.endMs, snap.startMs), kind: 'read', verseStart: snap.verseStart, verseEnd: snap.verseEnd, seconds: snap.seconds },
          sessionId.id,
        )
        .done.catch(() => undefined);
    };
    const flush = () => {
      // Like Android: saving does not end the session; a gap longer than 5 min does.
      const snap = tracker.current();
      if (snap) save(snap);
    };
    const touch = () => {
      lastInteraction = Date.now();
    };
    const tick = () => {
      const now = Date.now();
      if (document.visibilityState !== 'visible' || now - lastInteraction > IDLE_MS) {
        if (lastSaved !== tracker.current()?.seconds) flush();
        return;
      }
      const visible = api.current.getVisible();
      if (!visible.length) return;
      const u = tracker.tick(now, visible, api.current.meta);
      if (u.closed) save(u.closed);
      if (u.session && shouldSaveSnapshot(u.session.seconds)) save(u.session);
      for (const c of u.newlyRead) {
        const id = String(chapterId(c.book, c.chapter));
        const old = progressRef.current.find((d) => d.id === id);
        api.current.progress.put(markRead(old, now), id).done.catch(() => undefined);
      }
    };

    const events = ['pointerdown', 'pointermove', 'keydown', 'wheel', 'touchstart', 'scroll'] as const;
    for (const e of events) window.addEventListener(e, touch, { passive: true, capture: true });
    const timer = setInterval(tick, 1000);
    const onVis = () => {
      if (document.visibilityState !== 'visible') flush();
      else touch();
    };
    document.addEventListener('visibilitychange', onVis);
    window.addEventListener('pagehide', flush);
    return () => {
      clearInterval(timer);
      for (const e of events) window.removeEventListener(e, touch, { capture: true });
      document.removeEventListener('visibilitychange', onVis);
      window.removeEventListener('pagehide', flush);
      flush();
    };
  }, []);
}
