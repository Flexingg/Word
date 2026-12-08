import { useState } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { rangeLabel } from '../../lib/circles/extras';
import { toast, closeSheet } from '../../lib/stores';
import { Button, Spinner } from '../../ui';
import { whoOf } from './api';
import * as api2 from './api2';
import { useMyCircles } from './hooks';
import { Passage } from './Passage';
import s from './circles.module.css';

export const SHARE_SHEET_ID = 'share-to-circle';

/** Reader verse menu, "Share to circle…": share the verse(s) with an optional comment, or make it the verse of the week. */
export default function ShareToCircleSheet({ start, end }: { start: number; end: number }) {
  const { user } = useAuth();
  const circles = useMyCircles();
  const [cid, setCid] = useState('');
  const [comment, setComment] = useState('');
  const [busy, setBusy] = useState(false);
  if (circles.loading) return <Spinner />;
  if (!user) return null;
  if (circles.data.length === 0) {
    return (
      <div className={s.form}>
        <p className={s.muted}>You are not in a circle yet.</p>
        <Button to="/circles" onClick={() => closeSheet(SHARE_SHEET_ID)}>
          Open circles
        </Button>
      </div>
    );
  }
  const chosen = cid || circles.data[0]!.id;
  const me = whoOf(user);
  const run = async (what: 'verse' | 'vow') => {
    setBusy(true);
    try {
      if (what === 'verse') await api2.shareVerse(chosen, me, start, end, comment);
      else await api2.setVerseOfWeek(chosen, me, start, end);
      toast(what === 'verse' ? 'Shared with the circle' : 'Verse of the week set', { kind: 'success' });
      closeSheet(SHARE_SHEET_ID);
    } catch (e) {
      toast(`Could not share: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className={s.form}>
      <Passage range={{ start, end }} max={6} />
      {circles.data.length > 1 && (
        <label className={s.field}>
          Circle
          <select className={s.input} value={chosen} onChange={(e) => setCid(e.target.value)}>
            {circles.data.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </select>
        </label>
      )}
      <label className={s.field}>
        Comment (optional)
        <textarea value={comment} maxLength={500} onChange={(e) => setComment(e.target.value)} />
      </label>
      <Button onClick={() => run('verse')} loading={busy} icon="share">
        Share {rangeLabel({ start, end })}
      </Button>
      <Button variant="tonal" onClick={() => run('vow')} disabled={busy} icon="star">
        Make it the verse of the week
      </Button>
    </div>
  );
}
