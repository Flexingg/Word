import { Link } from 'react-router';
import { Button, Card, EmptyState, Icon, PageHeader, Spinner } from '../../ui';
import { usePlanAutoComplete, usePlans } from '../../lib/plans/hooks';
import { dayChapters, totalDays, type Plan } from '../../lib/plans/model';
import { isBehindOf, isFinishedOf, progressOf, todayDayOf, type SubscribedPlan } from '../../lib/plans/subscribed';
import { formatDate } from '../../lib/habit/dates';
import { endDateOf } from '../../lib/plans/subscribed';
import s from './plans.module.css';

export const planPath = (id: string) => `/plans/${encodeURIComponent(id)}`;

function chapterCount(p: Plan): number {
  return p.days.reduce((a, d) => a + dayChapters(d).length, 0);
}

function Following({ sp }: { sp: SubscribedPlan }) {
  const n = todayDayOf(sp);
  const total = totalDays(sp.plan);
  const pct = Math.round(progressOf(sp) * 100);
  const sub = isFinishedOf(sp)
    ? 'Finished. Well done!'
    : n < 1
      ? `Starts ${formatDate(sp.startDate)}`
      : `Day ${Math.min(n, total)} of ${total}`;
  return (
    <Card to={planPath(sp.plan.id)} variant="tonal" className={s.planCard} data-testid={`following-${sp.plan.id}`}>
      <div className={s.cardTop}>
        <strong>{sp.plan.name}</strong>
        <span className={s.muted}>{sub}</span>
      </div>
      <div className={s.bar} role="progressbar" aria-label={`${sp.plan.name} progress`} aria-valuenow={pct} aria-valuemin={0} aria-valuemax={100}>
        <span style={{ width: `${pct}%` }} />
      </div>
      <span className={s.muted}>
        {pct}% done{isBehindOf(sp) ? ' · a gentle catch-up is available' : ''}
      </span>
    </Card>
  );
}

function Browse({ plan, following }: { plan: Plan; following: boolean }) {
  return (
    <Card to={planPath(plan.id)} variant="surface" className={s.planCard} data-testid={`plan-${plan.id}`}>
      <div className={s.cardTop}>
        <strong>{plan.name}</strong>
        {following && <span className={s.badge}>Following</span>}
      </div>
      <p className={s.muted}>{plan.description}</p>
      <span className={s.muted}>
        {totalDays(plan)} days {'·'} {chapterCount(plan)} chapters
      </span>
    </Card>
  );
}

export function PlansHome() {
  const plans = usePlans();
  usePlanAutoComplete(plans);
  const followingIds = new Set(plans.subs.map((x) => x.plan.id));

  return (
    <>
      <PageHeader
        title="Plans"
        subtitle="Reading plans that fit your life"
        actions={
          <>
            <Button to="/plans/join" icon="link" size="sm" variant="ghost">
              Join with a code
            </Button>
            <Button to="/plans/new" icon="plus" size="sm" variant="tonal">
              Build a plan
            </Button>
          </>
        }
      />
      {plans.loading ? (
        <div className={s.center}>
          <Spinner />
        </div>
      ) : (
        <>
          {plans.subs.length > 0 && (
            <section aria-label="Following" className={s.section}>
              <h2 className={s.h2}>Following</h2>
              {plans.subs.map((sp) => (
                <Following key={sp.plan.id} sp={sp} />
              ))}
            </section>
          )}
          <section aria-label="Browse plans" className={s.section}>
            <h2 className={s.h2}>Browse</h2>
            {plans.bundled.length === 0 ? (
              <EmptyState icon="plans" title="Plans are not available offline yet" description="Connect once and they will be saved for later." />
            ) : (
              plans.bundled.map((p) => <Browse key={p.id} plan={p} following={followingIds.has(p.id)} />)
            )}
          </section>
          <section aria-label="Your plans" className={s.section}>
            <h2 className={s.h2}>Your plans</h2>
            {plans.custom.length === 0 ? (
              <p className={s.muted}>
                Build your own: pick books or a range, then a finish date or chapters per day. <Link to="/plans/new">Start building</Link>
              </p>
            ) : (
              plans.custom.map((p) => <Browse key={p.id} plan={p} following={followingIds.has(p.id)} />)
            )}
          </section>
          <p className={s.muted}>
            <Icon name="user" size={14} /> Reading with a friend? Open a plan you follow to invite them, or{' '}
            <Link to="/plans/join">join with a code</Link>. Partners are kept on this device.
          </p>
        </>
      )}
    </>
  );
}
