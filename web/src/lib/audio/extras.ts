/**
 * Player features beyond the shared store contract: the sleep timer and the verse loop. The engine (engine.ts) installs
 * the implementation with `installControls`; UI code reads `audioExtras` and calls `audioControls`.
 */
import { createStore, useStore } from '../stores/createStore';
import type { SleepTimerState } from './sleepTimer';
import type { VerseLoop } from './verseLoop';

export interface AudioExtras {
  sleep: SleepTimerState;
  loop: VerseLoop | null;
  /** Transient message about the last skip/problem ("Skipped Galatians (no audio yet)"). */
  notice: string | null;
}

export const audioExtras = createStore<AudioExtras>({ sleep: { kind: 'off' }, loop: null, notice: null });

export interface AudioControls {
  sleepMinutes(minutes: number): void;
  sleepEndOfChapter(): void;
  sleepCancel(): void;
  /** Repeat verses first..last of the loaded chapter `repeats` times (0 = until stopped). Resolves false without timings. */
  startLoop(first: number, last: number, repeats: number): Promise<boolean>;
  stopLoop(): void;
  skipBy(deltaMs: number): void;
}

const NOOP: AudioControls = {
  sleepMinutes: () => undefined,
  sleepEndOfChapter: () => undefined,
  sleepCancel: () => undefined,
  startLoop: async () => false,
  stopLoop: () => undefined,
  skipBy: () => undefined,
};

export const audioControls: AudioControls = {
  sleepMinutes: (m) => impl.sleepMinutes(m),
  sleepEndOfChapter: () => impl.sleepEndOfChapter(),
  sleepCancel: () => impl.sleepCancel(),
  startLoop: (a, b, c) => impl.startLoop(a, b, c),
  stopLoop: () => impl.stopLoop(),
  skipBy: (d) => impl.skipBy(d),
};

let impl: AudioControls = NOOP;

export function installControls(c: AudioControls): () => void {
  impl = c;
  return () => {
    if (impl === c) impl = NOOP;
  };
}

export function useAudioExtras<T>(select: (s: AudioExtras) => T, isEqual?: (a: T, b: T) => boolean): T {
  return useStore(audioExtras, select, isEqual);
}
