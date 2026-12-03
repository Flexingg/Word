/**
 * Player store: the contract the reader (follow-along, "listen from here") and the audio feature share.
 *
 * `player` holds the state and the public actions. The real playback engine is plugged in by the audio feature with
 * `registerPlayerEngine()` (from `features/audio/slots.tsx`, which the shell loads at start-up); until then a stub engine
 * only records what was asked for, so reader code can be written and tested against the final API.
 *
 *     const chapter = usePlayer((s) => s.chapter);
 *     const verse = usePlayer((s) => s.verse);      // 1-based verse being read aloud, or null
 *     player.play({ book: 43, chapter: 3 }, 16);     // from verse 16
 *     player.seekToVerse(18);
 */
import { createStore, useStore, type Store } from './createStore';

export interface ChapterRef {
  book: number;
  chapter: number;
}

/** One thing to play: a whole chapter, optionally starting at a verse. */
export interface QueueItem extends ChapterRef {
  fromVerse?: number;
}

export type PlayerStatus = 'idle' | 'loading' | 'playing' | 'paused' | 'ended' | 'error';

export interface PlayerState {
  status: PlayerStatus;
  /** Shorthand for status === 'playing'. */
  playing: boolean;
  /** The chapter that is loaded (playing or paused), or null. */
  chapter: ChapterRef | null;
  positionMs: number;
  durationMs: number;
  /** 1-based verse being read at positionMs (from verse timings), or null when unknown / before verse 1. */
  verse: number | null;
  /** Playback rate 0.5..2.5. */
  speed: number;
  /** Chapters that play after the current one, in order. */
  queue: QueueItem[];
  error: string | null;
}

/** What the audio engine implements. All methods are fire-and-forget; state flows back through `EngineApi.set`. */
export interface PlayerEngine {
  play(item: QueueItem): void;
  /** Resume the loaded chapter. */
  resume(): void;
  pause(): void;
  stop(): void;
  seekToMs(ms: number): void;
  /** Jump to the start of a 1-based verse of the loaded chapter. */
  seekToVerse(verse: number): void;
  setSpeed(speed: number): void;
  /** Skip to the next/previous queued chapter (or chapter in the Bible when the queue is empty). */
  next(): void;
  previous(): void;
  dispose?(): void;
}

export interface EngineApi {
  get(): PlayerState;
  /** Report state changes (position, status, verse...). `playing` is derived from `status` automatically. */
  set(patch: Partial<Omit<PlayerState, 'playing'>>): void;
}

export interface PlayerActions {
  /** Start a chapter now (optionally from a verse). The previous chapter is dropped, the queue is kept. */
  play(ref: ChapterRef, fromVerse?: number): void;
  /** Resume when paused / start the current chapter again. */
  resume(): void;
  pause(): void;
  toggle(): void;
  stop(): void;
  seekToVerse(verse: number): void;
  seekToMs(ms: number): void;
  setSpeed(speed: number): void;
  next(): void;
  previous(): void;
  /** Append chapters to the queue (optionally starting playback when nothing is loaded). */
  enqueue(items: QueueItem[], startIfIdle?: boolean): void;
  /** Replace the queue. */
  setQueue(items: QueueItem[]): void;
  clearQueue(): void;
}

export type PlayerStore = Store<PlayerState> & PlayerActions & {
  /** True once a real engine is registered. */
  readonly hasEngine: boolean;
};

const INITIAL: PlayerState = {
  status: 'idle',
  playing: false,
  chapter: null,
  positionMs: 0,
  durationMs: 0,
  verse: null,
  speed: 1,
  queue: [],
  error: null,
};

/** Used until the audio feature registers a real engine: records intent only, no sound. */
function stubEngine(api: EngineApi): PlayerEngine {
  return {
    play: (item) => api.set({ chapter: { book: item.book, chapter: item.chapter }, status: 'paused', positionMs: 0, verse: item.fromVerse ?? null }),
    resume: () => undefined,
    pause: () => api.set({ status: 'paused' }),
    stop: () => api.set({ status: 'idle', chapter: null, positionMs: 0, verse: null }),
    seekToMs: (ms) => api.set({ positionMs: ms }),
    seekToVerse: (verse) => api.set({ verse }),
    setSpeed: (speed) => api.set({ speed }),
    next: () => undefined,
    previous: () => undefined,
  };
}

export function createPlayerStore(): PlayerStore & { registerEngine(factory: (api: EngineApi) => PlayerEngine): () => void } {
  const store = createStore<PlayerState>({ ...INITIAL });
  const api: EngineApi = {
    get: store.get,
    set(patch) {
      const status = patch.status ?? store.get().status;
      store.set({ ...patch, playing: status === 'playing' });
    },
  };
  let engine: PlayerEngine = stubEngine(api);
  let real = false;
  /** A play() issued before the engine registered; replayed on registration. */
  let pending: QueueItem | null = null;

  const speedClamp = (s: number) => Math.min(2.5, Math.max(0.5, s));

  const actions: PlayerActions = {
    play(ref, fromVerse) {
      const item: QueueItem = { book: ref.book, chapter: ref.chapter, ...(fromVerse ? { fromVerse } : {}) };
      if (!real) pending = item;
      engine.play(item);
    },
    resume: () => engine.resume(),
    pause: () => engine.pause(),
    toggle() {
      const s = store.get();
      if (s.playing) engine.pause();
      else if (s.chapter) engine.resume();
    },
    stop: () => engine.stop(),
    seekToVerse: (v) => engine.seekToVerse(v),
    seekToMs: (ms) => engine.seekToMs(Math.max(0, ms)),
    setSpeed(speed) {
      engine.setSpeed(speedClamp(speed));
    },
    next: () => engine.next(),
    previous: () => engine.previous(),
    enqueue(items, startIfIdle = false) {
      store.set((s) => ({ queue: [...s.queue, ...items] }));
      const s = store.get();
      if (startIfIdle && !s.chapter) {
        const [first, ...rest] = s.queue;
        if (first) {
          store.set({ queue: rest });
          actions.play(first, first.fromVerse);
        }
      }
    },
    setQueue: (items) => store.set({ queue: [...items] }),
    clearQueue: () => store.set({ queue: [] }),
  };

  return {
    ...store,
    ...actions,
    get hasEngine() {
      return real;
    },
    /**
     * Install the playback engine (called once by the audio feature). The factory receives `{ get, set }` to report state.
     * Returns a function that uninstalls it (restoring the stub).
     */
    registerEngine(factory) {
      engine.dispose?.();
      engine = factory(api);
      real = true;
      if (pending) {
        const p = pending;
        pending = null;
        engine.play(p);
      }
      return () => {
        engine.dispose?.();
        engine = stubEngine(api);
        real = false;
      };
    },
  };
}

/** The app-wide player. Read state with `usePlayer`, control it with `player.play(...)` etc. */
export const player = createPlayerStore();

export function registerPlayerEngine(factory: (api: EngineApi) => PlayerEngine): () => void {
  return player.registerEngine(factory);
}

/** Select a slice of the player state: `const playing = usePlayer((s) => s.playing)`. */
export function usePlayer<T>(select: (s: PlayerState) => T, isEqual?: (a: T, b: T) => boolean): T {
  return useStore(player, select, isEqual);
}
