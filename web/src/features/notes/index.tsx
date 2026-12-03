import { Navigate, Route, Routes } from 'react-router';
import { NoteEditor } from './NoteEditor';
import { NotesList } from './NotesList';

/**
 * Notes, mounted at `/notes/*`:
 *   index                    list with search, filters, tags, timeline and export
 *   new?kind=&anchorStart=&anchorEnd=&day=&planId=&planDay=   a new note (stored once it has content)
 *   :id                      open and edit a note (the reader links here after creating a verse note)
 */
export default function NotesRoutes() {
  return (
    <Routes>
      <Route index element={<NotesList />} />
      <Route path="new" element={<NoteEditor />} />
      <Route path=":id" element={<NoteEditor />} />
      <Route path="*" element={<Navigate to="/notes" replace />} />
    </Routes>
  );
}
