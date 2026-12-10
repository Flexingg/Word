import { Navigate, Route, Routes } from 'react-router';
import { EmptyState } from '../../ui';
import { useIsLarge } from '../../lib/layout';
import { PrayerEditor } from './PrayerEditor';
import { PrayerHome } from './PrayerHome';
import { PrayNow } from './PrayNow';
import s from './prayer.module.css';

/**
 * Prayer, mounted at `/prayer/*`:
 *   index           Praying / Answered / People with search, group filter and sections
 *   new?personId=&groupId=   a new prayer (stored once it has a title)
 *   :id             edit a prayer: for whom, scripture, prayed, answered, reminders
 *   now             "pray now": today's prayers, card by card
 *
 * On large screens (>= 1100px) the list stays on the left and the editor / pray-now card fill the right.
 */
export default function PrayerRoutes() {
  const large = useIsLarge();
  if (!large) {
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
  return (
    <div className={s.split} data-testid="prayer-split">
      <aside className={s.splitList} aria-label="All prayers">
        <PrayerHome />
      </aside>
      <section className={s.splitDetail} aria-label="Open prayer">
        <Routes>
          <Route index element={<EmptyState icon="prayer" title="Select a prayer" description="Pick a prayer on the left, add a new one, or start praying." />} />
          <Route path="new" element={<PrayerEditor />} />
          <Route path="now" element={<PrayNow />} />
          <Route path=":id" element={<PrayerEditor />} />
          <Route path="*" element={<Navigate to="/prayer" replace />} />
        </Routes>
      </section>
    </div>
  );
}
