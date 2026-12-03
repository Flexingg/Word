/**
 * Settings live in the `users/{uid}/apps/word` document itself (nested maps, merged on write).
 *
 *     const { settings, update } = useSettings();
 *     update({ reader: { fontSize: 22 } });          // optimistic locally, merged into Firestore
 *
 * `parseSettings` is pure: unknown or out-of-range values fall back to `DEFAULT_SETTINGS`.
 */
import { doc, onSnapshot, setDoc, type FirestoreError } from 'firebase/firestore';
import { db } from '../firebase';
import { createStore, useStore } from '../lib/stores/createStore';
import { mergeSettings, parseSettings, stripUndefined } from './settingsModel';
import type { DeepPartial, WordSettings } from './schema';

export { mergeSettings, parsePosition, parseSettings, stripUndefined } from './settingsModel';

// ---- store ------------------------------------------------------------------------------------------------------------

interface SettingsState {
  settings: WordSettings;
  /** The settings document has been read (or confirmed absent) at least once. */
  loaded: boolean;
  uid: string | null;
}

const THEME_KEY = 'word.theme';

function readLocal<T>(key: string): T | undefined {
  try {
    const s = localStorage.getItem(key);
    return s ? (JSON.parse(s) as T) : undefined;
  } catch {
    return undefined;
  }
}

function writeLocal(key: string, value: unknown) {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    /* private mode / quota */
  }
}

function initialSettings(): WordSettings {
  const theme = readLocal<string>(THEME_KEY);
  return parseSettings({ appearance: { theme } });
}

export const settingsStore = createStore<SettingsState>({ settings: initialSettings(), loaded: false, uid: null });

/** Starts the live settings subscription for a user (called by the app shell). Returns the unsubscribe function. */
export function startSettingsSync(uid: string, onError?: (e: FirestoreError) => void): () => void {
  const cacheKey = `word.settings.${uid}`;
  const cached = readLocal<unknown>(cacheKey);
  settingsStore.set({
    uid,
    loaded: false,
    settings: cached ? parseSettings(cached) : { ...settingsStore.get().settings },
  });
  const unsub = onSnapshot(
    doc(db, 'users', uid, 'apps', 'word'),
    { includeMetadataChanges: true },
    (snap) => {
      const raw = snap.exists() ? snap.data() : {};
      const settings = parseSettings(raw);
      settingsStore.set({ settings, loaded: true });
      writeLocal(cacheKey, settings);
      writeLocal(THEME_KEY, settings.appearance.theme);
    },
    onError,
  );
  return () => {
    unsub();
    settingsStore.set({ uid: null, loaded: false });
  };
}

/** Optimistically applies a patch to the store and merges it into the settings document. */
export function updateSettings(patch: DeepPartial<WordSettings>): Promise<void> {
  const { settings, uid } = settingsStore.get();
  const next = mergeSettings(settings, patch);
  settingsStore.set({ settings: next });
  if (patch.appearance?.theme) writeLocal(THEME_KEY, patch.appearance.theme);
  if (!uid) return Promise.resolve();
  writeLocal(`word.settings.${uid}`, next);
  return setDoc(doc(db, 'users', uid, 'apps', 'word'), stripUndefined(patch), { merge: true });
}

export interface UseSettings {
  settings: WordSettings;
  loaded: boolean;
  update: typeof updateSettings;
}

/** Current settings (defaults until loaded) and an `update(patch)` that merges deeply. */
export function useSettings(): UseSettings {
  const settings = useStore(settingsStore, (s) => s.settings);
  const loaded = useStore(settingsStore, (s) => s.loaded);
  return { settings, loaded, update: updateSettings };
}

/** Select one slice: `const reader = useSetting((s) => s.reader)`. */
export function useSetting<T>(select: (s: WordSettings) => T): T {
  return useStore(settingsStore, (s) => select(s.settings));
}
