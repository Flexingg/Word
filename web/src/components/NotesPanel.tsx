import { useEffect, useState } from 'react';
import { createNote, deleteNote, subscribeNotes, updateNote, type NotesSnapshot } from '../data/notes';
import type { NoteInput } from '../data/noteModel';
import { NoteForm } from './NoteForm';
import { SyncBadge } from './SyncBadge';

/** P1 proof of the Firestore round trip: live list, create, edit, tombstone delete. */
export function NotesPanel({ uid }: { uid: string }) {
  const [snap, setSnap] = useState<NotesSnapshot | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [editing, setEditing] = useState<string | null>(null);

  useEffect(() => {
    setSnap(null);
    return subscribeNotes(uid, setSnap, (e) => setError(`Could not load notes (${e.code}).`));
  }, [uid]);

  function report(p: Promise<void>) {
    p.catch((e: unknown) => setError(`Save failed: ${e instanceof Error ? e.message : String(e)}`));
  }

  function add(input: NoteInput) {
    setError(null);
    report(createNote(uid, input).done);
  }

  return (
    <section className="panel" aria-labelledby="notes-h">
      <div className="panel__head">
        <h2 id="notes-h">Notes</h2>
        {snap && <SyncBadge fromCache={snap.fromCache} hasPendingWrites={snap.hasPendingWrites} />}
      </div>
      <NoteForm onSubmit={add} />
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {snap && snap.notes.length === 0 && <p className="muted">No notes yet.</p>}
      <ul className="notes" data-testid="notes-list">
        {snap?.notes.map((n) => (
          <li key={n.id} className="note" data-testid="note">
            {editing === n.id ? (
              <NoteForm
                initial={n}
                onCancel={() => setEditing(null)}
                onSubmit={(input) => {
                  setEditing(null);
                  report(updateNote(uid, n.id, input));
                }}
              />
            ) : (
              <>
                <h3 className="note__title">{n.title || 'Untitled'}</h3>
                {n.bodyMd && <p className="note__body">{n.bodyMd}</p>}
                {n.tags.length > 0 && (
                  <p className="note__tags">
                    {n.tags.map((t) => (
                      <span key={t} className="tag">
                        {t}
                      </span>
                    ))}
                  </p>
                )}
                <div className="row">
                  <span className="muted small">
                    {n.updated.toLocaleString()}
                    {n.pending ? ' · pending' : ''}
                  </span>
                  <span className="spacer" />
                  <button type="button" className="btn btn--ghost" onClick={() => setEditing(n.id)}>
                    Edit
                  </button>
                  <button type="button" className="btn btn--danger" onClick={() => report(deleteNote(uid, n.id))}>
                    Delete
                  </button>
                </div>
              </>
            )}
          </li>
        ))}
      </ul>
    </section>
  );
}
