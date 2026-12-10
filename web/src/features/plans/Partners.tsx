import { useState } from 'react';
import { Button, Card, Icon, Sheet } from '../../ui';
import { useUid } from '../../data';
import { formatDate } from '../../lib/habit/dates';
import { partnerStanding, senderOf, setProfileName, usePartners, useSharingName, type Partner } from '../../lib/plans/partners';
import { nudgeText } from '../../lib/plans/share';
import { useShareActions } from '../../lib/plans/shareHooks';
import { buildCheckIn, buildInvite, type ShareResult } from '../../lib/plans/sharing';
import type { PlansModel } from '../../lib/plans/hooks';
import { completedDaysOf, type SubscribedPlan } from '../../lib/plans/subscribed';
import { toast } from '../../lib/stores';
import s from './plans.module.css';

type ShareKind = 'invite' | 'progress' | 'nudge';

/** Copies [text]; falls back to selecting nothing but reports failure so the user can copy from the box. */
async function copy(text: string, done: string) {
  try {
    await navigator.clipboard.writeText(text);
    toast(done, { kind: 'success' });
  } catch {
    toast('Could not copy. Select the text and copy it by hand.', { kind: 'error' });
  }
}

const canShare = () => typeof navigator !== 'undefined' && typeof navigator.share === 'function';

/** "5 minutes ago" for a check-in time. */
export function relativeTime(ms: number, now: number): string {
  const secs = Math.round((ms - now) / 1000);
  const rtf = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });
  const abs = Math.abs(secs);
  if (abs < 60) return rtf.format(0, 'minute');
  if (abs < 3600) return rtf.format(Math.round(secs / 60), 'minute');
  if (abs < 86_400) return rtf.format(Math.round(secs / 3600), 'hour');
  if (abs < 86_400 * 30) return rtf.format(Math.round(secs / 86_400), 'day');
  return rtf.format(Math.round(secs / (86_400 * 30)), 'month');
}

/** "Your name" shown once, the first time the user shares. */
function NameForm({ onConfirm }: { onConfirm: (name: string) => void }) {
  const [name, setName] = useState('');
  return (
    <form
      className={s.sheetBody}
      onSubmit={(e) => {
        e.preventDefault();
        if (name.trim()) onConfirm(name.trim());
      }}
    >
      <p className={s.muted}>This is the name your reading partners will see next to your progress.</p>
      <label className={s.field}>
        <span>Name</span>
        <input value={name} maxLength={40} onChange={(e) => setName(e.target.value)} autoFocus />
      </label>
      <Button type="submit" disabled={!name.trim()}>
        Continue
      </Button>
    </form>
  );
}

function ShareBody({ result, kind }: { result: ShareResult; kind: Exclude<ShareKind, 'nudge'> }) {
  if (result.kind === 'too-large') {
    return <p>This plan is too long to fit in a message. Share it from the Android app, or send a check-in instead.</p>;
  }
  return (
    <div className={s.sheetBody}>
      <p className={s.muted}>
        {kind === 'invite'
          ? 'Send this to a friend. They open the link (or paste the code under Plans > Join with a code) to read the same plan with you.'
          : 'Send this to your reading partners. They open the link, or paste the code, to see how you are getting on.'}
      </p>
      <textarea className={s.textarea} readOnly value={result.text} aria-label="Message to send" data-testid="share-text" onFocus={(e) => e.currentTarget.select()} />
      <div className={s.row}>
        {canShare() && (
          <Button icon="share" onClick={() => navigator.share({ text: result.text }).catch(() => undefined)}>
            Share
          </Button>
        )}
        <Button variant="tonal" icon="copy" onClick={() => copy(result.text, 'Message copied')}>
          Copy message
        </Button>
        <Button variant="ghost" icon="link" onClick={() => copy(result.link, 'Link copied')}>
          Copy link
        </Button>
        <Button variant="ghost" icon="copy" onClick={() => copy(result.code, 'Code copied')}>
          Copy code
        </Button>
      </div>
    </div>
  );
}

function PartnerRow({ partner, mine, onNudge, onRemove }: { partner: Partner; mine: SubscribedPlan; onNudge: () => void; onRemove: () => void }) {
  const st = partnerStanding(partner, mine.today);
  const [status, behind] = !partner.hasCheckIn
    ? ['No check-in yet', false]
    : st.finished
      ? ['Finished', false]
      : !st.started
        ? [`Starts ${formatDate(partner.startDate)}`, false]
        : st.behind
          ? [`${st.missed} days behind`, true]
          : st.missed === 1
            ? ['1 day behind', false]
            : ['On track', false];
  const pct = Math.floor(st.progress * 100);
  return (
    <div className={s.partner} data-testid={`partner-${partner.partnerId}`}>
      <div className={s.partnerTop}>
        <span className={s.partnerName}>{partner.name}</span>
        <span className={behind ? s.statusBehind : s.statusOk} data-testid="partner-status">
          {status}
        </span>
      </div>
      {partner.hasCheckIn ? (
        <>
          <div className={s.bar} role="progressbar" aria-label={`${partner.name}: ${pct} percent complete`} aria-valuenow={pct} aria-valuemin={0} aria-valuemax={100}>
            <span style={{ width: `${pct}%` }} />
          </div>
          <span className={s.muted} data-testid="partner-days">
            {st.done} of {st.total} days done {'·'} you {completedDaysOf(mine).size}
          </span>
          <span className={s.muted}>Checked in {relativeTime(partner.asOf, Date.now())}</span>
        </>
      ) : (
        <span className={s.muted}>They have joined. Their progress shows here once they share a check-in.</span>
      )}
      <div className={s.row}>
        <Button size="sm" variant="ghost" onClick={onNudge}>
          Send a nudge
        </Button>
        <Button size="sm" variant="ghost" onClick={onRemove}>
          Remove
        </Button>
      </div>
    </div>
  );
}

