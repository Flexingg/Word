import { useNotes } from '../../data';
import { Card, Icon } from '../../ui';
import s from './today.module.css';

/** A one-line preview of a markdown note body (headings, emphasis and link syntax removed). */
export function notePreview(body: string, max = 140): string {
  const t = body
    .replace(/```[\s\S]*?```/g, ' ')
    .replace(/!?\[\[([^\]|]*\|)?([^\]]*)\]\]/g, '$2')
    .replace(/!?\[([^\]]*)\]\([^)]*\)/g, '$1')
    .replace(/^[#>\-*+\d.\s]+/gm, '')
    .replace(/[*_`~]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
  return t.length > max ? `${t.slice(0, max - 1).trimEnd()}…` : t;
}

/** Today's general note: a prompt to write, or a glance at what is already there (Android `DayNoteCard`). */
export function DayNoteCard({ date }: { date: string }) {
  const { notes, loading } = useNotes();
  const note = notes.find((n) => n.kind === 'day' && n.day === date);
  const preview = note ? notePreview(note.bodyMd) : '';
  const text = !note ? 'What stood out today? A thought, a prayer, something you are thankful for.' : preview || note.title || 'Open today’s note';
  return (
    <Card variant="surface" to={note ? `/notes/${note.id}` : `/notes/new?kind=day&day=${date}`} aria-label={note ? 'Open today’s note' : 'Write today’s note'} data-testid="day-note-card" data-state={loading ? 'loading' : note ? 'written' : 'empty'}>
      <span className={s.noteRow}>
        <Icon name="notes" size={26} className={s.noteIcon} />
        <span className={s.noteText}>
          <strong>Today's note</strong>
          <span className={s.muted}>{text}</span>
        </span>
        <Icon name="chevron-right" size={20} />
      </span>
    </Card>
  );
}
