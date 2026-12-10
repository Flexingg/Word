import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router';
import { Button, IconButton, Spinner, SyncBadge } from '../../ui';
import { toast } from '../../lib/stores';
import { useWriter, type PrayerData } from '../../data';
import { describeReminder, nextReminder, parsePassage, passageLabel, type Passage, type Prayer, type Reminder } from '../../lib/prayer/model';
import { PassageCard } from './PassageText';
import { AnswerSheet, PersonSheet, ReminderSheet } from './Sheets';
import { blankPrayer, usePrayerActions, usePrayerData } from './data';
import s from './prayer.module.css';

const SAVE_DELAY = 600;
const SharePrayerToCircle = lazy(() => import('../circles/SharePrayer'));

interface Form {
  title: string;
  details: string;
  personId?: string | undefined;
  groupId?: string | undefined;
}
type Extra = Pick<PrayerData, 'status' | 'answeredAt' | 'answerNote' | 'prayedCount' | 'lastPrayed' | 'verses' | 'reminders'>;

export function PrayerEditor() {
  const { id: routeId } = useParams();
  const { index, loading } = usePrayerData();
  if (routeId && loading) return <Spinner />;
  const existing = routeId ? index.all.find((p) => p.id === routeId) : undefined;
  if (routeId && !existing) {
    return (
      <div className={s.page}>
        <p className={s.muted}>This prayer no longer exists.</p>
        <Button to="/prayer" variant="tonal">Back to prayers</Button>
      </div>
    );
  }
  return <Editor key={routeId ?? 'new'} routeId={routeId ?? null} existing={existing} />;
}

