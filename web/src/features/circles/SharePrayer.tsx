import { useState } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { sharedPrayerText } from '../../lib/circles/model';
import { toast } from '../../lib/stores';
import { Button, Sheet, Spinner } from '../../ui';
import { addPrayer, whoOf } from './api';
import { useMyCircles, usePrayers } from './hooks';
import s from './circles.module.css';

function CircleRow({ cid, name, sourceId, title, details, forWhom }: { cid: string; name: string; sourceId: string; title: string; details: string; forWhom?: string }) {
  const { user } = useAuth();
  const prayers = usePrayers(cid);
  const [busy, setBusy] = useState(false);
  const shared = prayers.data.some((p) => p.sourceId === sourceId);
  const share = async () => {
    if (!user) return;
    setBusy(true);
    try {
      await addPrayer(cid, whoOf(user), { text: sharedPrayerText(title, details), forWhom, sourceId });
      toast(`Shared to ${name}`, { kind: 'success' });
    } catch (e) {
      toast(`Could not share: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  };
  return (
    <li className={s.row}>
      <span className={s.grow}>{name}</span>
      <Button size="sm" variant="tonal" loading={busy} disabled={shared} onClick={() => void share()}>
        {shared ? 'Shared' : 'Share'}
      </Button>
    </li>
  );
}

/** "Share to circle…" for a personal prayer (P4): copies it into a circle's prayer list with `sourceId` linking back. */
export default function SharePrayerToCircle({ prayerId, title, details, forWhom }: { prayerId: string; title: string; details: string; forWhom?: string }) {
  const [open, setOpen] = useState(false);
  const circles = useMyCircles();
  return (
    <>
      <Button variant="tonal" icon="share" onClick={() => setOpen(true)} disabled={!title.trim()}>
        Share to circle…
      </Button>
      <Sheet open={open} onClose={() => setOpen(false)} title="Share to circle">
        <div className={s.form}>
          <p className={s.hint}>This copies the request into the circle. Your own prayer stays private and unchanged.</p>
          {circles.loading ? (
            <Spinner />
          ) : circles.data.length === 0 ? (
            <Button to="/circles">Create or join a circle</Button>
          ) : (
            <ul className={s.list}>
              {circles.data.map((c) => (
                <CircleRow key={c.id} cid={c.id} name={c.name} sourceId={prayerId} title={title} details={details} forWhom={forWhom} />
              ))}
            </ul>
          )}
        </div>
      </Sheet>
    </>
  );
}
