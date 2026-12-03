import { useAuth } from '../../auth/AuthContext';
import { books, formatPassage, readPath } from '../../lib/bible';
import { usePosition } from '../../lib/stores';
import { Button, Card, Chip, Icon, PageHeader } from '../../ui';
import s from './today.module.css';

function greeting(d = new Date()): string {
  const h = d.getHours();
  return h < 5 ? 'Peace to you' : h < 12 ? 'Good morning' : h < 18 ? 'Good afternoon' : 'Good evening';
}

/**
 * Today: the habit engine (continue card, daily goal ring, streak, verse of the day, today's plan readings).
 * Owned by the today feature agent; this placeholder shows the intended layout.
 */
export default function TodayPage() {
  const { user } = useAuth();
  const pos = usePosition();
  const first = (user?.displayName ?? '').split(' ')[0];
  const where = formatPassage(books.name(pos.book), pos.chapter);

  return (
    <>
      <PageHeader title={first ? `${greeting()}, ${first}` : greeting()} subtitle="A few quiet minutes in the Word" />

      <Card variant="tonal" padding="lg" className={s.hero}>
        <span className={s.heroEyebrow}>Continue</span>
        <h2 className={s.heroTitle}>{where}</h2>
        <p className={s.heroText}>Pick up exactly where you left off.</p>
        <div className={s.heroActions}>
          <Button to={readPath({ book: pos.book, chapter: pos.chapter, verse: pos.verse })} icon="read">
            Read
          </Button>
          <Button to="/listen" variant="tonal" icon="listen">
            Listen
          </Button>
        </div>
      </Card>

      <div className={s.grid}>
        <Card variant="surface" className={s.tile}>
          <span className={s.ring} aria-hidden="true" />
          <div>
            <h3 className={s.tileTitle}>Daily goal</h3>
            <p className={s.muted}>5 minutes</p>
          </div>
        </Card>
        <Card variant="gold" className={s.tile}>
          <Icon name="flame" size={36} />
          <div>
            <h3 className={s.tileTitle}>Streak</h3>
            <p className={s.mutedOn}>Starts with today</p>
          </div>
        </Card>
      </div>

      <Card variant="outline" className={s.block}>
        <h3 className={s.tileTitle}>Verse of the day</h3>
        <p className={`${s.verse} scripture`}>Your word is a lamp to my feet and a light to my path.</p>
        <p className={s.muted}>Psalm 119:105</p>
      </Card>

      <Card variant="surface" className={s.block}>
        <h3 className={s.tileTitle}>Today’s plan readings</h3>
        <div className={s.chips}>
          <Chip icon="plans">Genesis 1</Chip>
          <Chip icon="plans">Matthew 1</Chip>
        </div>
        <p className={s.muted}>Coming soon: subscribe to a plan and tick off each day.</p>
      </Card>
    </>
  );
}
