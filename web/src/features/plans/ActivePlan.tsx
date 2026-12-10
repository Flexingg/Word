import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { Button, Card, Icon, PageHeader } from '../../ui';
import { useCollection, useWriter } from '../../data';
import { books, readPath } from '../../lib/bible';
import { formatDate } from '../../lib/habit/dates';
import { encodePlan } from '../../lib/plans/json';
import { loadWeights } from '../../lib/plans/catalog';
import { usePlanActions, type PlansModel } from '../../lib/plans/hooks';
import { chapterKey, dayChapters, isEmptyDay, planDay, totalDays, type ChapterRef } from '../../lib/plans/model';
import * as rebalance from '../../lib/plans/rebalance';
import { autoCompleted, dateOf } from '../../lib/plans/schedule';
import {
  endDateOf,
  isBehindOf,
  isFinishedOf,
  markedDay,
  missedDaysOf,
  progressOf,
  statusOf,
  todayDayOf,
  unmarkedDay,
  type ProgressMap,
  type SubscribedPlan,
} from '../../lib/plans/subscribed';
import { player, toast } from '../../lib/stores';
import { startOfDayMs } from '../../lib/habit/dates';
import { PartnersCard } from './Partners';
import s from './plans.module.css';

const STATUS_WORD: Record<string, string> = { done: 'done', today: 'today', missed: 'not yet read', upcoming: 'coming up', moved: 'moved to another day' };

