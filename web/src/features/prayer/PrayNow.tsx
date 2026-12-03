import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { Button, EmptyState, PageHeader, Spinner } from '../../ui';
import { ALL, prayNowQueue, type Prayer } from '../../lib/prayer/model';
import { PassageCard } from './PassageText';
import { usePrayerActions, usePrayerData } from './data';
import s from './prayer.module.css';

/** Steps through today's prayers card by card. The queue is fixed when the flow starts so prayed cards do not vanish. */
export function PrayNow() {
  const { index, loading } = usePrayerData();
  if (loading) return <Spinner />;
  return <Flow index={index} />;
}

function Flow({ index }: { index: ReturnType<typeof usePrayerData>['index'] }) {
  const actions = usePrayerActions(index);
  const [again, setAgain] = useState(false);
  const ids = useMemo(() => prayNowQueue(index, Date.now(), again, ALL).map((p) => p.id), [again]); // eslint-disable-line react-hooks/exhaustive-deps
  const [pos, setPos] = useState(0);
  const [prayedCount, setPrayedCount] = useState(0);
  const byId = new Map(index.all.map((p) => [p.id, p]));
  const card: Prayer | undefined = byId.get(ids[pos] ?? '');
  const total = ids.length;

  if (total === 0 || pos >= total) {
    return (
      <div className={s.page}>
        <PageHeader title="Pray now" />
        <EmptyState
          icon="prayer"
          title={total === 0 ? 'Nothing left to pray for today' : 'Amen'}
          description={total === 0 ? 'Every active prayer has been prayed today.' : `You prayed through ${prayedCount} of ${total} ${total === 1 ? 'prayer' : 'prayers'}.`}
          action={
            <div className={s.actions}>
              <Button to="/prayer">Back to prayers</Button>
              <Button variant="tonal" onClick={() => { setAgain(true); setPos(0); setPrayedCount(0); }}>Pray through again</Button>
            </div>
          }
        />
      </div>
    );
  }
  if (!card) {
    // The prayer was deleted or answered elsewhere: skip it.
    return <Button onClick={() => setPos(pos + 1)}>Next</Button>;
  }
  const who = index.forOf(card);
  return (
    <div className={s.page}>
      <PageHeader title="Pray now" subtitle={`${pos + 1} of ${total}`} actions={<Button variant="ghost" size="sm" to="/prayer">Close</Button>} />
      <div className={s.progress} role="progressbar" aria-valuemin={0} aria-valuemax={total} aria-valuenow={pos} aria-label="Progress">
        <span style={{ width: `${(pos / total) * 100}%` }} />
      </div>
      <article className={s.nowCard} data-testid="pray-now-card" aria-live="polite">
        {who.kind !== 'me' && <span className={s.who}>{index.whoName(card)}</span>}
        <h2 className={s.nowTitle}>{card.title}</h2>
        {card.details && <p className={s.nowDetails}>{card.details}</p>}
        {card.verses.map((v) => (
          <PassageCard key={`${v.start}-${v.end}`} passage={v} />
        ))}
        <p className={s.muted}>
          {card.prayedCount > 0 ? `Prayed ${card.prayedCount} ${card.prayedCount === 1 ? 'time' : 'times'} so far` : 'Not prayed yet'}
          {' · '}
          <Link to={`/prayer/${card.id}`}>Open</Link>
        </p>
      </article>
      <div className={s.nowActions}>
        <Button variant="ghost" onClick={() => setPos(pos - 1)} disabled={pos === 0}>Back</Button>
        <Button variant="tonal" onClick={() => setPos(pos + 1)}>Skip</Button>
        <Button
          icon="check"
          onClick={() => {
            void actions.prayed(card);
            setPrayedCount((c) => c + 1);
            setPos(pos + 1);
          }}
        >
          Prayed
        </Button>
      </div>
    </div>
  );
}