function Editor({ routeId, existing }: { routeId: string | null; existing: Prayer | undefined }) {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const { index, fromCache, hasPendingWrites } = usePrayerData();
  const actions = usePrayerActions(index);
  const writer = useWriter('prayers');
  const [id] = useState(() => routeId ?? crypto.randomUUID());

  const personParam = params.get('personId') ?? undefined;
  const groupParam = personParam ? undefined : (params.get('groupId') ?? undefined);
  const [form, setForm] = useState<Form>({
    title: existing?.title ?? '',
    details: existing?.details ?? '',
    personId: existing ? existing.personId : personParam,
    groupId: existing ? existing.groupId : groupParam,
  });
  const live: Prayer | undefined = index.all.find((p) => p.id === id) ?? existing;
  const [extra, setExtra] = useState<Extra>(() => pickExtra(existing));
  const extraRef = useRef(extra);
  extraRef.current = extra;
  const formRef = useRef(form);
  formRef.current = form;
  const persisted = useRef(routeId !== null);
  /** Resolves when the create write is acknowledged: later patches wait for it (a patch cannot precede its create). */
  const created = useRef<Promise<unknown>>(Promise.resolve());
  const inflight = useRef(0);
  const dirty = useRef(false);
  const deleted = useRef(false);
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const [saving, setSaving] = useState(false);
  const [passageInput, setPassageInput] = useState('');
  const [passageError, setPassageError] = useState<string | null>(null);
  const [sheet, setSheet] = useState<'answer' | 'person' | { reminder: number | null } | null>(null);

  // Follow server changes to the fields this screen does not edit by typing.
  useEffect(() => {
    if (live && !live.pending && inflight.current === 0) setExtra(pickExtra(live));
  }, [live]);

  const persist = useCallback((): boolean => {
    clearTimeout(timer.current);
    if (deleted.current) return false;
    const f = formRef.current;
    if (!f.title.trim()) return false;
    if (!persisted.current) {
      persisted.current = true;
      dirty.current = false;
      setSaving(false);
      const done = writer.put(blankPrayer({ title: f.title.trim(), details: f.details.trim(), ...(f.personId ? { personId: f.personId } : {}), ...(f.groupId ? { groupId: f.groupId } : {}), ...extraRef.current }), id).done;
      created.current = done.catch(() => undefined);
      done.catch((e: unknown) => toast(`Save failed: ${String(e)}`, { kind: 'error' }));
      return true;
    }
    if (dirty.current) {
      dirty.current = false;
      setSaving(false);
      const patch = { title: f.title.trim(), details: f.details.trim(), personId: f.personId, groupId: f.groupId };
      writer.patch(id, patch).catch((e: unknown) => toast(`Save failed: ${String(e)}`, { kind: 'error' }));
    }
    return true;
  }, [writer, id]);

  const edit = (patch: Partial<Form>) => {
    setForm((p) => {
      const n = { ...p, ...patch };
      formRef.current = n;
      return n;
    });
    dirty.current = true;
    setSaving(true);
    clearTimeout(timer.current);
    timer.current = setTimeout(persist, SAVE_DELAY);
  };

  useEffect(() => {
    const hide = () => persist();
    window.addEventListener('pagehide', hide);
    return () => {
      window.removeEventListener('pagehide', hide);
      persist();
    };
  }, [persist]);

  /** Makes sure the doc exists before linking things to it; false (with a hint) while it has no title. */
  function ensureSaved(): boolean {
    if (!formRef.current.title.trim()) {
      toast("Write what you're praying for first");
      return false;
    }
    return true;
  }

  function patchExtra(p: Partial<Extra>) {
    const next = { ...extraRef.current, ...p };
    extraRef.current = next;
    setExtra(next);
    if (!persisted.current) {
      persist(); // creates the doc with these fields included
      return;
    }
    persist(); // flush pending text edits first so the writes stay ordered
    inflight.current++;
    // Not chained on the create's server ack (it never arrives offline); the SDK keeps local writes ordered.
    writer
      .patch(id, p)
      .catch((e: unknown) => toast(`Save failed: ${String(e)}`, { kind: 'error' }))
      .finally(() => {
        inflight.current--;
      });
  }

  function addPassage() {
    const p = parsePassage(passageInput);
    if (!p) return setPassageError(`Couldn't find "${passageInput.trim()}". Try e.g. Philippians 4:6-7.`);
    setPassageError(null);
    if (!ensureSaved()) return;
    if (!extraRef.current.verses.some((v) => v.start === p.start && v.end === p.end)) patchExtra({ verses: [...extraRef.current.verses, p] });
    setPassageInput('');
  }
  const removePassage = (p: Passage) => ensureSaved() && patchExtra({ verses: extraRef.current.verses.filter((v) => v.start !== p.start || v.end !== p.end) });

  function prayed() {
    if (!ensureSaved()) return;
    const e = extraRef.current;
    patchExtra({ prayedCount: e.prayedCount + 1, lastPrayed: Date.now() });
    toast('Prayed', { kind: 'success', duration: 2000 });
  }

  function saveReminder(r: Reminder, at: number | null) {
    if (!ensureSaved()) return;
    const list = [...extraRef.current.reminders];
    if (at === null) list.push(r);
    else list[at] = r;
    patchExtra({ reminders: list });
    setSheet(null);
  }

  function remove() {
    clearTimeout(timer.current);
    deleted.current = true;
    if (persisted.current) {
      void writer.remove(id);
      toast('Prayer deleted', {
        action: { label: 'Undo', onClick: () => void writer.put(blankPrayer({ title: formRef.current.title.trim(), details: formRef.current.details.trim(), ...(formRef.current.personId ? { personId: formRef.current.personId } : {}), ...(formRef.current.groupId ? { groupId: formRef.current.groupId } : {}), ...extraRef.current }), id) },
        duration: 6000,
      });
    }
    navigate('/prayer', { replace: true });
  }

  const answered = extra.status === 'answered';
  const who = form.personId ? `person:${form.personId}` : form.groupId ? `group:${form.groupId}` : 'me';
  const sorted = useMemo(() => extra.reminders.map((r, i) => ({ r, i })), [extra.reminders]);

  return (
    <div className={s.page}>
      <div className={s.editorBar}>
        <IconButton icon="close" label="Back to prayers" to="/prayer" />
        <span className={s.grow} />
        {saving && <span className={s.muted} aria-live="polite">Saving…</span>}
        <SyncBadge fromCache={fromCache} hasPendingWrites={hasPendingWrites || saving} />
        <IconButton icon="trash" label="Delete prayer" onClick={remove} />
      </div>

      <input className={s.titleInput} aria-label="Prayer title" placeholder="What are you praying for?" value={form.title} maxLength={500} onChange={(e) => edit({ title: e.target.value })} />
      <label className={s.field}>
        Details
        <textarea rows={4} aria-label="Details" value={form.details} onChange={(e) => edit({ details: e.target.value })} />
      </label>

      <label className={s.field}>
        Praying for
        <select
          aria-label="Praying for"
          value={who}
          onChange={(e) => {
            const v = e.target.value;
            if (v === 'new-person') return setSheet('person');
            if (v === 'me') edit({ personId: undefined, groupId: undefined });
            else if (v.startsWith('person:')) edit({ personId: v.slice(7), groupId: undefined });
            else edit({ personId: undefined, groupId: v.slice(6) });
          }}
        >
          <option value="me">Me</option>
          {index.people.length > 0 && (
            <optgroup label="People">
              {index.people.map((p) => <option key={p.id} value={`person:${p.id}`}>{p.name}</option>)}
            </optgroup>
          )}
          {index.groups.length > 0 && (
            <optgroup label="Whole group">
              {index.groups.map((g) => <option key={g.id} value={`group:${g.id}`}>{g.name}</option>)}
            </optgroup>
          )}
          <option value="new-person">New person…</option>
        </select>
      </label>

      <section className={s.block} aria-label="Scripture">
        <h2 className={s.blockTitle}>Scripture</h2>
        {extra.verses.map((p) => (
          <PassageCard key={`${p.start}-${p.end}`} passage={p} onRemove={() => removePassage(p)} />
        ))}
        <form className={s.inline} onSubmit={(e) => { e.preventDefault(); addPassage(); }}>
          <input aria-label="Add scripture" placeholder="Philippians 4:6-7" value={passageInput} onChange={(e) => { setPassageInput(e.target.value); setPassageError(null); }} />
          <Button type="submit" variant="tonal" icon="plus" disabled={!passageInput.trim()}>Add</Button>
        </form>
        {passageError && <p className={s.error} role="alert">{passageError}</p>}
        {passageInput.trim() && !passageError && parsePassage(passageInput) && <p className={s.muted}>{passageLabel(parsePassage(passageInput)!)}</p>}
      </section>

      <section className={s.block} aria-label="Prayed">
        <h2 className={s.blockTitle}>Prayer</h2>
        <p className={s.muted} data-testid="prayed-count">
          {extra.prayedCount > 0 ? `Prayed ${extra.prayedCount} ${extra.prayedCount === 1 ? 'time' : 'times'}` : 'Not prayed yet'}
          {extra.lastPrayed ? ` · last ${new Date(extra.lastPrayed).toLocaleDateString([], { month: 'short', day: 'numeric' })}` : ''}
        </p>
        <div className={s.actions}>
          {!answered && <Button icon="check" onClick={prayed}>Prayed</Button>}
          {answered ? (
            <Button variant="tonal" onClick={() => { if (ensureSaved()) patchExtra({ status: 'active', answeredAt: undefined }); }}>Reopen</Button>
          ) : (
            <Button variant="tonal" icon="sparkle" onClick={() => ensureSaved() && setSheet('answer')}>Mark answered</Button>
          )}
          <Suspense fallback={null}>
            <SharePrayerToCircle prayerId={id} title={form.title} details={form.details} forWhom={form.personId ? index.people.find((p) => p.id === form.personId)?.name : undefined} />
          </Suspense>
        </div>
        {answered && (
          <div className={s.answerBox} data-testid="answer">
            <strong>Answered{extra.answeredAt ? ` ${new Date(extra.answeredAt).toLocaleDateString([], { year: 'numeric', month: 'short', day: 'numeric' })}` : ''}</strong>
            {extra.answerNote && <p>{extra.answerNote}</p>}
            <button type="button" className={s.linkBtn} onClick={() => setSheet('answer')}>Edit answer</button>
          </div>
        )}
      </section>

      <section className={s.block} aria-label="Reminders">
        <h2 className={s.blockTitle}>Reminders</h2>
        {sorted.length === 0 && <p className={s.muted}>No reminders.</p>}
        {sorted.map(({ r, i }) => {
          const nxt = r.enabled ? nextReminder(r, Date.now()) : undefined;
          return (
            <div key={i} className={s.reminder} data-testid="reminder">
              <label className={s.reminderMain}>
                <input type="checkbox" checked={r.enabled} onChange={() => saveReminder({ ...r, enabled: !r.enabled }, i)} aria-label={`Enabled: ${describeReminder(r)}`} />
                <span>
                  {describeReminder(r)}
                  {nxt && <span className={s.muted}> · next {new Date(nxt).toLocaleString([], { weekday: 'short', hour: 'numeric', minute: '2-digit' })}</span>}
                </span>
              </label>
              <button type="button" className={s.linkBtn} onClick={() => setSheet({ reminder: i })}>Edit</button>
              <button type="button" className={s.linkBtn} aria-label={`Delete reminder ${describeReminder(r)}`} onClick={() => patchExtra({ reminders: extra.reminders.filter((_, k) => k !== i) })}>Delete</button>
            </div>
          );
        })}
        <Button variant="tonal" size="sm" icon="clock" onClick={() => setSheet({ reminder: null })}>Add reminder</Button>
        <p className={s.hint}>Reminders sync with your Android app, which delivers the notifications. The web app cannot notify you while it is closed: here they appear as a banner (and a notification, if you allow them) while Word is open or when you open it again, and on the Pray now list.</p>
      </section>

      {sheet === 'answer' && (
        <AnswerSheet
          initialNote={extra.answerNote}
          initialAt={extra.answeredAt}
          onClose={() => setSheet(null)}
          onSave={(note, at) => {
            patchExtra({ status: 'answered', answerNote: note.trim(), answeredAt: at });
            setSheet(null);
          }}
        />
      )}
      {sheet === 'person' && (
        <PersonSheet
          groups={index.groups}
          onClose={() => setSheet(null)}
          onAddGroup={actions.addGroup}
          onSave={(name, note, g) => {
            const pid = actions.savePerson(undefined, name, note, g);
            edit({ personId: pid, groupId: undefined });
            setSheet(null);
          }}
        />
      )}
      {sheet && typeof sheet === 'object' && (
        <ReminderSheet
          initial={sheet.reminder === null ? undefined : extra.reminders[sheet.reminder]}
          onClose={() => setSheet(null)}
          onSave={(r) => saveReminder(r, sheet.reminder)}
        />
      )}
    </div>
  );
}

function pickExtra(p: Prayer | undefined): Extra {
  return {
    status: p?.status ?? 'active',
    answerNote: p?.answerNote ?? '',
    prayedCount: p?.prayedCount ?? 0,
    verses: p?.verses ?? [],
    reminders: p?.reminders ?? [],
    ...(p?.answeredAt !== undefined ? { answeredAt: p.answeredAt } : {}),
    ...(p?.lastPrayed !== undefined ? { lastPrayed: p.lastPrayed } : {}),
  };
}