/**
 * "Reading together" on an active plan: the people following this plan with the user and how they are getting on, from the
 * check-ins they shared. There is no server (partners live on this device), so each person sends a check-in whenever they like.
 */
export function PartnersCard({ sp, model }: { sp: SubscribedPlan; model: PlansModel }) {
  const uid = useUid();
  const partners = usePartners(uid).filter((p) => p.planId === sp.plan.id);
  const name = useSharingName(uid);
  const actions = useShareActions(model);
  const [sheet, setSheet] = useState<{ kind: ShareKind; partner?: Partner } | null>(null);
  const [removing, setRemoving] = useState<Partner | null>(null);

  const needsName = sheet != null && sheet.kind !== 'nudge' && name.trim() === '';
  const result: ShareResult | null =
    sheet && !needsName && sheet.kind === 'invite'
      ? buildInvite(sp, senderOf(uid), window.location.origin)
      : sheet && !needsName && sheet.kind === 'progress'
        ? buildCheckIn(sp, senderOf(uid), Date.now(), window.location.origin)
        : null;
  const nudge = sheet?.kind === 'nudge' && sheet.partner ? nudgeText(sheet.partner.name, sheet.partner.planName) : '';

  return (
    <Card variant="surface" className={s.block} data-testid="partners-card">
      <h2 className={s.h2}>
        <Icon name="user" size={18} /> Reading together
      </h2>
      {partners.length === 0 ? (
        <>
          <p className={s.muted}>
            Read this plan alongside a friend. You each follow it on your own device and share a quick check-in whenever you like, so you can encourage each other.
          </p>
          <div className={s.row}>
            <Button variant="tonal" icon="share" onClick={() => setSheet({ kind: 'invite' })}>
              Invite a friend
            </Button>
            <Button variant="ghost" to="/plans/join">
              Join with a code
            </Button>
          </div>
        </>
      ) : (
        <>
          {partners.map((p) => (
            <PartnerRow key={p.partnerId} partner={p} mine={sp} onNudge={() => setSheet({ kind: 'nudge', partner: p })} onRemove={() => setRemoving(p)} />
          ))}
          <div className={s.row}>
            <Button variant="tonal" icon="share" onClick={() => setSheet({ kind: 'progress' })}>
              Share my progress
            </Button>
            <Button variant="ghost" onClick={() => setSheet({ kind: 'invite' })}>
              Invite another
            </Button>
            <Button variant="ghost" to="/plans/join">
              Join with a code
            </Button>
          </div>
        </>
      )}

      <Sheet open={sheet != null} onClose={() => setSheet(null)} title={sheet?.kind === 'invite' ? 'Invite a friend' : sheet?.kind === 'progress' ? 'Share my progress' : 'Send a nudge'}>
        {needsName ? (
          <>
            <h3 className={s.h2}>Your name</h3>
            <NameForm onConfirm={(n) => setProfileName(uid, n)} />
          </>
        ) : sheet?.kind === 'nudge' ? (
          <div className={s.sheetBody}>
            <textarea className={s.textarea} readOnly value={nudge} aria-label="Nudge message" onFocus={(e) => e.currentTarget.select()} />
            <div className={s.row}>
              {canShare() && (
                <Button icon="share" onClick={() => navigator.share({ text: nudge }).catch(() => undefined)}>
                  Share
                </Button>
              )}
              <Button variant="tonal" icon="copy" onClick={() => copy(nudge, 'Message copied')}>
                Copy message
              </Button>
            </div>
          </div>
        ) : result && sheet ? (
          <ShareBody result={result} kind={sheet.kind === 'invite' ? 'invite' : 'progress'} />
        ) : null}
      </Sheet>

      <Sheet open={removing != null} onClose={() => setRemoving(null)} title={removing ? `Stop reading with ${removing.name}?` : ''}>
        <div className={s.sheetBody}>
          <p>Their check-ins for this plan will be removed from this device. You can add them again if they invite you.</p>
          <div className={s.confirmRow}>
            <Button
              variant="danger"
              onClick={() => {
                if (removing) actions.remove(removing.partnerId, removing.planId);
                setRemoving(null);
              }}
            >
              Remove
            </Button>
            <Button variant="ghost" onClick={() => setRemoving(null)}>
              Keep
            </Button>
          </div>
        </div>
      </Sheet>
    </Card>
  );
}
