/**
 * The playback engine: an HTMLAudioElement that streams `getChapterAudio()` URLs (Opus first, MP3 fallback), reports state
 * through the player store API, and implements the queue, continuous play, verse loop, sleep timer, Media Session and
 * listening tracking. Registered by `features/audio/slots.tsx` with `registerPlayerEngine`.
 */
import { getAudioManifest, getChapterAudio, getVerseTimings, startOfVerse, verseAt, type ChapterAudio } from '../content';
import { books, chapterId } from '../bible';
import { settingsStore, updateSettings } from '../../data/settings';
import type { ChapterRef, EngineApi, PlayerEngine, QueueItem } from '../stores/player';
import { toast } from '../stores/toast';
import { audioExtras, installControls } from './extras';
import * as session from './mediaSession';
import { advance, describeChapters, followingPlayable, precedingPlayable, type HasAudio } from './queue';
import { ListeningRecorder, type RecorderIO } from './recorder';
import { createFirestoreIO } from './recorderIO';
import { loadResume, saveResume } from './resume';
import { SleepTimerLogic } from './sleepTimer';
import { orderSources } from './sources';
import { afterPass, loopEnded, makeLoop, type VerseLoop } from './verseLoop';

const counts = books.books.map((b) => b.chapters);
const TICK_MS = 1000;
const SAVE_RESUME_EVERY_TICKS = 5;

const refName = (r: ChapterRef) => `${books.name(r.book)} ${r.chapter}`;
const sameRef = (a: ChapterRef | null, b: ChapterRef | null) => !!a && !!b && a.book === b.book && a.chapter === b.chapter;

export interface EngineOptions {
  createAudio?: () => HTMLAudioElement;
  io?: RecorderIO;
}

