import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { applyRemote, editingLabel, editingNow, PRESENCE_BEAT_MS, type EditorState } from '../../lib/circles/merge';
import { localDay, timeAgo } from '../../lib/circles/model';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, IconButton, PageHeader, Segmented, Spinner } from '../../ui';
import { MarkdownView } from '../notes/MarkdownView';
import { whoOf, type Who } from './api';
import * as api2 from './api2';
import { useMembers } from './hooks';
import { usePresence, useSharedNote, useSharedNotes, type SharedNote } from './hooks2';
import { useNames } from './ui';
import s from './circles.module.css';

const SAVE_DELAY = 600;
const draftKey = (cid: string, nid: string) => `word.circles.draft.${cid}.${nid}`;

interface Draft {
  base: string;
  baseRev: number;
  text: string;
  title: string;
}
function loadDraft(cid: string, nid: string): Draft | null {
  try {
    const raw = localStorage.getItem(draftKey(cid, nid));
    return raw ? (JSON.parse(raw) as Draft) : null;
  } catch {
    return null;
  }
}
function storeDraft(cid: string, nid: string, d: Draft | null) {
  try {
    if (d) localStorage.setItem(draftKey(cid, nid), JSON.stringify(d));
    else localStorage.removeItem(draftKey(cid, nid));
  } catch {
    /* ignore */
  }
}

type Status = 'saved' | 'saving' | 'offline';

