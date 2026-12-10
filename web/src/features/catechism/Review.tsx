import { useEffect, useMemo, useRef, useState } from 'react';
import { useSearchParams } from 'react-router';
import { useCollection, useUid } from '../../data';
import { decodeVerseId, formatReference } from '../../lib/bible';
import { rangeLabel } from '../../lib/circles/extras';
import { NEW_CARDS_PER_DAY, ReviewQueue, addToSummary, buildQueue, emptySummary, fsrs, gradeCard, isNewCard, newCardsStartedSince, scheduleOf, type SessionSummary } from '../../lib/catechism/cards';
import { render, stageLabel, type ClozePart, type Rating } from '../../lib/catechism/cloze';
import { formatInterval } from '../../lib/catechism/fsrs';
import { cardFront } from '../../lib/catechism/model';
import { answerCloze } from '../../lib/catechism/refs';
import { versesInRange } from '../../lib/notes/verses';
import { toast } from '../../lib/stores';
import { Button, Card, Chip, EmptyState, IconButton, PageHeader, Spinner } from '../../ui';
import { useCards, useCatechisms } from './hooks';
import { saveReview, type CardDoc } from './ops';
import s from './catechism.module.css';

const GRADES: { rating: Rating; label: string }[] = [
  { rating: 1, label: 'Again' },
  { rating: 2, label: 'Hard' },
  { rating: 3, label: 'Good' },
  { rating: 4, label: 'Easy' },
];

type Entry = CardDoc & { isNew: boolean };
const entryOf = (c: CardDoc): Entry => ({ ...c, isNew: isNewCard(c) });

const startOfDay = (now: number) => new Date(new Date(now).getFullYear(), new Date(now).getMonth(), new Date(now).getDate()).getTime();

interface Shown {
  front: string;
  cloze: ClozePart[];
}

/**
 * /catechism/review?c=<catechism id | verses>: the memory review (FSRS-6 with progressive cloze). Catechism cards are
 * reviewed together with verse cards; the filter limits a sitting to one catechism or to the verses. The scheduling and the
 * cloze are the Android ones (lib/catechism/fsrs.ts, cloze.ts), so a card continues on the other device.
 */
