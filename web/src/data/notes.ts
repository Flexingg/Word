import { useMemo } from 'react';
import type { FirestoreError } from 'firebase/firestore';
import { patch, put, remove, subscribe } from './collection';
import { useCollection } from './hooks';
import { noteCreateFields, visibleNotes, type Note, type NoteInput } from './noteModel';

/** Notes on top of the generic layer (`collection.ts`). Prefer `useNotes()` in components. */

export interface NotesSnapshot {
  notes: Note[];
  /** Served from the local cache (typically offline). */
  fromCache: boolean;
  /** Local writes not yet acknowledged by the server. */
  hasPendingWrites: boolean;
}

/**
 * Live list of the user's notes, newest first. Tombstones are filtered client side so no composite
 * index is needed (`where deleted == false` + `orderBy updated` would require one).
 */
export function subscribeNotes(
  uid: string,
  onData: (s: NotesSnapshot) => void,
  onError: (e: FirestoreError) => void,
): () => void {
  return subscribe(
    uid,
    'notes',
    (s) => onData({ notes: visibleNotes(s.docs), fromCache: s.fromCache, hasPendingWrites: s.hasPendingWrites }),
    { orderBy: ['updated', 'desc'] },
    onError,
  );
}

/** Creates a note. Resolves with the id immediately-ish; the server ack may come later offline. */
export function createNote(uid: string, input: NoteInput): { id: string; done: Promise<void> } {
  return put(uid, 'notes', noteCreateFields(input));
}

export function updateNote(uid: string, id: string, input: NoteInput): Promise<void> {
  const f = noteCreateFields(input);
  return patch(uid, 'notes', id, { title: f.title, bodyMd: f.bodyMd, tags: f.tags });
}

/** Tombstone delete: never removes the document. */
export function deleteNote(uid: string, id: string): Promise<void> {
  return remove(uid, 'notes', id);
}

/** React hook: the user's live notes (newest first) plus sync state. */
export function useNotes() {
  const { docs, loading, error, fromCache, hasPendingWrites } = useCollection('notes', { orderBy: ['updated', 'desc'] });
  const notes = useMemo(() => visibleNotes(docs), [docs]);
  return { notes, loading, error, fromCache, hasPendingWrites };
}
