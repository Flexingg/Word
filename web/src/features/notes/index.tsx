import { useState } from 'react';
import { PageHeader, SyncBadge } from '../../ui';
import { useAuth } from '../../auth/AuthContext';
import { createNote, deleteNote, updateNote, useNotes } from '../../data';
import type { NoteInput } from '../../data/noteModel';
import { NoteForm } from './NoteForm';
import s from './notes.module.css';

/**
 * Notes. This is the P1 notes panel ported onto the generic data layer (live list, create, edit, tombstone delete,
 * offline/pending indicator). The notes feature agent replaces it with the Markdown editor, filters and anchors.
 */
export default function NotesPage() {
  const { user } = useAuth();
  const uid = user!.uid;
  const { notes, loading, fromCache, hasPendingWrites } = useNotes();
  const [error, setError] = useState<string | null>(null);
  const [editing, setEditing] = useState<string | null>(null);

  function report(p: Promise<void>) {
    p.catch((e: unknown) => setError(`Save failed: ${e instanceof Error ? e.message : String(e)}`));
  }

  function add(input: NoteInput) {
    setError(null);
    report(createNote(uid, input).done);
  }

  return (
    <>
      <PageHeader title="Notes" subtitle="Markdown, tied to the verses you love" actions={!loading && <SyncBadge fromCache={fromCache} hasPendingWrites={hasPendingWrites} />} />
      <section className={s.panel} aria-label="Notes">
        <NoteForm onSubmit={add} />
        {error && (
          <p className={s.error} role="alert">
            {error}
          </p>
        )}
        {!loading && notes.length === 0 && <p className={s.muted}>No notes yet.</p>}
        <ul className={s.notes} data-testid="notes-list">
          {notes.map((n) => (
            <li key={n.id} className={s.note} data-testid="note">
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
                  <h3 className={s.noteTitle}>{n.title || 'Untitled'}</h3>
                  {n.bodyMd && <p className={s.noteBody}>{n.bodyMd}</p>}
                  {n.tags.length > 0 && (
                    <p className={s.tags}>
                      {n.tags.map((t) => (
                        <span key={t} className={s.tag}>
                          {t}
                        </span>
                      ))}
                    </p>
                  )}
                  <div className={s.row}>
                    <span className={s.muted}>
                      {n.updated.toLocaleString()}
                      {n.pending ? ' · pending' : ''}
                    </span>
                    <span className={s.spacer} />
                    <button type="button" className={s.linkBtn} onClick={() => setEditing(n.id)}>
                      Edit
                    </button>
                    <button type="button" className={`${s.linkBtn} ${s.danger}`} onClick={() => report(deleteNote(uid, n.id))}>
                      Delete
                    </button>
                  </div>
                </>
              )}
            </li>
          ))}
        </ul>
      </section>
    </>
  );
}
