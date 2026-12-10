import { Navigate, Route, Routes, useMatch } from 'react-router';
import { EmptyState } from '../../ui';
import { useIsLarge } from '../../lib/layout';
import { NoteEditor } from './NoteEditor';
import { NotesList } from './NotesList';
import s from './notes.module.css';

/**
 * Notes, mounted at `/notes/*`:
 *   index                    list with search, filters, tags, timeline and export
 *   new?kind=&anchorStart=&anchorEnd=&day=&planId=&planDay=   a new note (stored once it has content)
 *   :id                      open and edit a note (the reader links here after creating a verse note)
 *
 * On large screens (>= 1100px) the list and the open note sit side by side: the same routes, the list stays mounted on
 * the left and the editor (or an empty state) fills the right. On narrower screens each route is a full page.
 */
export default function NotesRoutes() {
  const large = useIsLarge();
  const open = useMatch('/notes/:id');
  if (!large) {
    return (
      <Routes>
        <Route index element={<NotesList />} />
        <Route path="new" element={<NoteEditor />} />
        <Route path=":id" element={<NoteEditor />} />
        <Route path="*" element={<Navigate to="/notes" replace />} />
      </Routes>
    );
  }
  const selected = open?.params.id && open.params.id !== 'new' ? open.params.id : undefined;
  return (
    <div className={s.split} data-testid="notes-split">
      <aside className={s.splitList} aria-label="All notes">
        <NotesList selectedId={selected} />
      </aside>
      <section className={s.splitDetail} aria-label="Open note">
        <Routes>
          <Route index element={<EmptyState icon="notes" title="Select a note" description="Pick a note on the left, or start a new one." />} />
          <Route path="new" element={<NoteEditor />} />
          <Route path=":id" element={<NoteEditor />} />
          <Route path="*" element={<Navigate to="/notes" replace />} />
        </Routes>
      </section>
    </div>
  );
}
