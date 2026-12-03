import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { Button, Card, EmptyState, Icon, PageHeader, Segmented, Spinner } from '../../ui';
import { addDays, formatDate, isValidDate } from '../../lib/habit/dates';
import { usePlanActions, usePlanAutoComplete, usePlans } from '../../lib/plans/hooks';
import { dayChapters, isEmptyDay, totalDays } from '../../lib/plans/model';
import { toast } from '../../lib/stores';
import { ActivePlan } from './ActivePlan';
import s from './plans.module.css';

type StartChoice = 'today' | 'tomorrow' | 'date';

export function PlanDetail() {
  const { planId = '' } = useParams();
  const plans = usePlans();
  usePlanAutoComplete(plans);
  const actions = usePlanActions();
  const navigate = useNavigate();
  const [choice, setChoice] = useState<StartChoice>('today');
  const [date, setDate] = useState(plans.today);
  const [busy, setBusy] = useState(false);

  if (plans.loading) {
    return (
      <div className={s.center}>
        <Spinner />
      </div>
    );
  }
  const plan = plans.catalog.find((p) => p.id === planId);
  if (!plan) {
    return (
      <>
        <PageHeader title="Plan" />
        <EmptyState icon="plans" title="We could not find that plan" text="It may have been removed.">
          <Button to="/plans">Back to plans</Button>
        </EmptyState>
      </>
    );
  }
  const sp = plans.subs.find((x) => x.plan.id === plan.id);
  if (sp) return <ActivePlan sp={sp} model={plans} />;

  const start = choice === 'today' ? plans.today : choice === 'tomorrow' ? addDays(plans.today, 1) : date;
  const chapters = plan.days.reduce((a, d) => a + dayChapters(d).length, 0);
  const preview = plan.days.slice(0, 7);

  async function begin() {
    if (!plan || !isValidDate(start)) return;
    setBusy(true);
    try {
      await actions.subscribe(plan.id, start).done;
      toast(`Following ${plan.name}`, { kind: 'success' });
    } catch {
      toast('Could not start the plan. Please try again.', { kind: 'error' });
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <PageHeader title={plan.name} subtitle={`${totalDays(plan)} days · ${chapters} chapters`} actions={<Link to="/plans">All plans</Link>} />
      <p className={s.lead}>{plan.description}</p>

      <Card variant="surface" className={s.block}>
        <h2 className={s.h2}>When do you want to begin?</h2>
        <Segmented<StartChoice>
          label="Start date"
          value={choice}
          onChange={setChoice}
          options={[
            { value: 'today', label: 'Today' },
            { value: 'tomorrow', label: 'Tomorrow' },
            { value: 'date', label: 'Pick a date' },
          ]}
        />
        {choice === 'date' && (
          <label className={s.field}>
            <span>Day 1 falls on</span>
            <input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
          </label>
        )}
        <p className={s.muted}>
          Day 1 is {formatDate(start)}. You would finish on {formatDate(addDays(start, totalDays(plan) - 1))}.
        </p>
        <Button onClick={begin} loading={busy} disabled={!isValidDate(start)} icon="plans">
          Start this plan
        </Button>
      </Card>

      <Card variant="outline" className={s.block}>
        <h2 className={s.h2}>The first days</h2>
        <ul className={s.dayList}>
          {preview.map((d) => (
            <li key={d.day}>
              <strong>Day {d.day}</strong>
              <span>{isEmptyDay(d) ? 'Rest' : d.sections.map((x) => x.reference).join(' · ')}</span>
            </li>
          ))}
        </ul>
      </Card>
      {plan.custom && (
        <Button
          variant="ghost"
          icon="edit"
          onClick={() => {
            toast('Custom plans are shared as plan text from the Android app for now.', { kind: 'info' });
            navigate('/plans');
          }}
        >
          About custom plans
        </Button>
      )}
      <span className="sr-only">
        <Icon name="check" />
      </span>
    </>
  );
}
