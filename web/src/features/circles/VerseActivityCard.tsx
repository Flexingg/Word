import { Link } from 'react-router';
import { decodeVerseId, readPath } from '../../lib/bible';
import { rangeLabel } from '../../lib/circles/extras';
import type { Activity } from '../../lib/circles/model';
import { Card } from '../../ui';
import { Passage } from './Passage';
import s from './circles.module.css';

/** A shared verse (S6) as a card: who shared it, the passage and their comment. */
export function VerseActivityCard({ a }: { a: Activity }) {
  if (!a.verse) return null;
  const first = decodeVerseId(a.verse.start);
  return (
    <Card variant="surface" className={s.verseCard} data-testid="verse-card">
      <span className={s.small}>{a.name} shared</span>
      <Passage range={a.verse} max={8} />
      {a.verse.comment && <p className={s.prayerText}>{a.verse.comment}</p>}
      <Link to={readPath({ book: first.book, chapter: first.chapter, verse: first.verse })} className={s.small} aria-label={`Open ${rangeLabel(a.verse)} in the reader`}>
        Open in the reader
      </Link>
    </Card>
  );
}
