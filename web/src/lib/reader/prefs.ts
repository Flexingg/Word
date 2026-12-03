/**
 * Reader preferences that have no field in the synced settings schema yet (paged mode, margins, keep-awake). They live
 * per device in localStorage. See the "Shared changes needed" note: these belong in `settings.reader`.
 */
import { createStore, useStore } from '../stores/createStore';

export type Margins = 'narrow' | 'normal' | 'wide';

export interface ReaderPrefs {
  /** One chapter at a time with swipe/buttons instead of continuous scrolling. */
  paged: boolean;
  margins: Margins;
  /** Keep the screen awake while reading (Wake Lock API). */
  keepAwake: boolean;
}

const KEY = 'word.reader.prefs';
export const DEFAULT_PREFS: ReaderPrefs = { paged: false, margins: 'normal', keepAwake: true };

export function parsePrefs(raw: unknown): ReaderPrefs {
  const r = typeof raw === 'object' && raw !== null ? (raw as Record<string, unknown>) : {};
  return {
    paged: typeof r.paged === 'boolean' ? r.paged : DEFAULT_PREFS.paged,
    margins: r.margins === 'narrow' || r.margins === 'wide' || r.margins === 'normal' ? r.margins : DEFAULT_PREFS.margins,
    keepAwake: typeof r.keepAwake === 'boolean' ? r.keepAwake : DEFAULT_PREFS.keepAwake,
  };
}

function load(): ReaderPrefs {
  try {
    return parsePrefs(JSON.parse(localStorage.getItem(KEY) ?? 'null'));
  } catch {
    return DEFAULT_PREFS;
  }
}

export const prefsStore = createStore<ReaderPrefs>(load());

export function setPrefs(patch: Partial<ReaderPrefs>): void {
  prefsStore.set(patch);
  try {
    localStorage.setItem(KEY, JSON.stringify(prefsStore.get()));
  } catch {
    /* ignore */
  }
}

export function usePrefs(): ReaderPrefs {
  return useStore(prefsStore, (s) => s);
}
