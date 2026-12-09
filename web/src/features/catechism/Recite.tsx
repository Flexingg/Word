import { useEffect, useMemo, useRef, useState } from 'react';
import { useParams } from 'react-router';
import { useUid } from '../../data';
import { gradeCard } from '../../lib/catechism/cards';
import { HARD } from '../../lib/catechism/fsrs';
import { cardFront, sortedItems, type CatechismItem } from '../../lib/catechism/model';
import { Button, Card, EmptyState, IconButton, PageHeader, Spinner } from '../../ui';
import { AnswerView } from './AnswerView';
import { useCards, useCatechism } from './hooks';
import { cardsByItem, saveReview } from './ops';
import s from './catechism.module.css';

/**
 * /catechism/:id/recite: the family drill. Q1, Q2... in order; reveal the answer and mark yourself right or wrong.
 * A miss is a "Hard" rating on the item's memory card (when it has one); a right answer changes nothing.
 */
export default function Recite() {
  const { id } = useParams();
  const uid = useUid();
  const { cat, loading } = useCatechism(id);
  const cards = useCards();
  const items = useMemo(() => sortedItems(cat?.items ?? []), [cat?.items]);
  // The order and the item set are fixed when the drill starts, so edits made during it do not shuffle the page.
  const [run, setRun] = useState<{ items: CatechismItem[]; at: number; right: number; missed: CatechismItem[]; shown: boolean } | null>(null);
  const started = useRef(false);

  useEffect(() => {
    if (!started.current && cat && items.length > 0) {
      started.current = true;
      setRun({ items, at: 0, right: 0, missed: [], shown: false });
    }
  }, [cat, items]);

  if (loading || (cat && items.length > 0 && !run)) {
    return (
      <div className={s.center}>
        <Spinner />
      </div>
    );
  }
  if (!cat || items.length === 0 || !run) {
    return <EmptyState icon="read" title="Nothing to recite" description="Add some questions first." action={<Button to={cat ? `/catechism/${cat.id}` : '/catechism'}>Back</Button>} />;
  }

  const total = run.items.length;
  const done = run.at >= total;
  const item = run.items[run.at];

  const mark = (right: boolean) => {
    if (!item) return;
    if (!right) {
      const card = cardsByItem(cards.docs, cat.id).get(item.id);
      if (card) saveReview(uid, card.id, gradeCard(card, HARD, Date.now()));
    }
    setRun({ ...run, at: run.at + 1, shown: false, right: run.right + (right ? 1 : 0), missed: right ? run.missed : [...run.missed, item] });
  };

  return (
    <div className={s.page}>
      <PageHeader title="Recite" subtitle={cat.title} actions={<IconButton icon="close" label="Stop reciting" to={`/catechism/${cat.id}`} />} />
      <div className={s.progressBar} role="progressbar" aria-label="Progress" aria-valuemin={0} aria-valuemax={total} aria-valuenow={Math.min(run.at, total)}>
        <div className={s.progressFill} style={{ width: `${(Math.min(run.at, total) / total) * 100}%` }} />
      </div>
      {done || !item ? (
        <Card variant="gold" className={s.summary} data-testid="recite-summary">
          <h2 className={s.sectionTitle}>
            {run.right} of {total} right
          </h2>
          {run.missed.length > 0 ? (
            <>
              <p className={s.muted}>To work on:</p>
              <ul className={s.list}>
                {run.missed.map((m) => (
                  <li key={m.id}>{cardFront(m)}</li>
                ))}
              </ul>
              <p className={s.hint}>Misses were counted as Hard on their memory cards.</p>
            </>
          ) : (
            <p className={s.muted}>Perfect. Well done.</p>
          )}
          <div className={s.actions}>
            <Button onClick={() => setRun({ items, at: 0, right: 0, missed: [], shown: false })}>Again</Button>
            <Button variant="tonal" to={`/catechism/${cat.id}`}>
              Done
            </Button>
          </div>
        </Card>
      ) : (
        <div className={s.stage}>
          <p className={s.small}>
            {run.at + 1} of {total}
          </p>
          <h2 className={s.big} data-testid="recite-question">
            {cardFront(item)}
          </h2>
          {run.shown ? (
            <>
              <Card variant="surface" data-testid="recite-answer">
                <AnswerView md={item.a} />
              </Card>
              <div className={s.actions}>
                <Button icon="check" onClick={() => mark(true)} data-testid="recite-right">
                  Got it
                </Button>
                <Button variant="tonal" icon="close" onClick={() => mark(false)} data-testid="recite-wrong">
                  Missed it
                </Button>
              </div>
            </>
          ) : (
            <Button icon="eye" onClick={() => setRun({ ...run, shown: true })} data-testid="recite-reveal">
              Show answer
            </Button>
          )}
        </div>
      )}
    </div>
  );
}
