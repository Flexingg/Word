import { useEffect } from 'react';
import { useNavigate } from 'react-router';
import { useNotes } from '../../data';
import { browserZone, todayIn } from '../../lib/habit/dates';
import { Spinner } from '../../ui';

/** `/today-note` (the "Today's note" app shortcut): opens today's journal note, or starts it. */
export default function TodayNote() {
  const { notes, loading } = useNotes();
  const navigate = useNavigate();
  const day = todayIn(browserZone());
  const existing = notes.find((n) => n.kind === 'day' && n.day === day);
  useEffect(() => {
    if (loading) return;
    navigate(existing ? `/notes/${existing.id}` : `/notes/new?kind=day&day=${day}`, { replace: true });
  }, [loading, existing, day, navigate]);
  return (
    <div style={{ display: 'grid', placeItems: 'center', minHeight: '40dvh' }} role="status" aria-label="Opening today’s note">
      <Spinner size={32} />
    </div>
  );
}
