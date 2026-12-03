/** Firestore-backed `RecorderIO` for the signed-in user (uid from the settings store, set by the shell). */
import { put, subscribe } from '../../data/collection';
import { settingsStore, updateSettings } from '../../data/settings';
import type { ChapterProgressData } from '../../data/schema';
import { books } from '../bible';
import type { RecorderIO } from './recorder';

let progressUid: string | null = null;
let progressUnsub: (() => void) | null = null;
const progress = new Map<string, ChapterProgressData>();

/** Keeps a live copy of `chapterProgress` so a listen can bump the count without clobbering the read fields. */
function watchProgress(uid: string): void {
  if (progressUid === uid) return;
  progressUnsub?.();
  progress.clear();
  progressUid = uid;
  progressUnsub = subscribe(uid, 'chapterProgress', (snap) => {
    progress.clear();
    for (const d of snap.docs) progress.set(d.id, d);
  });
}

function logFailure(p: { done: Promise<void> }): void {
  p.done.catch(() => undefined);
}

export function createFirestoreIO(): RecorderIO {
  return {
    now: () => Date.now(),
    newId: () => crypto.randomUUID(),
    verseCount: (b, c) => books.verseCount(b, c),
    putSession(id, data) {
      const uid = settingsStore.get().uid;
      if (uid) logFailure(put(uid, 'sessions', data, id));
    },
    progressOf(id) {
      const uid = settingsStore.get().uid;
      if (uid) watchProgress(uid);
      return progress.get(id);
    },
    putProgress(id, data) {
      const uid = settingsStore.get().uid;
      if (!uid) return;
      watchProgress(uid);
      progress.set(id, data);
      logFailure(put(uid, 'chapterProgress', data, id));
    },
    markListenMode() {
      if (settingsStore.get().uid && settingsStore.get().settings.lastMode !== 'listen') void updateSettings({ lastMode: 'listen' }).catch(() => undefined);
    },
  };
}
