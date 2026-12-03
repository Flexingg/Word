import { useState } from 'react';
import { Button, Chip, Sheet } from '../../ui';
import { DAY_LABELS, EVERY_DAY, WEEKDAYS, describeReminder, fromTimeInput, toTimeInput, type Group, type Person, type Reminder } from '../../lib/prayer/model';
import { isoDay } from '../../lib/notes/filters';
import s from './prayer.module.css';

export function PersonSheet({
  person,
  groups,
  onClose,
  onSave,
  onDelete,
  onAddGroup,
  addPrayerTo,
}: {
  person?: Person | undefined;
  groups: readonly Group[];
  onClose: () => void;
  onSave: (name: string, note: string, groupIds: string[]) => void;
  onDelete?: () => void;
  onAddGroup: (name: string) => string | undefined;
  addPrayerTo?: string;
}) {
  const [name, setName] = useState(person?.name ?? '');
  const [note, setNote] = useState(person?.note ?? '');
  const [sel, setSel] = useState<string[]>(person?.groupIds ?? []);
  const [newGroup, setNewGroup] = useState('');
  const toggle = (id: string) => setSel((c) => (c.includes(id) ? c.filter((x) => x !== id) : [...c, id]));
  return (
    <Sheet open onClose={onClose} title={person ? 'Edit person' : 'New person'}>
      <form
        className={s.sheetBody}
        onSubmit={(e) => {
          e.preventDefault();
          if (name.trim()) onSave(name, note, sel);
        }}
      >
        <label className={s.field}>
          Name
          <input value={name} onChange={(e) => setName(e.target.value)} autoFocus />
        </label>
        <label className={s.field}>
          Note
          <textarea rows={3} value={note} onChange={(e) => setNote(e.target.value)} />
        </label>
        <div className={s.field} role="group" aria-label="Groups">
          Groups
          <div className={s.chipRow}>
            {groups.map((g) => (
              <Chip key={g.id} selected={sel.includes(g.id)} onClick={() => toggle(g.id)}>{g.name}</Chip>
            ))}
          </div>
          <div className={s.inline}>
            <input value={newGroup} onChange={(e) => setNewGroup(e.target.value)} placeholder="New group" aria-label="New group name" />
            <Button
              variant="tonal"
              size="sm"
              disabled={!newGroup.trim()}
              onClick={() => {
                const id = onAddGroup(newGroup);
                if (id) setSel((c) => [...c, id]);
                setNewGroup('');
              }}
            >
              Add group
            </Button>
          </div>
        </div>
        <Button type="submit" disabled={!name.trim()}>Save person</Button>
        {addPrayerTo && <Button variant="tonal" to={`/prayer/new?personId=${addPrayerTo}`} icon="plus">Add prayer for {person?.name}</Button>}
        {onDelete && <Button variant="danger" icon="trash" onClick={onDelete}>Delete person</Button>}
      </form>
    </Sheet>
  );
}

export function GroupsSheet({
  groups,
  onClose,
  onAdd,
  onRename,
  onDelete,
}: {
  groups: readonly Group[];
  onClose: () => void;
  onAdd: (name: string) => void;
  onRename: (g: Group, name: string) => void;
  onDelete: (g: Group) => void;
}) {
  const [name, setName] = useState('');
  return (
    <Sheet open onClose={onClose} title="Groups">
      <div className={s.sheetBody}>
        {groups.length === 0 && <p className={s.muted}>Groups gather people you pray for, such as Family or Church.</p>}
        {groups.map((g) => (
          <div key={g.id} className={s.inline}>
            <input aria-label={`Rename ${g.name}`} defaultValue={g.name} onBlur={(e) => e.target.value.trim() !== g.name && onRename(g, e.target.value)} />
            <Button variant="ghost" size="sm" icon="trash" aria-label={`Delete group ${g.name}`} onClick={() => onDelete(g)} />
          </div>
        ))}
        <form
          className={s.inline}
          onSubmit={(e) => {
            e.preventDefault();
            onAdd(name);
            setName('');
          }}
        >
          <input value={name} onChange={(e) => setName(e.target.value)} placeholder="New group" aria-label="New group" />
          <Button type="submit" variant="tonal" size="sm" disabled={!name.trim()}>Add group</Button>
        </form>
      </div>
    </Sheet>
  );
}

export function AnswerSheet({ initialNote, initialAt, onClose, onSave }: { initialNote: string; initialAt?: number | undefined; onClose: () => void; onSave: (note: string, at: number) => void }) {
  const [note, setNote] = useState(initialNote);
  const [date, setDate] = useState(isoDay(initialAt ? new Date(initialAt) : new Date()));
  return (
    <Sheet open onClose={onClose} title="Mark answered">
      <form
        className={s.sheetBody}
        onSubmit={(e) => {
          e.preventDefault();
          const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
          const now = new Date();
          const base = m ? new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]), now.getHours(), now.getMinutes()) : now;
          onSave(note, base.getTime());
        }}
      >
        <label className={s.field}>
          How was it answered?
          <textarea rows={4} value={note} onChange={(e) => setNote(e.target.value)} autoFocus />
        </label>
        <label className={s.field}>
          Answered on
          <input type="date" value={date} max={isoDay()} onChange={(e) => setDate(e.target.value)} />
        </label>
        <Button type="submit" icon="check">Save answer</Button>
      </form>
    </Sheet>
  );
}

export function ReminderSheet({ initial, onClose, onSave }: { initial?: Reminder | undefined; onClose: () => void; onSave: (r: Reminder) => void }) {
  const [time, setTime] = useState(toTimeInput(initial?.minuteOfDay ?? 7 * 60));
  const [once, setOnce] = useState(initial ? initial.days === 0 : false);
  const [days, setDays] = useState(initial && initial.days !== 0 ? initial.days : EVERY_DAY);
  const [date, setDate] = useState(initial?.date ?? isoDay());
  const minute = fromTimeInput(time);
  const draft: Reminder | undefined = minute === undefined ? undefined : once ? { minuteOfDay: minute, days: 0, date, enabled: initial?.enabled ?? true } : { minuteOfDay: minute, days, enabled: initial?.enabled ?? true };
  return (
    <Sheet open onClose={onClose} title={initial ? 'Edit reminder' : 'New reminder'}>
      <form
        className={s.sheetBody}
        onSubmit={(e) => {
          e.preventDefault();
          if (draft && (draft.days !== 0 || draft.date)) onSave(draft);
        }}
      >
        <label className={s.field}>
          Time
          <input type="time" value={time} onChange={(e) => setTime(e.target.value)} />
        </label>
        <div className={s.chipRow} role="group" aria-label="Repeat">
          <Chip selected={!once && days === EVERY_DAY} onClick={() => { setOnce(false); setDays(EVERY_DAY); }}>Every day</Chip>
          <Chip selected={!once && days === WEEKDAYS} onClick={() => { setOnce(false); setDays(WEEKDAYS); }}>Weekdays</Chip>
          <Chip selected={once} onClick={() => setOnce(true)}>Once</Chip>
        </div>
        {once ? (
          <label className={s.field}>
            Date
            <input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
          </label>
        ) : (
          <div className={s.chipRow} role="group" aria-label="Days">
            {DAY_LABELS.map((d, i) => (
              <Chip key={d} selected={(days & (1 << i)) !== 0} onClick={() => setDays((c) => c ^ (1 << i))}>{d}</Chip>
            ))}
          </div>
        )}
        {draft && <p className={s.muted}>{describeReminder(draft)}</p>}
        <Button type="submit" disabled={!draft || (!once && days === 0)}>Save reminder</Button>
      </form>
    </Sheet>
  );
}
