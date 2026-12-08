import { useState } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { rangeLabel, scheduleItemFromText } from '../../lib/circles/extras';
import type { Circle } from '../../lib/circles/model';
import { toast } from '../../lib/stores';
import { Button, Card } from '../../ui';
import { whoOf } from './api';
import { setVerseOfWeek } from './api2';
import { Passage } from './Passage';
import s from './circles.module.css';

/** C4: the circle's verse of the week, with a field to set a new one by reference. */
export function VerseOfWeekCard({ circle }: { circle: Circle }) {
  const { user } = useAuth();
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const vow = circle.verseOfWeek;
  const set = async () => {
    if (!user) return;
    const item = scheduleItemFromText(text, 1);
    if (!item) return toast(`I could not read "${text}" as a verse.`, { kind: 'error' });
    setBusy(true);
    try {
      await setVerseOfWeek(circle.id, whoOf(user), item.start, item.end);
      setText('');
    } catch (e) {
      toast(`Could not set the verse: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  };
  return (
    <Card variant="gold" className={s.vow} data-testid="verse-of-week">
      <h2 className={s.sectionTitle}>Verse of the week</h2>
      {vow ? <Passage range={vow} /> : <span className={s.muted}>No verse yet. Set one below or from the reader&apos;s verse menu.</span>}
      <form
        className={s.inline}
        onSubmit={(e) => {
          e.preventDefault();
          void set();
        }}
      >
        <input className={s.input} aria-label="Set the verse of the week" placeholder={vow ? `Change it, e.g. Psalm 23:1 (now ${rangeLabel(vow)})` : 'e.g. Psalm 23:1-3'} value={text} onChange={(e) => setText(e.target.value)} />
        <Button type="submit" size="sm" variant="tonal" loading={busy} disabled={!text.trim()}>
          Set
        </Button>
      </form>
    </Card>
  );
}
