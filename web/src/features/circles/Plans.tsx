import { useMemo, useState } from 'react';
import { Link, useParams } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { decodeVerseId, readPath } from '../../lib/bible';
import { dayLabel, decodeDay, encodeDay, standing, standingLabel, type CirclePlan } from '../../lib/circles/extras';
import { daysBetween, todayIn, browserZone } from '../../lib/habit/dates';
import { dayChapters, type Plan } from '../../lib/plans/model';
import { useBundledPlans } from '../../lib/plans/hooks';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, IconButton, PageHeader, Sheet, Spinner } from '../../ui';
import { whoOf, type Who } from './api';
import * as api2 from './api2';
import { useMembers, useMyCircles } from './hooks';
import { useCirclePlans, useReflections } from './hooks2';
import { Avatar, useNames } from './ui';
import s from './circles.module.css';

const fail = (what: string) => (e: unknown) => toast(`${what}: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });

function StartPlanSheet({ cid, me, onClose }: { cid: string; me: Who; onClose: () => void }) {
  const { plans, loading } = useBundledPlans();
  const [busy, setBusy] = useState<string | null>(null);
  const start = async (p: Plan) => {
    setBusy(p.id);
    try {
      await api2.createCirclePlan(cid, me, { planRef: p.id, name: p.name, days: p.days.map((d) => encodeDay(dayChapters(d))), startDate: todayIn(browserZone()) });
      onClose();
    } catch (e) {
      fail('Could not start the plan')(e);
    } finally {
      setBusy(null);
    }
  };
  return (
    <Sheet open onClose={onClose} title="Start a plan together" size="full">
      <div className={s.form}>
        <p className={s.hint}>The plan starts today. Everyone reads the same day and marks it done.</p>
        {loading ? (
          <Spinner />
        ) : (
          <ul className={s.list}>
            {plans.map((p) => (
              <li key={p.id}>
                <Card variant="outline" className={s.row}>
                  <span className={s.grow}>
                    <span className={s.title}>{p.name}</span>
                    <span className={s.muted} style={{ display: 'block' }}>
                      {p.days.length} days
                    </span>
                  </span>
                  <Button size="sm" variant="tonal" loading={busy === p.id} onClick={() => void start(p)}>
                    Start
                  </Button>
                </Card>
              </li>
            ))}
          </ul>
        )}
      </div>
    </Sheet>
  );
}

function PlanCard({ cid, plan, me, owner }: { cid: string; plan: CirclePlan; me: Who; owner: boolean }) {
  const members = useMembers(cid);
  const names = useNames(members.data);
  const reflections = useReflections(cid, plan.id);
  const total = plan.days.length;
  const today = daysBetween(plan.startDate || todayIn(browserZone()), todayIn(browserZone())) + 1;
  const myDone = plan.progress[me.uid] ?? 0;
  const next = Math.min(total, myDone + 1);
  const [viewDay, setViewDay] = useState<number | null>(null);
  const day = viewDay ?? Math.max(1, Math.min(total, Math.min(today, next)));
  const [draft, setDraft] = useState('');
  const dayStr = plan.days[day - 1] ?? '';
  const first = decodeDay(dayStr)[0];
  const dayReflections = reflections.data.filter((r) => r.day === day);
  const mine = dayReflections.find((r) => r.author === me.uid);

  const markDone = () => void api2.setMyDay(cid, plan.id, me, next, plan.name, true).catch(fail('Could not update your day'));
  const post = () => {
    if (!draft.trim()) return;
    const text = draft;
    setDraft('');
    api2.saveReflection(cid, plan.id, me, day, text).catch((e: unknown) => {
      setDraft(text);
      fail('Could not post')(e);
    });
  };

  return (
    <Card variant="surface" className={s.prayer} data-testid="circle-plan">
      <div className={s.sectionHead}>
        <h2 className={s.sectionTitle}>{plan.name}</h2>
        {(plan.createdBy === me.uid || owner) && (
          <IconButton icon="trash" label="Remove plan" size="sm" onClick={() => window.confirm('Remove this plan for everyone?') && void api2.deleteCirclePlan(cid, plan.id).catch(fail('Could not remove'))} />
        )}
      </div>
      <span className={s.muted}>
        Day {Math.max(0, Math.min(today, total))} of {total}
      </span>
      <ul className={s.list} aria-label="Everyone's progress">
        {members.data.map((m) => {
          const done = plan.progress[m.uid] ?? 0;
          const st = standing(done, today, total);
          return (
            <li key={m.uid} className={s.row} data-testid="plan-member">
              <Avatar name={m.displayName} photoUrl={m.photoUrl} />
              <span className={s.grow}>
                <span className={s.title}>{m.displayName}</span>
                <span className={s.progressBar} style={{ display: 'block' }} aria-hidden="true">
                  <span className={s.progressFill} style={{ display: 'block', width: `${total ? (done / total) * 100 : 0}%` }} />
                </span>
              </span>
              <span className={s.badge} data-state={st.state}>
                Day {done} · {standingLabel(st)}
              </span>
            </li>
          );
        })}
      </ul>

      <div className={s.actions}>
        <IconButton icon="chevron-left" label="Previous day" size="sm" disabled={day <= 1} onClick={() => setViewDay(day - 1)} />
        <strong>
          Day {day}: {dayLabel(dayStr) || '—'}
        </strong>
        <IconButton icon="chevron-right" label="Next day" size="sm" disabled={day >= total} onClick={() => setViewDay(day + 1)} />
      </div>
      <div className={s.actions}>
        {first && (
          <Button size="sm" variant="tonal" icon="read" to={readPath(decodeVerseId(first.start))}>
            Read
          </Button>
        )}
        {myDone < total && (
          <Button size="sm" icon="check" onClick={markDone}>
            Mark day {next} done
          </Button>
        )}
      </div>

      <div className={s.thread}>
        <h3 className={s.sectionTitle}>Reflections on day {day}</h3>
        {dayReflections.length === 0 && <span className={s.muted}>No reflections yet.</span>}
        {dayReflections.map((r) => (
          <div key={r.id} className={s.update}>
            <p className={s.updateText}>{r.text}</p>
            <span className={s.small}>{names.get(r.author) ?? r.authorName ?? 'Former member'}</span>
          </div>
        ))}
        <form
          className={s.inline}
          onSubmit={(e) => {
            e.preventDefault();
            post();
          }}
        >
          <input className={s.input} aria-label="Your reflection" placeholder={mine ? 'Update your reflection' : 'A short reflection'} value={draft} maxLength={2000} onChange={(e) => setDraft(e.target.value)} />
          <Button type="submit" size="sm" disabled={!draft.trim()}>
            {mine ? 'Update' : 'Post'}
          </Button>
        </form>
      </div>
    </Card>
  );
}

/** /circles/:cid/plans */
export function PlansPage() {
  const { cid = '' } = useParams();
  const { user } = useAuth();
  const circles = useMyCircles();
  const plans = useCirclePlans(cid);
  const [starting, setStarting] = useState(false);
  const owner = useMemo(() => circles.data.find((c) => c.id === cid)?.owners.includes(user?.uid ?? '') ?? false, [circles.data, cid, user?.uid]);
  if (!user) return null;
  const me = whoOf(user);
  return (
    <div className={s.page}>
      <PageHeader title="Plans together" subtitle="Everyone's day, caught-up badges, daily reflections" actions={<IconButton icon="arrow-left" label="Back to circle" to={`/circles/${cid}`} />} />
      <div className={s.actions}>
        <Button icon="plus" size="sm" onClick={() => setStarting(true)}>
          Start a plan
        </Button>
      </div>
      {plans.loading ? (
        <Spinner />
      ) : plans.data.length === 0 ? (
        <EmptyState icon="plans" title="No shared plan yet" description="Pick a reading plan and the whole circle follows it together." />
      ) : (
        plans.data.map((p) => <PlanCard key={p.id} cid={cid} plan={p} me={me} owner={owner} />)
      )}
      {starting && <StartPlanSheet cid={cid} me={me} onClose={() => setStarting(false)} />}
      <Link to={`/circles/${cid}`} className={s.muted}>
        Back to circle
      </Link>
    </div>
  );
}