function Editor({ cid, nid, me, note, backTo }: { cid: string; nid: string; me: Who; note: SharedNote; backTo: string }) {
  // Editor state lives in refs so remote merges and saves never fight React batching.
  const draft = useRef(loadDraft(cid, nid)).current;
  const restored = draft !== null && draft.text !== draft.base;
  const sync = useRef({ base: restored ? draft.base : note.body, baseRev: restored ? draft.baseRev : note.rev });
  const [text, setTextState] = useState(restored ? draft.text : note.body);
  const [title, setTitle] = useState(restored ? draft.title : note.title);
  const textRef = useRef(text);
  const titleRef = useRef(title);
  const titleDirty = useRef(restored && draft.title !== note.title);
  const inflight = useRef(false);
  const again = useRef(false);
  const area = useRef<HTMLTextAreaElement>(null);
  const pendingSel = useRef<{ s: number; e: number } | null>(null);
  const [status, setStatus] = useState<Status>('saved');
  const [mode, setMode] = useState<'edit' | 'preview'>('edit');
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const retry = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);

  const setText = (v: string) => {
    textRef.current = v;
    setTextState(v);
  };

  const dirty = () => textRef.current !== sync.current.base || titleDirty.current;

  const persistDraft = () => {
    if (!dirty()) storeDraft(cid, nid, null);
    else storeDraft(cid, nid, { base: sync.current.base, baseRev: sync.current.baseRev, text: textRef.current, title: titleRef.current });
  };

  const save = useCallback(async () => {
    if (inflight.current) {
      again.current = true;
      return;
    }
    if (!dirty()) return;
    inflight.current = true;
    const sent = textRef.current;
    const sentTitle = titleRef.current;
    setStatus('saving');
    try {
      const res = await api2.saveNote(cid, nid, me, { baseRev: sync.current.baseRev, base: sync.current.base, local: sent }, titleDirty.current ? sentTitle : undefined);
      if (titleRef.current === sentTitle) titleDirty.current = false;
      // Reconcile: anything typed while the save was in flight, and anything merged in from others, is carried over.
      const el = area.current;
      const next = applyRemote(
        { base: sent, baseRev: sync.current.baseRev, text: textRef.current, selStart: el?.selectionStart ?? 0, selEnd: el?.selectionEnd ?? 0 },
        { rev: res.rev, body: res.body },
      );
      if (next) {
        sync.current = { base: next.base, baseRev: next.baseRev };
        if (next.text !== textRef.current) {
          pendingSel.current = { s: next.selStart, e: next.selEnd };
          setText(next.text);
        }
      }
      setStatus('saved');
    } catch (e) {
      setStatus('offline');
      clearTimeout(retry.current);
      retry.current = setTimeout(() => void save(), 5000);
      if (navigator.onLine && e instanceof Error && /deleted/.test(e.message)) toast(e.message, { kind: 'error' });
    } finally {
      inflight.current = false;
      persistDraft();
      if (again.current) {
        again.current = false;
        void save();
      }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [cid, nid, me.uid]);

  const schedule = () => {
    persistDraft();
    clearTimeout(timer.current);
    timer.current = setTimeout(() => void save(), SAVE_DELAY);
  };

  // Remote snapshots: merge into the editor, keeping the caret. Ignored while my own save is in flight (its result reconciles).
  useEffect(() => {
    if (inflight.current) return;
    const el = area.current;
    const next = applyRemote(
      { ...sync.current, text: textRef.current, selStart: el?.selectionStart ?? textRef.current.length, selEnd: el?.selectionEnd ?? textRef.current.length },
      { rev: note.rev, body: note.body },
    );
    if (!next) return;
    sync.current = { base: next.base, baseRev: next.baseRev };
    if (next.text !== textRef.current) {
      pendingSel.current = { s: next.selStart, e: next.selEnd };
      setText(next.text);
    }
    if (!titleDirty.current && note.title !== titleRef.current) {
      titleRef.current = note.title;
      setTitle(note.title);
    }
    if (dirty()) schedule();
    else persistDraft();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [note.rev, note.body, note.title]);

  useLayoutEffect(() => {
    const sel = pendingSel.current;
    const el = area.current;
    if (sel && el && document.activeElement === el) el.setSelectionRange(sel.s, sel.e);
    pendingSel.current = null;
  }, [text]);

  // Offline: retry when the connection returns. A restored draft saves on open.
  useEffect(() => {
    const online = () => void save();
    window.addEventListener('online', online);
    if (restored) void save();
    return () => window.removeEventListener('online', online);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Flush on leave.
  useEffect(
    () => () => {
      clearTimeout(timer.current);
      clearTimeout(retry.current);
      if (dirty()) void save();
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [],
  );

  // Presence: heartbeat every 20 s while open; deleted on close.
  const presence = usePresence(cid, nid);
  useEffect(() => {
    const beat = () => void api2.setPresence(cid, nid, me, document.visibilityState === 'visible').catch(() => undefined);
    beat();
    const id = setInterval(beat, PRESENCE_BEAT_MS);
    document.addEventListener('visibilitychange', beat);
    return () => {
      clearInterval(id);
      document.removeEventListener('visibilitychange', beat);
      void api2.clearPresence(cid, nid, me.uid).catch(() => undefined);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [cid, nid, me.uid]);
  const label = editingLabel(editingNow(presence, me.uid));

  return (
    <div className={s.editor}>
      <div className={s.actions}>
        <IconButton icon="arrow-left" label="Back to notes" to={backTo} />
        <Segmented
          label="Mode"
          size="sm"
          value={mode}
          onChange={setMode}
          options={[
            { value: 'edit', label: 'Edit' },
            { value: 'preview', label: 'Preview' },
          ]}
        />
        <span className={s.status} data-testid="note-status" data-state={status} role="status">
          {status === 'saved' ? 'Saved' : status === 'saving' ? 'Saving…' : 'Offline: will sync'}
        </span>
      </div>
      <input
        className={s.titleInput}
        aria-label="Title"
        value={title}
        maxLength={200}
        onChange={(e) => {
          titleRef.current = e.target.value;
          titleDirty.current = true;
          setTitle(e.target.value);
          schedule();
        }}
      />
      <div className={s.presence} aria-live="polite" data-testid="presence">
        {label}
      </div>
      {note.bookRef && (
        <div className={s.actions}>
          <Button
            size="sm"
            variant="tonal"
            icon="read"
            to={`/books/${note.bookRef.bookId}/${note.bookRef.section}${note.bookRef.start > 0 ? `?block=${note.bookRef.start}` : ''}`}
          >
            {note.bookRef.bookTitle || 'Book'} · §{note.bookRef.section + 1}
            {note.bookRef.start > 0 ? `, ¶${note.bookRef.start}` : ''}
          </Button>
        </div>
      )}
      {mode === 'edit' ? (
        <textarea
          ref={area}
          className={s.body}
          aria-label="Shared note body"
          value={text}
          onChange={(e) => {
            setText(e.target.value);
            schedule();
          }}
        />
      ) : (
        <Card variant="surface">
          <MarkdownView md={text} />
        </Card>
      )}
    </div>
  );
}

/** /circles/:cid/notes/:nid */
export function SharedNotePage() {
  const { cid = '', nid = '' } = useParams();
  const { user } = useAuth();
  const { note, loading, error } = useSharedNote(cid, nid);
  if (!user) return null;
  if (loading) {
    return (
      <div className={s.center}>
        <Spinner />
      </div>
    );
  }
  if (!note) {
    return (
      <EmptyState
        icon="notes"
        title={error ? 'Could not open this note' : 'Note not found'}
        description={error?.message}
        action={<Button to={`/circles/${cid}/notes`}>Back to notes</Button>}
      />
    );
  }
  return <Editor key={nid} cid={cid} nid={nid} me={whoOf(user)} note={note} backTo={`/circles/${cid}/notes`} />;
}

const KIND_LABEL: Record<string, string> = { note: 'Note', meeting: 'Meeting', journal: 'Journal' };

export function NoteRow({ cid, n, names }: { cid: string; n: SharedNote; names: ReadonlyMap<string, string> }) {
  return (
    <li>
      <Card to={`/circles/${cid}/notes/${n.id}`} data-testid="shared-note">
        <span className={s.row}>
          <span className={s.grow}>
            <span className={s.title}>{n.title || 'Untitled'}</span>
            <span className={s.muted} style={{ display: 'block' }}>
              {KIND_LABEL[n.kind] ?? 'Note'}
              {n.bookRef ? ` · ${n.bookRef.bookTitle || 'Book'} §${n.bookRef.section + 1}` : ''} · {names.get(n.updatedBy) ?? 'Former member'} · {timeAgo(n.updatedMs)}
            </span>
          </span>
        </span>
      </Card>
    </li>
  );
}

/** /circles/:cid/notes */
export function SharedNotesPage() {
  const { cid = '' } = useParams();
  const { user } = useAuth();
  const navigate = useNavigate();
  const notes = useSharedNotes(cid);
  const members = useMembers(cid);
  const names = useNames(members.data);
  const [busy, setBusy] = useState(false);
  if (!user) return null;
  const me = whoOf(user);
  const create = async () => {
    setBusy(true);
    try {
      const id = await api2.createNote(cid, me, { title: 'Untitled note', kind: 'note' });
      navigate(`/circles/${cid}/notes/${id}`);
    } catch (e) {
      toast(`Could not create the note: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className={s.page}>
      <PageHeader title="Shared notes" subtitle="Everyone edits together, live" actions={<IconButton icon="arrow-left" label="Back to circle" to={`/circles/${cid}`} />} />
      <div className={s.actions}>
        <Button icon="plus" size="sm" onClick={create} loading={busy}>
          New note
        </Button>
        <Button size="sm" variant="tonal" to={`/circles/${cid}/journal`}>
          Today&apos;s journal
        </Button>
      </div>
      {notes.loading ? (
        <Spinner />
      ) : notes.data.length === 0 ? (
        <EmptyState icon="notes" title="No shared notes yet" description="Start one and invite everyone to write in it." />
      ) : (
        <ul className={s.list}>
          {notes.data.map((n) => (
            <NoteRow key={n.id} cid={cid} n={n} names={names} />
          ))}
        </ul>
      )}
    </div>
  );
}

/** /circles/:cid/journal: ensures today's `journal-YYYY-MM-DD` note exists, then opens it (couples devotion, C3). */
export function JournalRedirect() {
  const { cid = '' } = useParams();
  const { user } = useAuth();
  const navigate = useNavigate();
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    if (!user) return;
    const day = localDay();
    api2
      .ensureNote(cid, api2.journalId(day), whoOf(user), { title: `Journal ${day}`, kind: 'journal', day })
      .then(() => navigate(`/circles/${cid}/notes/${api2.journalId(day)}`, { replace: true }))
      .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)));
  }, [cid, user, navigate]);
  if (error) return <EmptyState icon="cloud-off" title="Could not open today's journal" description={error} action={<Link to={`/circles/${cid}`}>Back</Link>} />;
  return (
    <div className={s.center}>
      <Spinner />
    </div>
  );
}
