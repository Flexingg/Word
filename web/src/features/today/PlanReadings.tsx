import { Link } from 'react-router';
import { Button, Card, Icon } from '../../ui';
import { books, readPath } from '../../lib/bible';
import { chapterKey, dayChapters } from '../../lib/plans/model';
import { nextUndone, readingComplete, type TodayPlanReading } from '../../lib/plans/subscribed';
import { player } from '../../lib/stores';
import s from './today.module.css';

function Reading({ r }: { r: TodayPlanReading }) {
  const complete = readingComplete(r);
  const chapters = dayChapters(r.day);
  const next = nextUndone(r) ?? chapters[0];
  return (
    <div className={s.planRow} data-testid="plan-reading" data-complete={complete}>
      <div className={s.planHead}>
        <Link to={`/plans/${encodeURIComponent(r.sub.plan.id)}`} className={s.planName}>
          {r.sub.plan.name}
        </Link>
        <span className={s.muted}>
          Day {r.day.day}
          {complete ? ' · done' : ''}
        </span>
      </div>
      <ul className={s.chips}>
        {chapters.map((c) => {
          const done = complete || r.doneChapters.has(chapterKey(c));
          return (
            <li key={chapterKey(c)}>
              <Link to={readPath(c)} className={`${s.chapterChip} ${done ? s.chipDone : ''}`} data-done={done}>
                {done && <Icon name="check" size={16} />}
                <span>
                  {books.name(c.book)} {c.chapter}
                </span>
                <span className="sr-only">{done ? ' (done)' : ''}</span>
              </Link>
            </li>
          );
        })}
      </ul>
      {chapters.length > 0 && (
        <div className={s.row}>
          {next && !complete && (
            <Button size="sm" icon="read" to={readPath(next)}>
              Read
            </Button>
          )}
          <Button
            size="sm"
            variant="tonal"
            icon="listen"
            onClick={() => {
              const [first, ...rest] = chapters;
              if (!first) return;
              player.play(first);
              player.setQueue(rest);
            }}
          >
            Listen to all
          </Button>
        </div>
      )}
    </div>
  );
}

export function PlanReadings({ readings, hasSubscriptions }: { readings: TodayPlanReading[]; hasSubscriptions: boolean }) {
  return (
    <Card variant="surface" className={s.block} aria-label="Today's plan readings" data-testid="plan-readings">
      <h3 className={s.tileTitle}>Today's plan readings</h3>
      {readings.length > 0 ? (
        readings.map((r) => <Reading key={r.sub.plan.id} r={r} />)
      ) : (
        <>
          <p className={s.muted}>
            {hasSubscriptions ? 'Nothing is scheduled for today. Enjoy the rest.' : 'Follow a reading plan and each day’s readings will show up here.'}
          </p>
          <div className={s.row}>
            <Button size="sm" variant="tonal" icon="plans" to="/plans">
              {hasSubscriptions ? 'Open plans' : 'Browse plans'}
            </Button>
          </div>
        </>
      )}
    </Card>
  );
}
