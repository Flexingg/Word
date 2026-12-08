import { useMemo, useState } from 'react';
import { Link, useParams } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { useCollection } from '../../data';
import {
  LIMITS,
  activePrayers,
  answeredPrayers,
  prayedSummary,
  prayedToday,
  sharedPrayerText,
  timeAgo,
  type Circle,
  type CirclePrayer,
  type Member,
} from '../../lib/circles/model';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, IconButton, PageHeader, Segmented, Sheet, Spinner } from '../../ui';
import * as api from './api';
import { useMembers, useMyCircles, usePrayers, usePrayerUpdates } from './hooks';
import { Switch, useNames } from './ui';
import s from './circles.module.css';

const fail = (what: string) => (e: unknown) => toast(`${what}: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });

// ---- add / edit ------------------------------------------------------------------------------------------------------

function PrayerForm({ open, onClose, circle, me, prayer }: { open: boolean; onClose: () => void; circle: Circle; me: api.Who; prayer?: CirclePrayer }) {
  const [text, setText] = useState(prayer?.text ?? '');
  const [forWhom, setForWhom] = useState(prayer?.forWhom ?? '');
  const [priv, setPriv] = useState(prayer?.private ?? false);
  const [busy, setBusy] = useState(false);
  const save = async () => {
    if (!text.trim() || busy) return;
    setBusy(true);
    try {
      if (prayer) await api.editPrayer(circle.id, prayer.id, { text, forWhom, private: priv });
      else await api.addPrayer(circle.id, me, { text, forWhom, private: priv });
      if (!prayer) {
        setText('');
        setForWhom('');
        setPriv(false);
      }
      onClose();
    } catch (e) {
      fail('Could not save the request')(e);
    } finally {
      setBusy(false);
    }
  };
  return (
    <Sheet open={open} onClose={onClose} title={prayer ? 'Edit request' : 'New prayer request'}>
      <form
        className={s.form}
        onSubmit={(e) => {
          e.preventDefault();
          void save();
        }}
      >
        <label className={s.field}>
          Request
          <textarea value={text} maxLength={LIMITS.prayerText} onChange={(e) => setText(e.target.value)} autoFocus />
        </label>
        <label className={s.field}>
          Who is it for? (optional)
          <input value={forWhom} maxLength={LIMITS.forWhom} onChange={(e) => setForWhom(e.target.value)} />
        </label>
        {circle.kind === 'couple' && <Switch label="Just us" hint="A label for requests that stay between the two of you." checked={priv} onChange={setPriv} />}
        <Button type="submit" loading={busy} disabled={!text.trim()}>
          {prayer ? 'Save' : 'Add request'}
        </Button>
      </form>
    </Sheet>
  );
}

function AnsweredSheet({ open, onClose, circleId, prayer, me }: { open: boolean; onClose: () => void; circleId: string; prayer: CirclePrayer; me: api.Who }) {
  const [praise, setPraise] = useState('');
  const [busy, setBusy] = useState(false);
  return (
    <Sheet open={open} onClose={onClose} title="Answered. Praise God!">
      <form
        className={s.form}
        onSubmit={(e) => {
          e.preventDefault();
          setBusy(true);
          api
            .markAnswered(circleId, prayer, me, praise)
            .then(onClose, fail('Could not mark answered'))
            .finally(() => setBusy(false));
        }}
      >
        <label className={s.field}>
          Praise note (optional)
          <textarea value={praise} maxLength={LIMITS.praise} onChange={(e) => setPraise(e.target.value)} autoFocus />
        </label>
        <Button type="submit" loading={busy}>
          Mark answered
        </Button>
      </form>
    </Sheet>
  );
}

// ---- card -----------------------------------------------------------------------------------------------------------

export function PrayerCard({ circle, prayer, me, owner, names }: { circle: Circle; prayer: CirclePrayer; me: api.Who; owner: boolean; names: ReadonlyMap<string, string> }) {
  const [open, setOpen] = useState(false);
  const [editing, setEditing] = useState(false);
  const [answering, setAnswering] = useState(false);
  const [draft, setDraft] = useState('');
  const updates = usePrayerUpdates(circle.id, prayer.id, open);
  const mine = prayer.author === me.uid;
  const answered = prayer.answeredMs != null;
  const summary = prayedSummary(prayer, names);

  const post = () => {
    if (!draft.trim()) return;
    const text = draft;
    setDraft('');
    api.addPrayerUpdate(circle.id, prayer.id, me, text, prayer.text).catch((e: unknown) => {
      setDraft(text);
      fail('Could not post the update')(e);
    });
  };
  const remove = () => {
    if (window.confirm('Delete this prayer request and its updates?')) api.deletePrayer(circle.id, prayer.id).catch(fail('Could not delete'));
  };

  return (
    <Card variant={answered ? 'gold' : 'surface'} className={s.prayer} data-testid="circle-prayer">
      <p className={s.prayerText}>{prayer.text}</p>
      <div className={s.actions}>
        {prayer.forWhom && <span className={s.badge}>For {prayer.forWhom}</span>}
        {prayer.private && <span className={s.badge}>Just us</span>}
        <span className={s.small}>
          {prayer.authorName || 'Former member'} · {timeAgo(prayer.createdMs)}
        </span>
      </div>
      {answered && prayer.praise && <p className={s.praise}>{prayer.praise}</p>}
      {summary && <span className={s.muted}>{summary}</span>}
      <div className={s.actions}>
        {!answered && (
          <Button
            size="sm"
            icon="check"
            variant={prayedToday(prayer, me.uid) ? 'tonal' : 'filled'}
            onClick={() => api.prayed(circle.id, prayer.id, me.uid).catch(fail('Could not record that'))}
          >
            {prayedToday(prayer, me.uid) ? 'Prayed again' : 'I prayed'}
          </Button>
        )}
        <Button size="sm" variant="tonal" onClick={() => setOpen((o) => !o)} aria-expanded={open}>
          {open ? 'Hide updates' : 'Updates'}
        </Button>
        {!answered ? (
          <Button size="sm" variant="ghost" onClick={() => setAnswering(true)}>
            Answered
          </Button>
        ) : (
          <Button size="sm" variant="ghost" onClick={() => api.reopenPrayer(circle.id, prayer.id).catch(fail('Could not reopen'))}>
            Reopen
          </Button>
        )}
        {mine && <IconButton icon="edit" label="Edit request" size="sm" onClick={() => setEditing(true)} />}
        {(mine || owner) && <IconButton icon="trash" label="Delete request" size="sm" onClick={remove} />}
      </div>
      {open && (
        <div className={s.thread}>
          {updates.loading ? (
            <Spinner />
          ) : updates.data.length === 0 ? (
            <span className={s.muted}>No updates yet.</span>
          ) : (
            updates.data.map((u) => (
              <div key={u.id} className={s.update}>
                <p className={s.updateText}>{u.text}</p>
                <span className={s.small}>
                  {u.authorName || 'Former member'} · {timeAgo(u.createdMs)}
                  {u.author === me.uid && (
                    <>
                      {' · '}
                      <button
                        type="button"
                        className={s.small}
                        style={{ background: 'none', border: 0, padding: 0, color: 'var(--primary)', cursor: 'pointer' }}
                        onClick={() => api.deletePrayerUpdate(circle.id, prayer.id, u.id).catch(fail('Could not delete'))}
                      >
                        Delete
                      </button>
                    </>
                  )}
                </span>
              </div>
            ))
          )}
          <form
            className={s.inline}
            onSubmit={(e) => {
              e.preventDefault();
              post();
            }}
          >
            <input className={s.input} aria-label="Add an update" placeholder="Add an update" value={draft} maxLength={LIMITS.update} onChange={(e) => setDraft(e.target.value)} />
            <Button type="submit" size="sm" disabled={!draft.trim()}>
              Post
            </Button>
          </form>
        </div>
      )}
      {editing && <PrayerForm open onClose={() => setEditing(false)} circle={circle} me={me} prayer={prayer} />}
      {answering && <AnsweredSheet open onClose={() => setAnswering(false)} circleId={circle.id} prayer={prayer} me={me} />}
    </Card>
  );
}

// ---- share a personal prayer (P4) -----------------------------------------------------------------------------------

function ShareMineSheet({ open, onClose, circle, me, shared }: { open: boolean; onClose: () => void; circle: Circle; me: api.Who; shared: ReadonlySet<string> }) {
  const mine = useCollection('prayers');
  const people = useCollection('prayerPeople');
  const peopleById = useMemo(() => new Map(people.docs.map((p) => [p.id, p.name])), [people.docs]);
  const list = mine.docs.filter((p) => p.status === 'active');
  const share = (id: string) => {
    const p = list.find((x) => x.id === id);
    if (!p) return;
    api
      .addPrayer(circle.id, me, { text: sharedPrayerText(p.title, p.details), forWhom: p.personId ? peopleById.get(p.personId) : undefined, sourceId: p.id })
      .then(() => toast('Shared to the circle', { kind: 'success' }), fail('Could not share'));
  };
  return (
    <Sheet open={open} onClose={onClose} title="Share from my prayers">
      <div className={s.form}>
        <p className={s.hint}>This copies the request into the circle. Your own prayer stays private and unchanged.</p>
        {mine.loading ? (
          <Spinner />
        ) : list.length === 0 ? (
          <p className={s.muted}>You have no active personal prayers.</p>
        ) : (
          <ul className={s.list}>
            {list.map((p) => (
              <li key={p.id}>
                <Card variant="outline" className={s.row}>
                  <span className={s.grow}>
                    <span className={s.title}>{p.title}</span>
                    {p.personId && <span className={s.muted} style={{ display: 'block' }}>For {peopleById.get(p.personId)}</span>}
                  </span>
                  <Button size="sm" variant="tonal" disabled={shared.has(p.id)} onClick={() => share(p.id)}>
                    {shared.has(p.id) ? 'Shared' : 'Share'}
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

// ---- list ------------------------------------------------------------------------------------------------------------

export function usePrayerContext(cid: string | undefined) {
  const { user } = useAuth();
  const circles = useMyCircles();
  const members = useMembers(cid);
  const prayers = usePrayers(cid);
  const names = useNames(members.data);
  const circle = circles.data.find((c) => c.id === cid);
  return { user, circle, circlesLoading: circles.loading, members: members.data as Member[], prayers, names };
}

/** The prayer list of one circle: Active and Answered tabs. */
export function PrayerListBody({ circle, limit }: { circle: Circle; limit?: number }) {
  const { user } = useAuth();
  const members = useMembers(circle.id);
  const prayers = usePrayers(circle.id);
  const names = useNames(members.data);
  const [tab, setTab] = useState<'active' | 'answered'>('active');
  if (!user) return null;
  const me = api.whoOf(user);
  const owner = circle.owners.includes(user.uid);
  const all = tab === 'active' ? activePrayers(prayers.data) : answeredPrayers(prayers.data);
  const shown = limit ? all.slice(0, limit) : all;
  return (
    <div className={s.section}>
      {!limit && (
        <Segmented
          label="Prayer list"
          value={tab}
          onChange={setTab}
          options={[
            { value: 'active', label: 'Active' },
            { value: 'answered', label: 'Answered' },
          ]}
        />
      )}
      {prayers.loading ? (
        <Spinner />
      ) : shown.length === 0 ? (
        <EmptyState icon="prayer" title={tab === 'active' ? 'No requests yet' : 'No answered prayers yet'} description={tab === 'active' ? 'Add one so the circle can pray with you.' : 'When a prayer is answered, it moves here with your praise note.'} />
      ) : (
        <ul className={s.list}>
          {shown.map((p) => (
            <li key={p.id}>
              <PrayerCard circle={circle} prayer={p} me={me} owner={owner} names={names} />
            </li>
          ))}
        </ul>
      )}
      {limit && all.length > limit && (
        <Link to={`/circles/${circle.id}/prayers`} className={s.muted}>
          See all {all.length} requests
        </Link>
      )}
    </div>
  );
}

/** /circles/:cid/prayers */
export function PrayersPage() {
  const { cid } = useParams();
  const { user, circle, circlesLoading, prayers } = usePrayerContext(cid);
  const [adding, setAdding] = useState(false);
  const [sharing, setSharing] = useState(false);
  const shared = useMemo(() => new Set(prayers.data.flatMap((p) => (p.sourceId ? [p.sourceId] : []))), [prayers.data]);
  if (circlesLoading) return <Spinner />;
  if (!circle || !user) return <EmptyState icon="user" title="Circle not found" action={<Button to="/circles">Back to circles</Button>} />;
  const me = api.whoOf(user);
  return (
    <div className={s.page}>
      <PageHeader
        title="Prayer list"
        subtitle={circle.name}
        actions={<IconButton icon="arrow-left" label="Back to circle" to={`/circles/${circle.id}`} />}
      />
      <div className={s.actions}>
        <Button icon="plus" size="sm" onClick={() => setAdding(true)}>
          New request
        </Button>
        <Button icon="share" size="sm" variant="tonal" onClick={() => setSharing(true)}>
          Share from my prayers
        </Button>
      </div>
      <PrayerListBody circle={circle} />
      <PrayerForm open={adding} onClose={() => setAdding(false)} circle={circle} me={me} />
      <ShareMineSheet open={sharing} onClose={() => setSharing(false)} circle={circle} me={me} shared={shared} />
    </div>
  );
}

export { PrayerForm };
