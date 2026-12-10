import { useMemo, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { Button, Card, Icon, PageHeader, Spinner } from '../../ui';
import { useUid } from '../../data';
import { formatDate } from '../../lib/habit/dates';
import { usePlanAutoComplete, usePlans } from '../../lib/plans/hooks';
import { usePartners } from '../../lib/plans/partners';
import { summary } from '../../lib/plans/share';
import { useShareActions } from '../../lib/plans/shareHooks';
import { preview, type SharePreview } from '../../lib/plans/sharing';
import { toast } from '../../lib/stores';
import s from './plans.module.css';

type Preview = Exclude<SharePreview, { kind: 'invalid' }>;

/**
 * Join with a code: paste an invite or check-in (a bare code, a link, or a whole chat message), or arrive from a link
 * (`/plans/join?code=...`). Shows what it would do and carries out the user's choice. Android `ShareImportScreen`.
 */
export function JoinPlan() {
  const [params, setParams] = useSearchParams();
  const urlCode = params.get('code') ?? '';
  const [text, setText] = useState(urlCode);
  const [submitted, setSubmitted] = useState(urlCode);
  const navigate = useNavigate();
  const uid = useUid();
  const plans = usePlans();
  usePlanAutoComplete(plans);
  const partners = usePartners(uid);
  const actions = useShareActions(plans);

  const result = useMemo<SharePreview | null>(
    () => (submitted.trim() && !plans.loading ? preview(submitted, { catalog: plans.catalog, subs: plans.subs, partners, today: plans.today }) : null),
    [submitted, plans.loading, plans.catalog, plans.subs, plans.today, partners],
  );

  const done = (planId: string) => navigate(`/plans/${encodeURIComponent(planId)}`);

  function submit() {
    setSubmitted(text);
    if (params.has('code')) setParams({}, { replace: true });
  }

  return (
    <>
      <PageHeader title="Read together" subtitle="Join a friend with an invite, or see their check-in" />
      <Card variant="surface" className={s.block}>
        <label className={s.field}>
          <span>Paste a code, a link or the whole message</span>
          <textarea className={s.textarea} value={text} onChange={(e) => setText(e.target.value)} placeholder="WORD1...." data-testid="join-input" />
        </label>
        <div className={s.row}>
          <Button onClick={submit} disabled={!text.trim()} data-testid="join-continue">
            Continue
          </Button>
          <Button variant="ghost" to="/plans">
            Back to plans
          </Button>
        </div>
      </Card>

      {submitted.trim() && plans.loading && (
        <div className={s.center}>
          <Spinner />
        </div>
      )}
      {result?.kind === 'invalid' && (
        <p role="alert" data-testid="join-invalid">
          That does not look like a Word invite or check-in. Ask for it to be sent again, or copy the whole message.
        </p>
      )}
      {result?.kind === 'invite' && (
        <InviteView
          p={result}
          today={plans.today}
          onJoin={(start) => {
            if (actions.join(result.invite, start)) {
              toast(`Reading together with ${result.invite.from.name}`, { kind: 'success' });
              done(result.invite.planId);
            } else toast('That plan is not available here.', { kind: 'error' });
          }}
        />
      )}
      {result?.kind === 'checkin' && (
        <CheckInView
          p={result}
          onSave={(followFrom) => {
            const stored = actions.saveCheckIn(result.checkIn, followFrom);
            toast(stored ? `Saved ${result.checkIn.from.name}'s check-in` : 'You already have a newer check-in from them.', { kind: stored ? 'success' : 'info' });
            done(result.checkIn.planId);
          }}
        />
      )}
    </>
  );
}

function InviteView({ p, today, onJoin }: { p: Extract<Preview, { kind: 'invite' }>; today: string; onJoin: (start: string) => void }) {
  const { invite } = p;
  const name = invite.from.name;
  return (
    <Card variant="gold" className={s.block} data-testid="join-invite">
      <Icon name="user" size={20} />
      <h2 className={s.h2}>{name} invited you to read together</h2>
      <strong>{invite.planName}</strong>
      <p>Day 1 is {formatDate(invite.startDate)}</p>
      {!p.planKnown ? (
        <p>This plan is not available here, so it cannot be joined. Ask {name} to share it again.</p>
      ) : p.following ? (
        <>
          <p>
            You already follow this plan (day 1 is {p.myStart ? formatDate(p.myStart) : 'set'}). Add {name} as a reading partner to see their progress.
          </p>
          <Button onClick={() => onJoin(p.myStart ?? invite.startDate)}>Add {name} as a partner</Button>
        </>
      ) : (
        <>
          <p>You will follow the plan on your own and can share check-ins with {name} whenever you like.</p>
          <Button onClick={() => onJoin(invite.startDate)}>Join, starting {formatDate(invite.startDate)}</Button>
          {/* Joining late: starting today keeps the plan gentle instead of opening already behind. */}
          {invite.startDate !== today && (
            <Button variant="tonal" onClick={() => onJoin(today)}>
              Start today instead
            </Button>
          )}
        </>
      )}
    </Card>
  );
}

function CheckInView({ p, onSave }: { p: Extract<Preview, { kind: 'checkin' }>; onSave: (followFrom?: string) => void }) {
  const c = p.checkIn;
  const pct = Math.floor(p.standing.progress * 100);
  return (
    <Card variant="gold" className={s.block} data-testid="join-checkin">
      <Icon name="user" size={20} />
      <h2 className={s.h2}>{`${c.from.name}'s check-in`}</h2>
      <strong>{c.planName}</strong>
      <p data-testid="join-summary">{summary(p.standing)}</p>
      <div className={s.bar} role="progressbar" aria-label={`${pct} percent complete`} aria-valuenow={pct} aria-valuemin={0} aria-valuemax={100}>
        <span style={{ width: `${pct}%` }} />
      </div>
      {p.known && <p>{`This updates ${c.from.name}'s earlier check-in.`}</p>}
      <Button onClick={() => onSave()}>Save check-in</Button>
      {!p.following && p.planKnown && (
        <Button variant="tonal" onClick={() => onSave(c.startDate)}>
          Save it and follow {c.planName} too
        </Button>
      )}
    </Card>
  );
}