export default function Review() {
  const uid = useUid();
  const [params, setParams] = useSearchParams();
  const filter = params.get('c') ?? 'all';
  const cats = useCatechisms();
  const cards = useCards();
  const reviews = useCollection('memoryReviews', { orderBy: ['reviewedAt', 'desc'], limit: 300 });
  const [, bump] = useState(0);
  const session = useRef<{ queue: ReviewQueue<Entry>; summary: SessionSummary } | null>(null);
  const [revealed, setRevealed] = useState<Set<number>>(new Set());
  const [allRevealed, setAllRevealed] = useState(false);
  const [shown, setShown] = useState<Shown | null>(null);
  const [saving, setSaving] = useState(false);

  const pool = useMemo(
    () =>
      cards.docs.filter((c) => {
        if (filter === 'all') return true;
        if (filter === 'verses') return c.kind !== 'catechism';
        return c.kind === 'catechism' && c.catechismId === filter;
      }),
    [cards.docs, filter],
  );
  const now = Date.now();
  const allowance = Math.max(0, NEW_CARDS_PER_DAY - newCardsStartedSince(reviews.docs, startOfDay(now)));
  const waiting = useMemo(() => buildQueue(pool, now, allowance), [pool, now, allowance]);
  const filters = useMemo(() => {
    const withCards = cats.docs.filter((c) => cards.docs.some((k) => k.kind === 'catechism' && k.catechismId === c.id));
    return { withCards, hasVerses: cards.docs.some((c) => c.kind !== 'catechism') };
  }, [cats.docs, cards.docs]);

  const current = session.current?.queue.current;

  // Resolve what the current card shows (the answer text of an item, or a verse's text).
  useEffect(() => {
    setRevealed(new Set());
    setAllRevealed(false);
    setShown(null);
    if (!current) return;
    let live = true;
    if (current.kind === 'catechism') {
      const cat = cats.docs.find((c) => c.id === current.catechismId);
      const item = cat?.items.find((i) => i.id === current.itemId);
      if (!item) {
        // The item was deleted elsewhere: drop the card from this sitting.
        session.current?.queue.answered({ ...current, due: Number.MAX_SAFE_INTEGER }, now);
        bump((n) => n + 1);
        return;
      }
      setShown({ front: cardFront(item), cloze: answerCloze(item.a, current.clozeStage, current.id) });
    } else {
      const a = decodeVerseId(current.verseStart);
      void versesInRange(current.verseStart, current.verseEnd, 40).then((verses) => {
        if (!live) return;
        const text = verses.map(([, t]) => t).join(' ');
        setShown({ front: rangeLabel({ start: current.verseStart, end: current.verseEnd }) || formatReference({ book: a.book, chapter: a.chapter, verseStart: a.verse }), cloze: render(text, current.clozeStage, current.id) });
      });
    }
    return () => {
      live = false;
    };
    // `now` and the card lists are read fresh on purpose; only a different card restarts this.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [current?.id, current?.clozeStage]);

  const start = () => {
    session.current = { queue: new ReviewQueue(waiting.map(entryOf)), summary: emptySummary() };
    bump((n) => n + 1);
  };

  const grade = (rating: Rating) => {
    const sess = session.current;
    if (!sess || !current || saving) return;
    setSaving(true);
    const t = Date.now();
    try {
      const g = gradeCard(current, rating, t);
      saveReview(uid, current.id, g);
      sess.summary = addToSummary(sess.summary, rating, current.isNew);
      sess.queue.answered({ ...current, ...g.data, isNew: false }, t);
      bump((n) => n + 1);
    } catch (e) {
      toast(`Could not save the review: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setSaving(false);
    }
  };

  const setFilter = (v: string) => {
    session.current = null;
    setParams(v === 'all' ? {} : { c: v }, { replace: true });
  };

  const fromVerses = filter === 'verses';
  const header = (
    <PageHeader
      title="Memory review"
      subtitle={fromVerses ? 'Memory verses' : 'Catechism questions and verses'}
      actions={<IconButton icon="arrow-left" label={fromVerses ? 'Memory verses' : 'Catechisms'} to={fromVerses ? '/memory' : '/catechism'} />}
    />
  );
  const filterChips = (
    <div className={s.chips} role="group" aria-label="Review filter">
      <Chip selected={filter === 'all'} onClick={() => setFilter('all')}>
        All
      </Chip>
      {filters.withCards.map((c) => (
        <Chip key={c.id} selected={filter === c.id} onClick={() => setFilter(c.id)}>
          {c.title}
        </Chip>
      ))}
      {filters.hasVerses && (
        <Chip selected={filter === 'verses'} onClick={() => setFilter('verses')}>
          Verses
        </Chip>
      )}
    </div>
  );

  if (cats.loading || cards.loading) {
    return (
      <div className={s.page}>
        {header}
        <div className={s.center}>
          <Spinner />
        </div>
      </div>
    );
  }

  // ---- not started ----
  if (!session.current) {
    const nextDue = pool.filter((c) => !isNewCard(c)).reduce<number | null>((m, c) => (m === null || c.due < m ? c.due : m), null);
    return (
      <div className={s.page}>
        {header}
        {filterChips}
        {pool.length === 0 ? (
          <EmptyState icon="read" title="No cards yet" description="Open a catechism and tap Memorize all, or memorize a verse from an answer's reference." action={<Button to="/catechism">Catechisms</Button>} />
        ) : (
          <Card variant="surface" className={s.summary} data-testid="review-start">
            <h2 className={s.sectionTitle}>{waiting.length > 0 ? `${waiting.length} ${waiting.length === 1 ? 'card' : 'cards'} to review` : 'Nothing due right now'}</h2>
            {waiting.length === 0 && nextDue !== null && <p className={s.muted}>The next card is due in {formatInterval(nextDue - now)}.</p>}
            {waiting.length > 0 && (
              <Button icon="play" onClick={start} data-testid="review-begin">
                Start
              </Button>
            )}
          </Card>
        )}
      </div>
    );
  }

  // ---- finished ----
  if (!current) {
    const sum = session.current.summary;
    const recalled = sum.reviewed === 0 ? 0 : Math.round((1 - sum.byRating[1] / sum.reviewed) * 100);
    return (
      <div className={s.page}>
        {header}
        <Card variant="gold" className={s.summary} data-testid="review-summary">
          <h2 className={s.sectionTitle}>{sum.reviewed === 0 ? 'Nothing to review' : `Reviewed ${sum.reviewed} ${sum.reviewed === 1 ? 'card' : 'cards'}`}</h2>
          {sum.reviewed > 0 && (
            <p className={s.muted}>
              {recalled}% remembered · Again {sum.byRating[1]} · Hard {sum.byRating[2]} · Good {sum.byRating[3]} · Easy {sum.byRating[4]}
            </p>
          )}
          <Button
            variant="tonal"
            onClick={() => {
              session.current = null;
              bump((n) => n + 1);
            }}
          >
            Done
          </Button>
        </Card>
      </div>
    );
  }

  // ---- a card ----
  const sess = session.current;
  const preview = fsrs.preview(scheduleOf(current), Date.now());
  const hasBlanks = !!shown?.cloze.some((p) => p.hidden);
  const covered = (i: number) => !!shown && shown.cloze[i]!.hidden && !allRevealed && !revealed.has(i);
  const canGrade = !hasBlanks || allRevealed || (shown?.cloze.every((_, i) => !covered(i)) ?? false);
  return (
    <div className={s.page}>
      {header}
      <p className={s.small} aria-live="polite">
        {sess.queue.remaining} left · {stageLabel(current.clozeStage)}
      </p>
      {!shown ? (
        <div className={s.center}>
          <Spinner />
        </div>
      ) : (
        <div className={s.stage} data-testid="review-card">
          <h2 className={s.big} data-testid="review-front">
            {shown.front}
          </h2>
          <Card variant="surface">
            <div className={`${s.cloze} scripture`} data-testid="review-cloze">
              {shown.cloze.map((p, i) =>
                covered(i) ? (
                  <button key={i} type="button" className={s.blank} aria-label="Hidden word, tap to reveal" onClick={() => setRevealed((r) => new Set(r).add(i))}>
                    {p.hint}
                  </button>
                ) : p.hidden ? (
                  <span key={i} className={s.revealed}>
                    {p.text}
                  </span>
                ) : (
                  <span key={i}>{p.text}</span>
                ),
              )}
            </div>
          </Card>
          {canGrade ? (
            <div className={s.grades} role="group" aria-label="How well did you remember it?">
              {GRADES.map((g) => (
                <button key={g.rating} type="button" className={s.grade} disabled={saving} onClick={() => grade(g.rating)} data-testid={`grade-${g.label.toLowerCase()}`}>
                  {g.label}
                  <small>{formatInterval(preview[g.rating].due - Date.now())}</small>
                </button>
              ))}
            </div>
          ) : (
            <Button icon="eye" onClick={() => setAllRevealed(true)} data-testid="review-reveal">
              Show answer
            </Button>
          )}
        </div>
      )}
    </div>
  );
}
