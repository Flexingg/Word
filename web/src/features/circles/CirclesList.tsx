import { useState } from 'react';
import { useNavigate } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { toast } from '../../lib/stores';
import { LIMITS, type CircleKind } from '../../lib/circles/model';
import { Button, Card, EmptyState, Icon, PageHeader, Segmented, Sheet, Spinner, SyncBadge } from '../../ui';
import { createCircle, whoOf } from './api';
import { useMyCircles } from './hooks';
import { Switch } from './ui';
import s from './circles.module.css';

function CreateSheet({ open, onClose }: { open: boolean; onClose: () => void }) {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [name, setName] = useState('');
  const [kind, setKind] = useState<CircleKind>('group');
  const [everything, setEverything] = useState(true);
  const [busy, setBusy] = useState(false);
  const submit = async () => {
    if (!user || !name.trim() || busy) return;
    setBusy(true);
    try {
      const id = await createCircle(whoOf(user), name, kind, everything);
      onClose();
      setName('');
      navigate(`/circles/${id}`);
    } catch (e) {
      toast(`Could not create the circle: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  };
  return (
    <Sheet open={open} onClose={onClose} title="New circle">
      <form
        className={s.form}
        onSubmit={(e) => {
          e.preventDefault();
          void submit();
        }}
      >
        <label className={s.field}>
          Name
          <input value={name} maxLength={LIMITS.circleName} onChange={(e) => setName(e.target.value)} placeholder="Us, Family, Tuesday night study" autoFocus />
        </label>
        <Segmented
          label="Kind of circle"
          fullWidth
          value={kind}
          onChange={setKind}
          options={[
            { value: 'group', label: 'Group' },
            { value: 'couple', label: 'Couple' },
          ]}
        />
        {kind === 'couple' && (
          <Switch label="Share everything" hint="Turns on progress, highlights and memory verses for this circle. You can change each one later." checked={everything} onChange={setEverything} />
        )}
        <Button type="submit" loading={busy} disabled={!name.trim()}>
          Create circle
        </Button>
      </form>
    </Sheet>
  );
}

/** /circles: the circles I am in. */
export default function CirclesList() {
  const circles = useMyCircles();
  const [creating, setCreating] = useState(false);
  return (
    <div className={s.page}>
      <PageHeader
        title="Circles"
        subtitle="Read and pray together"
        actions={
          <Button icon="plus" size="sm" onClick={() => setCreating(true)}>
            New circle
          </Button>
        }
      />
      {circles.loading ? (
        <div className={s.center}>
          <Spinner />
        </div>
      ) : circles.error ? (
        <p className={s.error} role="alert">
          Could not load your circles: {circles.error.message}
        </p>
      ) : circles.data.length === 0 ? (
        <EmptyState
          icon="user"
          title="No circles yet"
          description="Start one for your family, your spouse or a Bible study, then share the invite link. Opened an invite link? It will bring you straight in."
          action={<Button onClick={() => setCreating(true)}>Create a circle</Button>}
        />
      ) : (
        <ul className={s.list}>
          {circles.data.map((c) => (
            <li key={c.id}>
              <Card to={`/circles/${c.id}`} aria-label={c.name}>
                <span className={s.row}>
                  <Icon name="user" size={22} />
                  <span className={s.grow}>
                    <span className={s.title}>{c.name}</span>
                    <span className={s.muted} style={{ display: 'block' }}>
                      {c.kind === 'couple' ? 'Couple' : 'Group'} · {c.members.length} {c.members.length === 1 ? 'member' : 'members'}
                    </span>
                  </span>
                  <Icon name="chevron-right" size={20} />
                </span>
              </Card>
            </li>
          ))}
        </ul>
      )}
      <SyncBadge fromCache={circles.fromCache} hasPendingWrites={false} />
      <CreateSheet open={creating} onClose={() => setCreating(false)} />
    </div>
  );
}