export function ActivePlan({ sp, model }: { sp: SubscribedPlan; model: PlansModel }) {
  const { plan } = sp;
  const total = totalDays(plan);
  const todayN = todayDayOf(sp);
  const initial = todayN >= 1 && todayN <= total ? todayN : todayN > total ? total : 1;
  const [selected, setSelected] = useState(initial);
  const actions = usePlanActions();
  const progressDocs = useCollection('chapterProgress');
  const notes = useCollection('notes');
  const noteWriter = useWriter('notes');
  const navigate = useNavigate();
  const [confirmStop, setConfirmStop] = useState(false);
  const [busy, setBusy] = useState(false);
  const selRef = useRef<HTMLButtonElement | null>(null);

  const doc = model.subDocs.find((d) => d.id === plan.id);
  const progressMap: ProgressMap = useMemo(() => {
    const out: ProgressMap = {};
    for (const [k, v] of Object.entries(doc?.progress ?? {})) out[k] = { completedAt: v.completedAt, via: v.via === 'listen' ? 'listen' : 'read' };
    return out;
  }, [doc]);

  const byId = useMemo(() => new Map(progressDocs.docs.map((d) => [d.id, d])), [progressDocs.docs]);
  const times = (c: ChapterRef) => byId.get(String(c.book * 1000 + c.chapter));
  const autoEligible = useMemo(
    () => autoCompleted(plan, sp.startDate, model.today, model.zone, times, new Set()),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [plan, sp.startDate, model.today, model.zone, byId],
  );

  useEffect(() => {
    selRef.current?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
  }, [selected]);

  const day = planDay(plan, selected);
  const chapters = day ? dayChapters(day) : [];
  const status = statusOf(sp, selected);
  const isDone = status === 'done';
  const since = startOfDayMs(dateOf(sp.startDate, selected), model.zone);
  const chapterDone = (c: ChapterRef) => {
    const t = times(c);
    return (t?.readAt != null && t.readAt >= since) || (t?.listenedAt != null && t.listenedAt >= since);
  };
  const firstUndone = chapters.find((c) => !chapterDone(c)) ?? chapters[0];
  const viaOf = sp.completed.get(selected);
  const canUndo = isDone && !autoEligible.has(selected);
  const pct = Math.round(progressOf(sp) * 100);
  const finished = isFinishedOf(sp);
  const missed = missedDaysOf(sp);
  const note = notes.docs.find((n) => n.kind === 'plan' && n.planId === plan.id && n.planDay === selected);

  async function toggleDone() {
    try {
      const w = isDone ? actions.setProgress(plan.id, unmarkedDay(progressMap, selected)) : actions.setProgress(plan.id, markedDay(progressMap, selected, Date.now()));
      w.catch(() => toast('Could not save. Please try again.', { kind: 'error' }));
    } catch {
      toast('Could not save. It will retry when you are back online.', { kind: 'error' });
    }
  }

  async function catchUp(kind: 'spread' | 'shift') {
    setBusy(true);
    try {
      const completed = new Set(sp.completed.keys());
      const names = (id: number) => books.name(id);
      let updated;
      if (kind === 'spread') {
        const w = await loadWeights();
        updated = rebalance.spread(plan, completed, todayN, names, w.minutes);
      } else updated = rebalance.shiftEndDate(plan, completed, todayN, names);
      actions.setOverride(plan.id, encodePlan(updated)).catch(() => toast('Could not save the rebalanced plan. Please try again.', { kind: 'error' }));
      toast(`All set. Your plan now ends on ${formatDate(dateOf(sp.startDate, updated.days.length))}.`, { kind: 'success' });
    } catch {
      toast('Could not rebalance the plan. Please try again.', { kind: 'error' });
    } finally {
      setBusy(false);
    }
  }

  async function openNote() {
    if (note) return navigate(`/notes/${note.id}`);
    const r = noteWriter.put({
      kind: 'plan',
      title: `${plan.name}, day ${selected}`,
      bodyMd: '',
      tags: [],
      day: dateOf(sp.startDate, selected),
      planId: plan.id,
      planDay: selected,
    });
    navigate(`/notes/${r.id}`);
  }

  return (
    <>
      <PageHeader
        title={plan.name}
        subtitle={
          finished
            ? 'Finished. Thanks be to God.'
            : todayN < 1
              ? `Starts ${formatDate(sp.startDate)}`
              : `Day ${Math.min(todayN, total)} of ${total} · ends ${formatDate(endDateOf(sp))}`
        }
        actions={<Link to="/plans">All plans</Link>}
      />

      <div className={s.bar} role="progressbar" aria-label="Plan progress" aria-valuenow={pct} aria-valuemin={0} aria-valuemax={100} data-testid="plan-progress">
        <span style={{ width: `${pct}%` }} />
      </div>
      <p className={s.muted} data-testid="plan-pct">
        {pct}% complete
      </p>

      {isBehindOf(sp) && (
        <Card variant="gold" className={s.block} data-testid="catch-up">
          <h2 className={s.h2}>Let&rsquo;s catch up, gently</h2>
          <p>
            {missed.length} days are waiting. That is fine; nothing is lost. Choose what feels right.
          </p>
          <div className={s.row}>
            <Button variant="filled" size="sm" onClick={() => catchUp('spread')} loading={busy}>
              Spread missed days across the rest
            </Button>
            <Button variant="tonal" size="sm" onClick={() => catchUp('shift')} disabled={busy}>
              Shift the end date
            </Button>
          </div>
        </Card>
      )}

      <Card variant="surface" className={s.block} data-testid="plan-day" data-day={selected} data-status={status}>
        <div className={s.cardTop}>
          <h2 className={s.h2}>
            Day {selected}
            {selected === todayN ? ' · today' : ''}
          </h2>
          <span className={s.muted}>{formatDate(dateOf(sp.startDate, selected))}</span>
        </div>
        <p className={s.muted} data-testid="day-status">
          {STATUS_WORD[status]}
          {isDone && viaOf ? ` (by ${viaOf === 'listen' ? 'listening' : 'reading'})` : ''}
        </p>
        {day && !isEmptyDay(day) ? (
          <ul className={s.sections}>
            {day.sections.map((sec) => (
              <li key={sec.reference}>
                <span className={s.sectionLabel}>{sec.label}</span>
                <span className={s.chips}>
                  {sec.chapters.map((c) => {
                    const done = isDone || chapterDone(c);
                    return (
                      <Link key={chapterKey(c)} to={readPath(c)} className={`${s.chip} ${done ? s.chipDone : ''}`} data-done={done}>
                        {done && <Icon name="check" size={14} />}
                        {books.name(c.book)} {c.chapter}
                      </Link>
                    );
                  })}
                </span>
              </li>
            ))}
          </ul>
        ) : (
          <p className={s.muted}>Nothing to read here: this day&rsquo;s reading was moved to another day.</p>
        )}
        {chapters.length > 0 && (
          <div className={s.row}>
            {firstUndone && (
              <Button size="sm" icon="read" to={readPath(firstUndone)}>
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
              Listen
            </Button>
            <Button size="sm" variant="ghost" icon="check" onClick={toggleDone} disabled={isDone && !canUndo}>
              {isDone ? (canUndo ? 'Undo done' : 'Done') : 'Mark day done'}
            </Button>
            <Button size="sm" variant="ghost" icon="notes" onClick={openNote}>
              {note ? 'Open note' : 'Add a note'}
            </Button>
          </div>
        )}
      </Card>

      <section aria-label="Days" className={s.block}>
        <h2 className={s.h2}>All days</h2>
        <div className={s.dayGrid} role="group" aria-label="Plan days">
          {plan.days.map((d) => {
            const st = statusOf(sp, d.day);
            return (
              <button
                key={d.day}
                ref={d.day === selected ? selRef : undefined}
                type="button"
                className={`${s.dayCell} ${d.day === selected ? s.daySel : ''}`}
                data-status={st}
                data-testid={`day-${d.day}`}
                aria-label={`Day ${d.day}, ${STATUS_WORD[st]}`}
                aria-pressed={d.day === selected}
                onClick={() => setSelected(d.day)}
              >
                {st === 'done' ? <Icon name="check" size={14} /> : d.day}
              </button>
            );
          })}
        </div>
      </section>

      <PartnersCard sp={sp} model={model} />

      <div className={s.row}>
        {confirmStop ? (
          <>
            <Button
              variant="danger"
              size="sm"
              onClick={() => {
                actions.unsubscribe(plan.id).catch(() => toast('Could not stop the plan. Please try again.', { kind: 'error' }));
                toast('Plan stopped', { kind: 'info' });
                navigate('/plans');
              }}
            >
              Yes, stop and clear progress
            </Button>
            <Button variant="ghost" size="sm" onClick={() => setConfirmStop(false)}>
              Keep following
            </Button>
          </>
        ) : (
          <Button variant="ghost" size="sm" icon="trash" onClick={() => setConfirmStop(true)}>
            Stop following
          </Button>
        )}
      </div>
    </>
  );
}
