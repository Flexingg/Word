import { Navigate, Route, Routes } from 'react-router';
import CircleHome from './CircleHome';
import CirclesList from './CirclesList';
import { PlansPage } from './Plans';
import { PrayersPage } from './Prayers';
import { JournalRedirect, SharedNotePage, SharedNotesPage } from './SharedNotes';
import { StudiesPage, StudyPage } from './Studies';

/** Circles: /circles (list), /circles/:cid (home), /circles/:cid/prayers. The join link /j/:cid/:token is JoinPage. */
export default function Circles() {
  return (
    <Routes>
      <Route index element={<CirclesList />} />
      <Route path=":cid" element={<CircleHome />} />
      <Route path=":cid/prayers" element={<PrayersPage />} />
      <Route path=":cid/notes" element={<SharedNotesPage />} />
      <Route path=":cid/notes/:nid" element={<SharedNotePage />} />
      <Route path=":cid/journal" element={<JournalRedirect />} />
      <Route path=":cid/studies" element={<StudiesPage />} />
      <Route path=":cid/studies/:sid" element={<StudyPage />} />
      <Route path=":cid/plans" element={<PlansPage />} />
      <Route path="*" element={<Navigate to="/circles" replace />} />
    </Routes>
  );
}
