import { useState } from 'react';
import { Button, Chip, Sheet } from '../../ui';
import { DAY_LABELS, EVERY_DAY, WEEKDAYS, describeReminder, fromTimeInput, toTimeInput, type Group, type Person, type Reminder } from '../../lib/prayer/model';
import { isoDay } from '../../lib/notes/filters';
import s from './prayer.module.css';

export function PersonSheet({
  person,
  initialGroupId,
  groups,
  onClose,
  onSave,
  onDelete,
  onAddGroup,
  addPrayerTo,
}: {
  initialGroupId?: string | undefined;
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
  const [sel, setSel] = useState<string[]>(person?.groupIds ?? (initialGroupId ? [initialGroupId] : []));
  const [newGroup, setNewGroup] = useState('');
  const [confirm, setConfirm] = useState(false);
  if (confirm && person && onDelete) return (
    <Sheet open title={`Delete ${person.name}?`} onClose={() => setConfirm(false)}>
      <div className={s.sheetBody}>
        <p>Their note and group memberships will be removed. Their prayers, answers and reminders will stay in your prayer list.</p>
        <Button variant="danger" onClick={onDelete}>Confirm deletion</Button>
        <Button variant="ghost" onClick={() => setConfirm(false)}>Cancel</Button>
      </div>
    </Sheet>
  );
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
                const id = groups.find((g) => g.name.toLowerCase() === newGroup.trim().toLowerCase())?.id ?? onAddGroup(newGroup);
                if (id && !sel.includes(id)) setSel((c) => [...c, id]);
                setNewGroup('');
              }}
            >
              Add group
            </Button>
          </div>
        </div>
        <Button type="submit" disabled={!name.trim()}>Save person</Button>
        {addPrayerTo && <Button variant="tonal" to={`/prayer/new?personId=${addPrayerTo}`} icon="plus">Add prayer for {person?.name}</Button>}
        {onDelete && <Button variant="danger" icon="trash" onClick={() => setConfirm(true)}>Delete person</Button>}
      </form>
    </Sheet>
  );
}

export function GroupsSheet({ groups, people, onClose, onAdd, onRename, onDelete, onMembers }: {
  groups: readonly Group[];
  people: readonly Person[];
  onClose: () => void;
  onAdd: (name: string) => void;
  onRename: (g: Group, name: string) => void;
  onDelete: (g: Group) => void;
  onMembers: (id: string, changes: Map<string, boolean>) => void;
}) {
  const [name, setName] = useState('');
  const [editing, setEditing] = useState<string>();
  const [draft, setDraft] = useState('');
  const [managing, setManaging] = useState<string>();
  const [deleting, setDeleting] = useState<string>();
  const group = groups.find((g) => g.id === managing);
  const removing = groups.find((g) => g.id === deleting);
  const valid = (value: string, id?: string) => !!value.trim() &&
    !groups.some((g) => g.id !== id && g.name.toLowerCase() === value.trim().toLowerCase());

  if (group) return <MembersSheet group={group} people={people} onClose={() => setManaging(undefined)} onMembers={onMembers} />;
  if (removing) return (
    <Sheet open title={`Delete ${removing.name}?`} onClose={() => setDeleting(undefined)}>
      <div className={s.sheetBody}>
        <p>Everyone in this group and all their prayers will stay on your list.</p>
        <Button variant="danger" onClick={() => { onDelete(removing); setDeleting(undefined); }}>Delete group</Button>
        <Button variant="ghost" onClick={() => setDeleting(undefined)}>Cancel</Button>
      </div>
    </Sheet>
  );
  return (
    <Sheet open onClose={onClose} title="Groups">
      <div className={s.sheetBody}>
        {groups.length === 0 && <p className={s.muted}>Groups gather people you pray for, such as Family or Church.</p>}
        {groups.map((g) => (
          <div key={g.id} className={s.block}>
            {editing === g.id ? (
              <form className={s.inline} onSubmit={(e) => {
                e.preventDefault();
                if (valid(draft, g.id)) { onRename(g, draft); setEditing(undefined); }
              }}>
                <input aria-label={`Rename ${g.name}`} autoFocus value={draft} onChange={(e) => setDraft(e.target.value)} />
                <Button type="submit" size="sm" disabled={!valid(draft, g.id)}>Save</Button>
                <Button size="sm" variant="ghost" onClick={() => setEditing(undefined)}>Cancel</Button>
              </form>
            ) : (
              <div className={s.inline}>
                <strong className={s.cardMain}>{g.name}</strong>
                <Button variant="ghost" size="sm" aria-label={`Rename ${g.name}`} onClick={() => { setEditing(g.id); setDraft(g.name); }}>Rename</Button>
                <Button variant="ghost" size="sm" icon="trash" aria-label={`Delete group ${g.name}`} onClick={() => setDeleting(g.id)} />
              </div>
            )}
            <Button variant="tonal" size="sm" onClick={() => setManaging(g.id)}>
              Manage members ({people.filter((p) => p.groupIds.includes(g.id)).length})
            </Button>
          </div>
        ))}
        <form className={s.inline} onSubmit={(e) => {
          e.preventDefault();
          if (valid(name)) { onAdd(name); setName(''); }
        }}>
          <input value={name} onChange={(e) => setName(e.target.value)} placeholder="New group" aria-label="New group" />
          <Button type="submit" variant="tonal" size="sm" disabled={!valid(name)}>Add group</Button>
        </form>
        {name.trim() && !valid(name) && <span className={s.muted}>This group already exists.</span>}
      </div>
    </Sheet>
  );
}

function MembersSheet({ group, people, onClose, onMembers }: {
  group: Group;
  people: readonly Person[];
  onClose: () => void;
  onMembers: (id: string, changes: Map<string, boolean>) => void;
}) {
  const [query, setQuery] = useState('');
  const [changes, setChanges] = useState(new Map<string, boolean>());
  const selected = (p: Person) => changes.get(p.id) ?? p.groupIds.includes(group.id);
  const visible = people.filter((p) => p.name.toLowerCase().includes(query.trim().toLowerCase()));
  return (
    <Sheet open title={group.name} onClose={onClose}>
      <div className={s.sheetBody}>
        <div className={s.search}>
          <input type="search" aria-label="Find members" placeholder="Search people" value={query} onChange={(e) => setQuery(e.target.value)} />
        </div>
        <span className={s.muted}>{people.filter(selected).length} selected</span>
        <div className={s.members}>
          {!visible.length && <p>{people.length ? 'No matching people.' : 'Add someone on the People tab first.'}</p>}
          {visible.map((p) => (
            <label className={s.member} key={p.id}>
              <input type="checkbox" checked={selected(p)} onChange={(e) => {
                const next = new Map(changes);
                if (e.target.checked === p.groupIds.includes(group.id)) next.delete(p.id);
                else next.set(p.id, e.target.checked);
                setChanges(next);
              }} />
              {p.name}
            </label>
          ))}
        </div>
        <Button disabled={!changes.size} onClick={() => { onMembers(group.id, changes); onClose(); }}>Save members</Button>
        <Button variant="ghost" onClick={onClose}>Cancel</Button>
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
