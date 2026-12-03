/**
 * Reading-position store: where the user last read. Held in memory, mirrored to localStorage for instant restore, and
 * persisted (debounced) to the settings document (`readerPosition`) so it follows the user across devices.
 *
 *     const pos = usePosition();                      // { book, chapter, verse, scrollOffset, updatedAt }
 *     setPosition({ book: 43, chapter: 3, verse: 16 });  // call as the user reads; saves are debounced
 *     savePositionNow();                               // e.g. on pagehide
 */
import { settingsStore, updateSettings } from '../../data/settings';
import { parsePosition } from '../../data/settingsModel';
import type { ReadingPosition } from '../../data/schema';
import { createStore, useStore } from './createStore';

const KEY = 'word.position';
const SAVE_DELAY_MS = 2000;

export const DEFAULT_POSITION: ReadingPosition = { book: 1, chapter: 1, verse: 1, scrollOffset: 0, updatedAt: 0 };

function readLocal(): ReadingPosition {
  try {
    return parsePosition(JSON.parse(localStorage.getItem(KEY) ?? 'null')) ?? DEFAULT_POSITION;
  } catch {
    return DEFAULT_POSITION;
  }
}

export const positionStore = createStore<{ position: ReadingPosition }>({ position: readLocal() });

let timer: ReturnType<typeof setTimeout> | null = null;

function persist() {
  timer = null;
  const { position } = positionStore.get();
  try {
    localStorage.setItem(KEY, JSON.stringify(position));
  } catch {
    /* ignore */
  }
  if (position.updatedAt > 0) void updateSettings({ readerPosition: position }).catch(() => undefined);
}

/** Records the current location. Fields not given keep their value; `verse`/`scrollOffset` reset when the chapter changes. */
export function setPosition(p: Partial<Omit<ReadingPosition, 'updatedAt'>>): void {
  const cur = positionStore.get().position;
  const moved = (p.book !== undefined && p.book !== cur.book) || (p.chapter !== undefined && p.chapter !== cur.chapter);
  const next: ReadingPosition = {
    book: p.book ?? cur.book,
    chapter: p.chapter ?? cur.chapter,
    verse: p.verse ?? (moved ? 1 : cur.verse),
    scrollOffset: p.scrollOffset ?? (moved ? 0 : cur.scrollOffset),
    updatedAt: Date.now(),
  };
  positionStore.set({ position: next });
  if (timer) clearTimeout(timer);
  timer = setTimeout(persist, SAVE_DELAY_MS);
}

/** Flush a pending save (call on `pagehide` / when leaving the reader). */
export function savePositionNow(): void {
  if (timer) {
    clearTimeout(timer);
    persist();
  }
}

/** Adopt the position stored in settings when it is newer than ours (another device read further). */
export function adoptRemotePosition(remote: ReadingPosition | undefined): void {
  if (remote && remote.updatedAt > positionStore.get().position.updatedAt) {
    positionStore.set({ position: remote });
    try {
      localStorage.setItem(KEY, JSON.stringify(remote));
    } catch {
      /* ignore */
    }
  }
}

/** Wires the store to the settings document: call once from the app shell. Returns a disposer. */
export function startPositionSync(): () => void {
  adoptRemotePosition(settingsStore.get().settings.readerPosition);
  const unsub = settingsStore.subscribe(() => adoptRemotePosition(settingsStore.get().settings.readerPosition));
  const onHide = () => savePositionNow();
  window.addEventListener('pagehide', onHide);
  return () => {
    unsub();
    window.removeEventListener('pagehide', onHide);
  };
}

export function usePosition(): ReadingPosition {
  return useStore(positionStore, (s) => s.position);
}
