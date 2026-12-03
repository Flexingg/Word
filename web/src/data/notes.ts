import {
  collection,
  doc,
  onSnapshot,
  orderBy,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  type FirestoreDataConverter,
  type FirestoreError,
  type QueryDocumentSnapshot,
  type SnapshotOptions,
} from 'firebase/firestore';
import { db } from '../firebase';
import { noteCreateFields, parseNote, visibleNotes, type Note, type NoteInput } from './noteModel';

const estimate: SnapshotOptions = { serverTimestamps: 'estimate' };

function notesCol(uid: string) {
  return collection(db, 'users', uid, 'apps', 'word', 'notes');
}

/** Typed converter: reads go through the pure `parseNote`; writes are built explicitly below. */
const noteConverter: FirestoreDataConverter<Note | null> = {
  toFirestore(): never {
    throw new Error('Notes are written through createNote/updateNote/deleteNote.');
  },
  fromFirestore(snap: QueryDocumentSnapshot, options?: SnapshotOptions): Note | null {
    return parseNote(snap.id, snap.data(options), snap.metadata.hasPendingWrites);
  },
};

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
  const q = query(notesCol(uid), orderBy('updated', 'desc')).withConverter(noteConverter);
  return onSnapshot(
    q,
    { includeMetadataChanges: true },
    (snap) => {
      const all = snap.docs
        .map((d) => d.data(estimate))
        .filter((n): n is Note => n !== null);
      onData({
        notes: visibleNotes(all),
        fromCache: snap.metadata.fromCache,
        hasPendingWrites: snap.metadata.hasPendingWrites,
      });
    },
    onError,
  );
}

/** Creates a note. Resolves with the id immediately-ish; the server ack may come later offline. */
export function createNote(uid: string, input: NoteInput): { id: string; done: Promise<void> } {
  const id = crypto.randomUUID();
  const done = setDoc(doc(notesCol(uid), id), {
    ...noteCreateFields(input),
    created: serverTimestamp(),
    updated: serverTimestamp(),
    deleted: false,
  });
  return { id, done };
}

export function updateNote(uid: string, id: string, input: NoteInput): Promise<void> {
  const f = noteCreateFields(input);
  return updateDoc(doc(notesCol(uid), id), {
    title: f.title,
    bodyMd: f.bodyMd,
    tags: f.tags,
    updated: serverTimestamp(),
  });
}

/** Tombstone delete: never removes the document. */
export function deleteNote(uid: string, id: string): Promise<void> {
  return updateDoc(doc(notesCol(uid), id), { deleted: true, updated: serverTimestamp() });
}
