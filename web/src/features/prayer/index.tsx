import { Navigate, Route, Routes } from 'react-router';
import { PrayerEditor } from './PrayerEditor';
import { PrayerHome } from './PrayerHome';
import { PrayNow } from './PrayNow';

/**
 * Prayer, mounted at `/prayer/*`:
 *   index           Praying / Answered / People with search, group filter and sections
 *   new?personId=&groupId=   a new prayer (stored once it has a title)
 *   :id             edit a prayer: for whom, scripture, prayed, answered, reminders
 *   now             "pray now": today's prayers, card by card
 */
export default function PrayerRoutes() {
  return (
    <Routes>
      <Route index element={<PrayerHome />} />
      <Route path="new" element={<PrayerEditor />} />
      <Route path="now" element={<PrayNow />} />
      <Route path=":id" element={<PrayerEditor />} />
      <Route path="*" element={<Navigate to="/prayer" replace />} />
    </Routes>
  );
}