export function createEngine(api: EngineApi, opts: EngineOptions = {}): PlayerEngine {
  const audio = opts.createAudio ? opts.createAudio() : new Audio();
  audio.preload = 'auto';
  audio.preservesPitch = true;
  const sleep = new SleepTimerLogic();
  const recorder = new ListeningRecorder(opts.io ?? createFirestoreIO());

  let manifestChapters: Record<string, unknown> | null = null;
  const hasAudio: HasAudio = (r) => !manifestChapters || String(chapterId(r.book, r.chapter)) in manifestChapters;
  const ensureManifest = async () => {
    if (!manifestChapters) manifestChapters = (await getAudioManifest()).chapters;
  };

  /** Bumped on every chapter load / stop; async work from an older generation is dropped. */
  let token = 0;
  let active = false;
  let info: ChapterAudio | null = null;
  let starts: number[] | null = null;
  let sources: string[] = [];
  let sourceIndex = 0;
  let pendingSeekMs: number | null = null;
  let wantPlay = false;
  let loop: VerseLoop | null = null;
  let lastPosSet = -1;
  let ticks = 0;
  let timer: ReturnType<typeof setInterval> | null = null;
  let noticeTimer: ReturnType<typeof setTimeout> | null = null;

  // ---- state helpers --------------------------------------------------------------------------------------------------
  const chapter = () => api.get().chapter;
  const durationMs = () => {
    const d = audio.duration;
    return Number.isFinite(d) && d > 0 ? d * 1000 : api.get().durationMs || (info ? info.duration * 1000 : 0);
  };
  const positionMs = () => Math.round(audio.currentTime * 1000);

  function notice(message: string): void {
    audioExtras.set({ notice: message });
    if (noticeTimer) clearTimeout(noticeTimer);
    noticeTimer = setTimeout(() => audioExtras.set({ notice: null }), 6000);
    toast(message, { kind: 'info' });
  }

  function report(force = false): void {
    const pos = positionMs();
    if (!force && pos === lastPosSet) return;
    lastPosSet = pos;
    api.set({ positionMs: pos, durationMs: durationMs(), verse: starts ? verseAt(starts, pos) : null });
  }

  function persistResume(): void {
    const ch = chapter();
    if (ch && active) saveResume(ch, positionMs(), durationMs());
  }

  function setLoop(next: VerseLoop | null): void {
    loop = next;
    audioExtras.set({ loop: next });
  }

  function updateSession(): void {
    const s = api.get();
    session.setPlaybackState(s.status === 'playing' || s.status === 'loading' ? 'playing' : s.chapter ? 'paused' : 'none');
    session.setPositionState(durationMs(), positionMs(), s.speed);
  }

  // ---- loading --------------------------------------------------------------------------------------------------------
  function releaseCurrent(): void {
    const ch = chapter();
    if (ch && active) {
      persistResume();
      recorder.stop(ch, positionMs(), durationMs());
    }
  }

  async function load(item: QueueItem, opts2: { autoplay: boolean; startMs?: number }): Promise<void> {
    releaseCurrent();
    const t = ++token;
    const ref: ChapterRef = { book: item.book, chapter: item.chapter };
    active = true;
    wantPlay = opts2.autoplay;
    info = null;
    starts = null;
    lastPosSet = -1;
    if (loop && !sameRef(loop.chapter, ref)) setLoop(null);
    api.set({ status: 'loading', chapter: ref, positionMs: opts2.startMs ?? 0, durationMs: 0, verse: null, error: null });
    session.setMetadata(refName(ref));
    try {
      const [a, timings] = await Promise.all([getChapterAudio(ref.book, ref.chapter), getVerseTimings(ref.book, ref.chapter).catch(() => null)]);
      if (t !== token) return;
      if (!a) {
        // Not reachable through play() (it checks first); a skipped-over chapter ends here.
        fail(`${refName(ref)} has no audio yet.`);
        return;
      }
      info = a;
      starts = timings && timings.length > 0 ? timings : null;
      let startMs = opts2.startMs ?? 0;
      if (item.fromVerse && starts) startMs = startOfVerse(starts, item.fromVerse) ?? startMs;
      pendingSeekMs = startMs > 0 ? startMs : null;
      sources = orderSources(a.urls, (m) => audio.canPlayType(m));
      sourceIndex = 0;
      api.set({ durationMs: Math.round(a.duration * 1000), positionMs: startMs, verse: starts ? verseAt(starts, startMs) : item.fromVerse ?? null });
      recorder.start(ref, startMs);
      attach();
    } catch {
      if (t !== token) return;
      fail(navigator.onLine === false ? "You're offline and this chapter isn't saved for offline listening." : "Couldn't load this chapter's audio. Check your connection and try again.");
    }
  }

  function attach(): void {
    audio.src = sources[sourceIndex] ?? '';
    audio.defaultPlaybackRate = api.get().speed;
    audio.playbackRate = api.get().speed;
    audio.volume = 1;
    audio.load();
    if (wantPlay) tryPlay();
    else api.set({ status: 'paused' });
  }

  function tryPlay(): void {
    wantPlay = true;
    const p = audio.play();
    if (p && typeof p.catch === 'function') {
      p.catch((e: unknown) => {
        if (e instanceof DOMException && e.name === 'AbortError') return; // superseded by a new load
        if (e instanceof DOMException && e.name === 'NotAllowedError') {
          wantPlay = false;
          api.set({ status: 'paused' }); // autoplay blocked: wait for a tap
        }
        // Other failures surface through the element's `error` event.
      });
    }
  }

  function fail(message: string): void {
    wantPlay = false;
    audio.pause();
    api.set({ status: 'error', error: message });
    updateSession();
    const ch = chapter();
    if (ch && active) recorder.playingChanged(ch, false, positionMs(), durationMs());
  }

  // ---- element events -------------------------------------------------------------------------------------------------
  const on = (type: string, fn: (e: Event) => void) => {
    audio.addEventListener(type, fn);
    return () => audio.removeEventListener(type, fn);
  };
  const offs: Array<() => void> = [];

  offs.push(
    on('loadedmetadata', () => {
      if (!active) return;
      if (pendingSeekMs !== null) {
        audio.currentTime = pendingSeekMs / 1000;
        pendingSeekMs = null;
      }
      report(true);
      updateSession();
    }),
    on('durationchange', () => active && report(true)),
    on('playing', () => {
      if (!active) return;
      const ch = chapter();
      api.set({ status: 'playing', error: null });
      if (ch) recorder.playingChanged(ch, true, positionMs(), durationMs());
      updateSession();
    }),
    on('waiting', () => {
      if (!active || !wantPlay) return;
      const ch = chapter();
      api.set({ status: 'loading' });
      if (ch) recorder.playingChanged(ch, false, positionMs(), durationMs());
    }),
    on('pause', () => {
      if (!active || audio.ended) return;
      const ch = chapter();
      if (api.get().status !== 'error') api.set({ status: 'paused' });
      if (ch) recorder.playingChanged(ch, false, positionMs(), durationMs());
      persistResume();
      updateSession();
    }),
    on('timeupdate', () => active && onTime()),
    on('seeked', () => active && onTime()),
    on('ended', () => active && onEnded()),
    on('error', () => active && onError()),
  );

  function onTime(): void {
    if (loop) {
      const l = loop;
      if (loopEnded(l, positionMs(), durationMs())) {
        loopBack(l);
        return;
      }
    }
    report();
  }

  function loopBack(l: VerseLoop): void {
    const next = afterPass(l);
    if (next) {
      setLoop(next);
      audio.currentTime = next.startMs / 1000;
      report(true);
    } else {
      setLoop(null); // requested passes done: keep playing on
      report();
    }
  }

  function onError(): void {
    if (sourceIndex + 1 < sources.length) {
      // Opus failed (old Safari, bad network...): retry the same chapter as MP3 from where we were.
      pendingSeekMs = positionMs() || pendingSeekMs;
      sourceIndex++;
      attach();
      return;
    }
    const offline = navigator.onLine === false;
    fail(offline ? "You're offline. This chapter isn't available without a connection." : "Couldn't play this chapter. Check your connection and try again.");
  }

  function onEnded(): void {
    const ch = chapter();
    if (!ch) return;
    if (loop && loopEnded(loop, positionMs(), durationMs(), true)) {
      // The loop runs to the end of the chapter audio: go round again, or fall through when the passes are done.
      const next = afterPass(loop);
      if (next) {
        setLoop(next);
        audio.currentTime = next.startMs / 1000;
        tryPlay();
        return;
      }
      setLoop(null);
    }
    recorder.playingChanged(ch, false, durationMs(), durationMs());
    recorder.ended(ch, durationMs());
    saveResume(ch, durationMs(), durationMs());
    if (loop) setLoop(null);
    const stopHere = sleep.onChapterEnded();
    if (stopHere) audioExtras.set({ sleep: sleep.state(performance.now()) });
    api.set({ status: 'ended', positionMs: durationMs(), verse: starts ? verseAt(starts, durationMs()) : null });
    updateSession();
    if (stopHere) return;
    void goNext(true);
  }

  // ---- navigation -----------------------------------------------------------------------------------------------------
  async function goNext(auto: boolean): Promise<void> {
    try {
      await ensureManifest();
    } catch {
      /* offline without a cached manifest: treat everything as playable */
    }
    const s = api.get();
    const continuous = !auto || settingsStore.get().settings.audio.continuous;
    const a = advance(s.chapter, s.queue, continuous, counts, hasAudio);
    api.set({ queue: a.queue });
    if (a.skipped.length > 0) notice(`Skipped ${describeChapters(a.skipped, (b) => books.name(b))} (no audio yet)`);
    if (a.item) {
      void load(a.item, { autoplay: true });
    } else if (!auto) {
      notice('That was the last chapter with audio.');
    }
  }

  async function goPrevious(): Promise<void> {
    const cur = chapter();
    if (!cur) return;
    try {
      await ensureManifest();
    } catch {
      /* ignore */
    }
    const step = precedingPlayable(cur, counts, hasAudio);
    if (step.skipped.length > 0) notice(`Skipped ${describeChapters([...step.skipped].reverse(), (b) => books.name(b))} (no audio yet)`);
    if (step.ref) void load(step.ref, { autoplay: true });
    else seek(0);
  }

  function seek(ms: number): void {
    const dur = durationMs();
    const clamped = Math.max(0, dur > 0 ? Math.min(ms, dur) : ms);
    if (audio.readyState === 0) {
      pendingSeekMs = clamped;
    } else {
      audio.currentTime = clamped / 1000;
    }
    api.set({ positionMs: clamped, verse: starts ? verseAt(starts, clamped) : api.get().verse });
    lastPosSet = clamped;
    if (loop && (clamped < loop.startMs || (loop.endMs >= 0 && clamped >= loop.endMs))) setLoop(null);
    updateSession();
  }

  // ---- sleep timer / tick ---------------------------------------------------------------------------------------------
  function tick(): void {
    if (!active) return;
    const now = performance.now();
    const ch = chapter();
    const st = api.get().status;
    if (st === 'playing' && ch) {
      recorder.tick(ch, positionMs(), durationMs());
      if (++ticks % SAVE_RESUME_EVERY_TICKS === 0) persistResume();
      session.setPositionState(durationMs(), positionMs(), api.get().speed);
    }
    const sl = sleep.state(now);
    if (sl.kind !== 'off') {
      if (sl.kind === 'countdown') audioExtras.set({ sleep: sl });
      audio.volume = sleep.volume(now);
      if (sleep.isExpired(now)) {
        sleep.cancel();
        audioExtras.set({ sleep: { kind: 'off' } });
        audio.pause();
        audio.volume = 1;
        notice('Sleep timer finished. Playback paused.');
      }
    }
  }

  timer = setInterval(tick, TICK_MS);

  const onHide = () => {
    const ch = chapter();
    if (ch && active) {
      persistResume();
      recorder.save();
    }
  };
  window.addEventListener('pagehide', onHide);

  // ---- speed (device + settings) --------------------------------------------------------------------------------------
  function applySpeed(speed: number, save: boolean): void {
    audio.defaultPlaybackRate = speed;
    audio.playbackRate = speed;
    api.set({ speed });
    if (save && settingsStore.get().settings.audio.speed !== speed) void updateSettings({ audio: { speed } }).catch(() => undefined);
    updateSession();
  }
  const unsubSettings = settingsStore.subscribe(() => {
    const sp = settingsStore.get().settings.audio.speed;
    if (sp !== api.get().speed) applySpeed(sp, false);
  });
  if (settingsStore.get().settings.audio.speed !== api.get().speed) applySpeed(settingsStore.get().settings.audio.speed, false);

  // ---- engine API -----------------------------------------------------------------------------------------------------
  const engine: PlayerEngine = {
    play(item) {
      // Reflect the request at once (the store contract: chapter/verse are set synchronously) when nothing is loaded.
      if (!active) api.set({ chapter: { book: item.book, chapter: item.chapter }, status: 'loading', positionMs: 0, durationMs: 0, verse: item.fromVerse ?? null, error: null });
      void (async () => {
        try {
          await ensureManifest();
        } catch {
          /* offline: let load() report */
        }
        if (!hasAudio(item)) {
          const msg = `${refName(item)} has no audio yet.`;
          api.set({ error: msg });
          toast(msg, { kind: 'info' });
          // Keep whatever plays now; when idle, move on to the next chapter that has audio.
          if (!active) {
            const step = followingPlayable(item, counts, hasAudio);
            if (step.skipped.length > 0) notice(`Skipped ${describeChapters([item, ...step.skipped], (b) => books.name(b))} (no audio yet)`);
            if (step.ref) void load(step.ref, { autoplay: true });
            else api.set({ status: 'idle', chapter: null, verse: null });
          }
          return;
        }
        void load(item, { autoplay: true });
      })();
    },
    resume() {
      const s = api.get();
      if (!s.chapter) {
        const r = loadResume();
        if (r) void load({ book: r.book, chapter: r.chapter }, { autoplay: true, startMs: r.positionMs });
        return;
      }
      if (s.status === 'error' || !audio.src) {
        void load({ book: s.chapter.book, chapter: s.chapter.chapter }, { autoplay: true, startMs: s.positionMs });
      } else if (s.status === 'ended') {
        const q = s.queue.length > 0;
        void resumeFromEnded();
      } else {
        tryPlay();
        if (s.status === 'paused') api.set({ status: 'loading' });
      }
    },
    pause() {
      wantPlay = false;
      audio.pause();
    },
    stop() {
      releaseCurrent();
      token++;
      active = false;
      wantPlay = false;
      audio.pause();
      audio.removeAttribute('src');
      audio.load();
      info = null;
      starts = null;
      setLoop(null);
      sleep.cancel();
      audioExtras.set({ sleep: { kind: 'off' }, notice: null });
      api.set({ status: 'idle', chapter: null, positionMs: 0, durationMs: 0, verse: null, error: null });
      session.clearSession();
    },
    seekToMs: (ms) => seek(ms),
    seekToVerse(verse) {
      if (!starts) return;
      const ms = startOfVerse(starts, verse);
      if (ms !== null) seek(ms);
    },
    setSpeed: (speed) => applySpeed(speed, true),
    next: () => void goNext(false),
    previous: () => void goPrevious(),
    dispose() {
      if (timer) clearInterval(timer);
      if (noticeTimer) clearTimeout(noticeTimer);
      offs.forEach((f) => f());
      window.removeEventListener('pagehide', onHide);
      unsubSettings();
      uninstall();
      uninstallSession();
      audio.pause();
      audio.removeAttribute('src');
      audio.load();
      active = false;
      session.clearSession();
    },
  };

  /** Play pressed on a finished chapter: the next one if there is any, otherwise listen again from the start. */
  async function resumeFromEnded(): Promise<void> {
    try {
      await ensureManifest();
    } catch {
      /* ignore */
    }
    const s = api.get();
    const a = advance(s.chapter, s.queue, true, counts, hasAudio);
    if (a.item) {
      api.set({ queue: a.queue });
      void load(a.item, { autoplay: true });
    } else if (s.chapter) {
      void load(s.chapter, { autoplay: true });
    }
  }

  const uninstallSession = session.installHandlers({
    play: () => engine.resume(),
    pause: () => engine.pause(),
    stop: () => engine.stop(),
    previous: () => engine.previous(),
    next: () => engine.next(),
    seekBy: (d) => seek(positionMs() + d),
    seekTo: (ms) => seek(ms),
  });

  const uninstall = installControls({
    sleepMinutes(m) {
      sleep.startMinutes(m, performance.now());
      audioExtras.set({ sleep: sleep.state(performance.now()) });
    },
    sleepEndOfChapter() {
      sleep.startEndOfChapter();
      audioExtras.set({ sleep: sleep.state(performance.now()) });
    },
    sleepCancel() {
      sleep.cancel();
      audio.volume = 1;
      audioExtras.set({ sleep: { kind: 'off' } });
    },
    async startLoop(first, last, repeats) {
      const ch = chapter();
      if (!ch || !starts) return false;
      const l = makeLoop(ch, starts, first, last, repeats);
      if (!l) return false;
      setLoop(l);
      seek(l.startMs);
      if (api.get().status !== 'playing') engine.resume();
      return true;
    },
    stopLoop: () => setLoop(null),
    skipBy: (d) => seek(positionMs() + d),
  });

  return engine;
}
