import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router';
import { Button, Chip, IconButton, Segmented, Sheet, Spinner, SyncBadge } from '../../ui';
import { toast } from '../../lib/stores';
import { useCollection, useNotes, useWriter, type NoteData, type NoteKind } from '../../data';
import { NOTE_KINDS } from '../../data/schema';
import { BODY_MAX, TAGS_MAX, TITLE_MAX } from '../../data/noteModel';
import { parseReference, readPath, refRange, decodeVerseId } from '../../lib/bible';
import * as Edit from '../../lib/notes/edit';
import { dayTitle, KIND_LABELS, refLabelOf, tagCounts } from '../../lib/notes/filters';
import { toggleTask } from '../../lib/notes/markdown';
import { chapterCount, detached, linkPicks, tagPicks, type WikiPick } from '../../lib/notes/passage';
import * as W from '../../lib/notes/wikiSyntax';
import * as RefText from '../../lib/notes/refText';
import { tryExpand } from '../../lib/notes/shorthand';
import { insertAtCursor, insertBelow, quote, typedReferenceAt } from '../../lib/notes/verseInsert';
import { versesInRange } from '../../lib/notes/verses';
import { MarkdownView } from './MarkdownView';
import { Backlinks, PassageSheet, PickBar, RenameBanner, usePassageQuote } from './WikiEditorParts';
import { headingSlug } from '../../lib/notes/wikiSyntax';
import { useWikiIndex } from './useWiki';
import { CameraGlyph, MicGlyph, SlideScanSheet, TranscriptDrawer, useTranscriber } from './Transcribe';
import { noteSnippet } from '../../lib/notes/transcript';
import t from './transcribe.module.css';
import s from './notes.module.css';

const SAVE_DELAY = 700;

interface Fields {
  kind: NoteKind;
  title: string;
  body: string;
  tags: string[];
  anchorStart?: number;
  anchorEnd?: number;
  bookId?: string;
  bookTitle?: string;
  bookSection?: number;
  bookStart?: number;
  bookEnd?: number;
  bookQuote?: string;
  day?: string;
  planId?: string;
  planDay?: number;
}

function toData(f: Fields): NoteData {
  // Optional fields are always present (possibly undefined): `put` turns an undefined one into a cleared field, so
  // detaching a passage really removes the anchor from the stored note.
  return {
    kind: f.kind,
    title: f.title.trim().slice(0, TITLE_MAX),
    bodyMd: f.body.slice(0, BODY_MAX),
    tags: f.tags.slice(0, TAGS_MAX),
    anchorStart: f.anchorStart,
    anchorEnd: f.anchorEnd,
    bookId: f.bookId || undefined,
    bookTitle: f.bookTitle || undefined,
    bookSection: f.bookSection,
    bookStart: f.bookStart,
    bookEnd: f.bookEnd,
    bookQuote: f.bookQuote || undefined,
    day: f.day || undefined,
    planId: f.planId || undefined,
    planDay: f.planDay,
  };
}

const intParam = (v: string | null): number | undefined => (v !== null && /^\d+$/.test(v) ? Number(v) : undefined);

/** An unsaved new note with nothing worth keeping is never stored (as on Android). */
function isBlank(f: Fields): boolean {
  const defaultTitle = f.kind === 'day' && f.day ? dayTitle(f.day) : '';
  const t = f.title.trim();
  return f.body.trim() === '' && f.tags.length === 0 && (t === '' || t === defaultTitle);
}

export function NoteEditor() {
  const { id: routeId } = useParams();
  const isNew = routeId === undefined;
  const [params] = useSearchParams();
  const { notes, loading, fromCache, hasPendingWrites } = useNotes();
  const existing = useMemo(() => (routeId ? notes.find((n) => n.id === routeId) : undefined), [notes, routeId]);

  if (!isNew && loading) return <Spinner />;
  if (!isNew && !existing) {
    return (
      <div className={s.editor}>
        <p className={s.muted}>This note no longer exists.</p>
        <Button to="/notes" variant="tonal">Back to notes</Button>
      </div>
    );
  }
  const initial: Fields = existing
    ? {
        kind: existing.kind,
        title: existing.title,
        body: existing.bodyMd,
        tags: existing.tags,
        ...(existing.anchorStart !== undefined ? { anchorStart: existing.anchorStart } : {}),
        ...(existing.anchorEnd !== undefined ? { anchorEnd: existing.anchorEnd } : {}),
        ...(existing.bookId ? { bookId: existing.bookId } : {}),
        ...(existing.bookTitle ? { bookTitle: existing.bookTitle } : {}),
        ...(existing.bookSection !== undefined ? { bookSection: existing.bookSection } : {}),
        ...(existing.bookStart !== undefined ? { bookStart: existing.bookStart } : {}),
        ...(existing.bookEnd !== undefined ? { bookEnd: existing.bookEnd } : {}),
        ...(existing.bookQuote ? { bookQuote: existing.bookQuote } : {}),
        ...(existing.day ? { day: existing.day } : {}),
        ...(existing.planId ? { planId: existing.planId } : {}),
        ...(existing.planDay !== undefined ? { planDay: existing.planDay } : {}),
      }
    : newFields(params);
  // The editor owns its state after mount; keyed so navigating between notes starts fresh.
  return <Editor key={routeId ?? 'new'} id={routeId ?? null} initial={initial} remote={existing?.updated.getTime() ?? 0} sync={{ fromCache, hasPendingWrites }} />;
}

function newFields(params: URLSearchParams): Fields {
  const rawKind = params.get('kind');
  const anchorStart = intParam(params.get('anchorStart'));
  const anchorEnd = intParam(params.get('anchorEnd'));
  const bookId = params.get('bookId') ?? undefined;
  const bookTitle = params.get('bookTitle') ?? undefined;
  const bookSection = intParam(params.get('bookSection'));
  const bookStart = intParam(params.get('bookStart'));
  const bookEnd = intParam(params.get('bookEnd'));
  const bookQuote = params.get('bookQuote') ?? undefined;
  const day = params.get('day') ?? undefined;
  let kind: NoteKind = NOTE_KINDS.includes(rawKind as NoteKind)
    ? (rawKind as NoteKind)
    : bookId
      ? 'book'
      : anchorStart !== undefined
        ? anchorStart % 1000 === 0
          ? 'chapter'
          : 'verse'
        : day
          ? 'day'
          : 'free';
  if (kind === 'day' && !day) kind = 'free';
  const planDay = intParam(params.get('planDay'));
  const planId = params.get('planId') ?? undefined;
  return {
    kind,
    title: kind === 'day' && day ? dayTitle(day) : (params.get('title') ?? '').slice(0, TITLE_MAX),
    body: '',
    tags: [],
    ...(anchorStart !== undefined ? { anchorStart } : {}),
    ...(anchorEnd !== undefined ? { anchorEnd } : {}),
    ...(bookId ? { bookId } : {}),
    ...(bookTitle ? { bookTitle } : {}),
    ...(bookSection !== undefined ? { bookSection } : {}),
    ...(bookStart !== undefined ? { bookStart } : {}),
    ...(bookEnd !== undefined ? { bookEnd } : {}),
    ...(bookQuote ? { bookQuote } : {}),
    ...(day ? { day } : {}),
    ...(planId ? { planId } : {}),
    ...(planDay !== undefined ? { planDay } : {}),
  };
}

function Editor({ id: routeId, initial, remote, sync }: { id: string | null; initial: Fields; remote: number; sync: { fromCache: boolean; hasPendingWrites: boolean } }) {
  const navigate = useNavigate();
  const writer = useWriter('notes');
  const { notes } = useNotes();
  const [id] = useState(() => routeId ?? crypto.randomUUID());
  const [f, setF] = useState<Fields>(initial);
  const [search] = useSearchParams();
  const wantHeading = search.get('h');
  const [mode, setMode] = useState<'write' | 'preview'>(wantHeading ? 'preview' : 'write');
  const { index } = useWikiIndex();
  const [passageSheet, setPassageSheet] = useState(false);
  /** The title other notes know this note by: a rename away from it can rewrite their links (Android `baselineTitle`). */
  const [baseline, setBaseline] = useState(() => (routeId ? initial.title.trim() : ''));
  const [titleNow, setTitleNow] = useState(initial.title.trim());
  const [tagDraft, setTagDraft] = useState('');
  const [verseSheet, setVerseSheet] = useState(false);
  const [scanSheet, setScanSheet] = useState(false);
  const [drawer, setDrawer] = useState(false);
  const { tx, state: speech } = useTranscriber();
  const [dirty, setDirty] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);

  const fRef = useRef(f);
  fRef.current = f;
  const dirtyRef = useRef(false);
  const persisted = useRef(routeId !== null);
  const deleted = useRef(false);
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const areaRef = useRef<HTMLTextAreaElement>(null);
  const pendingSel = useRef<[number, number] | null>(null);
  const [cursor, setCursor] = useState(0);

  const save = useCallback(() => {
    clearTimeout(timer.current);
    if (deleted.current || !dirtyRef.current) return;
    const cur = fRef.current;
    if (!persisted.current && isBlank(cur)) return;
    dirtyRef.current = false;
    setDirty(false);
    persisted.current = true;
    writer.put(toData(cur), id).done.then(
      () => setSaveError(null),
      (e: unknown) => setSaveError(`Save failed: ${e instanceof Error ? e.message : String(e)}`),
    );
  }, [writer, id]);

  const change = useCallback(
    (patch: Partial<Fields>) => {
      setF((p) => {
        const next = { ...p, ...patch };
        fRef.current = next;
        return next;
      });
      dirtyRef.current = true;
      setDirty(true);
      clearTimeout(timer.current);
      timer.current = setTimeout(save, SAVE_DELAY);
    },
    [save],
  );

  // Flush when leaving (route change, tab close).
  useEffect(() => {
    const onHide = () => save();
    window.addEventListener('pagehide', onHide);
    return () => {
      window.removeEventListener('pagehide', onHide);
      save();
    };
  }, [save]);

  // A change from another device lands while nothing local is pending.
  const seenRemote = useRef(remote);
  useEffect(() => {
    if (remote !== seenRemote.current && !dirtyRef.current && routeId) {
      seenRemote.current = remote;
      const n = notes.find((x) => x.id === routeId);
      if (n && (n.title !== fRef.current.title || n.bodyMd !== fRef.current.body)) {
        setF((p) => ({ ...p, title: n.title, body: n.bodyMd, tags: n.tags }));
      }
    }
  }, [remote, notes, routeId]);

  useLayoutEffect(() => {
    const sel = pendingSel.current;
    const el = areaRef.current;
    if (sel && el) {
      el.setSelectionRange(sel[0], sel[1]);
      setCursor(sel[1]);
      pendingSel.current = null;
    }
  });

  // ---- body editing ----
  function applyState(st: Edit.EditState) {
    pendingSel.current = [st.start, st.end];
    change({ body: st.text });
  }
  function apply(fn: (s: Edit.EditState) => Edit.EditState) {
    const el = areaRef.current;
    if (!el) return;
    applyState(fn({ text: el.value, start: el.selectionStart, end: el.selectionEnd }));
    el.focus();
  }

  /** Transcript sentences and slide text land at the cursor followed by a newline (as on Android). */
  function insertSnippet(text: string) {
    if (!text.trim()) return;
    apply((st) => Edit.insert(st, noteSnippet(text)));
  }
  function toggleTranscript() {
    if (!tx) return;
    if (!drawer) {
      setDrawer(true);
      tx.start();
    } else tx.toggle();
  }

  function onBodyChange(e: React.ChangeEvent<HTMLTextAreaElement>) {
    const text = e.target.value;
    const c = e.target.selectionStart;
    const type = (e.nativeEvent as InputEvent).inputType ?? 'insertText';
    if (type.startsWith('insert') && (text[c - 1] === ' ' || text[c - 1] === '\n')) {
      const exp = tryExpand(text, c);
      if (exp) return applyState(exp);
    }
    setCursor(c);
    change({ body: text });
  }

  // Offer to paste the verse text when the cursor sits right after a typed reference.
  const typed = useMemo(() => (mode === 'write' ? typedReferenceAt(f.body, cursor) : undefined), [f.body, cursor, mode]);
  const typedKey = typed ? `${typed.ref.book}:${typed.ref.chapter}:${typed.ref.verseStart}-${typed.ref.verseEnd ?? ''}` : '';
  const [offer, setOffer] = useState<{ key: string; text: string; label: string } | null>(null);
  useEffect(() => {
    if (!typed) return setOffer(null);
    const range = refRange(typed.ref);
    let live = true;
    const h = setTimeout(() => {
      void versesInRange(range.start, range.end, 40).then((v) => {
        if (live && v.length) setOffer({ key: typedKey, text: RefText.quoteText(v), label: RefText.label(range.start, range.end) });
      });
    }, 250);
    return () => {
      live = false;
      clearTimeout(h);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [typedKey]);
  const activeOffer = typed && offer && offer.key === typedKey ? offer : null;

  function insertOffered() {
    if (!typed || !activeOffer) return;
    const q = quote(activeOffer.text, typed.wholeLine ? undefined : RefText.wikilink(refRange(typed.ref).start, refRange(typed.ref).end));
    applyState(insertBelow(f.body, typed, q));
    areaRef.current?.focus();
  }

  // ---- wiki: `[[` and `#` autocomplete, rename offer, backlinks ----
  const [focused, setFocused] = useState(false);
  const openLink = mode === 'write' && focused ? W.openLinkAt(f.body, cursor) : undefined;
  const openTag = mode === 'write' && focused && !openLink ? W.openTagAt(f.body, cursor) : undefined;
  const linkQuery = openLink?.query;
  const tagQuery = openTag?.query;
  const picks = useMemo<WikiPick[]>(
    () => (linkQuery !== undefined ? linkPicks(index, linkQuery, W.appParser) : tagQuery !== undefined ? tagPicks(index, tagQuery) : []),
    [index, linkQuery, tagQuery],
  );

  function pick(p: WikiPick) {
    const el = areaRef.current;
    if (!el) return;
    const text = el.value;
    const c = el.selectionEnd;
    const link = W.openLinkAt(text, c);
    const tag = link ? undefined : W.openTagAt(text, c);
    if (link) applyState(W.replace(text, link.start, link.end, p.insert));
    else if (tag) applyState(W.replace(text, tag.start, c, p.insert));
    el.focus();
  }

  useEffect(() => {
    const h = setTimeout(() => setTitleNow(f.title.trim()), 400);
    return () => clearTimeout(h);
  }, [f.title]);
  const renameOffer = useMemo(() => {
    if (!baseline || !titleNow || W.key(titleNow) === W.key(baseline)) return null;
    const count = index.notesLinkingTo(baseline, id).length;
    return count > 0 ? { old: baseline, count } : null;
  }, [index, baseline, titleNow, id]);

  function applyRename() {
    if (!renameOffer) return;
    const to = fRef.current.title.trim();
    setBaseline(to);
    let links = 0;
    const writes: Promise<void>[] = [];
    for (const n of index.notesLinkingTo(renameOffer.old, id)) {
      const r = W.renameLinks(n.body, renameOffer.old, to, W.appParser);
      if (r.count > 0) {
        links += r.count;
        writes.push(writer.patch(n.id, { bodyMd: r.text }));
      }
    }
    toast(`Updated ${links} ${links === 1 ? 'link' : 'links'}`, { kind: 'success' });
    void Promise.all(writes).catch((e: unknown) => toast(`Could not update links: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' }));
  }

  function linkMention(n: { id: string; body: string }, m: W.PlainMention) {
    const title = index.note(id)?.title.trim() ?? '';
    if (!title) return;
    void writer.patch(n.id, { bodyMd: W.linkMention(n.body, m, title) }).catch((e: unknown) => toast(`Could not link: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' }));
  }

  // `[[Note#Heading]]` lands here with ?h=Heading: scroll the rendered heading into view.
  useEffect(() => {
    if (!wantHeading) return;
    const h = requestAnimationFrame(() => document.getElementById(`h-${headingSlug(wantHeading)}`)?.scrollIntoView({ block: 'start' }));
    return () => cancelAnimationFrame(h);
  }, [wantHeading]);

  // A note created from a topic page starts with its title: store it right away so the topic turns into the note.
  useEffect(() => {
    if (!routeId && initial.title.trim() && initial.kind === 'free') change({});
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // ---- passage ----
  const passageQuote = usePassageQuote(f.anchorStart, f.anchorEnd);
  const dated = f.kind === 'day' || f.kind === 'plan';
  function attach(a: { start: number; end: number; kind: 'verse' | 'chapter' }) {
    setPassageSheet(false);
    change({ anchorStart: a.start, anchorEnd: a.end, kind: a.kind });
  }
  function detach() {
    setPassageSheet(false);
    change({ ...detached(f.kind), anchorStart: undefined, anchorEnd: undefined, bookId: undefined, bookTitle: undefined, bookSection: undefined, bookStart: undefined, bookEnd: undefined, bookQuote: undefined });
  }

  // ---- tags ----
  function addTags(raw: string) {
    const add = raw.split(/[,\n]/).map((t) => t.trim().replace(/^#/, '')).filter(Boolean);
    if (!add.length) return;
    const next = [...f.tags];
    for (const t of add) if (!next.some((x) => x.toLowerCase() === t.toLowerCase())) next.push(t);
    change({ tags: next.slice(0, TAGS_MAX) });
    setTagDraft('');
  }
  const known = useMemo(() => tagCounts(notes).map((t) => t.tag), [notes]);

  // ---- delete + undo ----
  function remove() {
    clearTimeout(timer.current);
    const snapshot = toData(fRef.current);
    deleted.current = true;
    if (persisted.current) {
      void writer.remove(id);
      toast('Note deleted', {
        action: { label: 'Undo', onClick: () => void writer.put(snapshot, id) },
        duration: 6000,
      });
    }
    navigate('/notes', { replace: true });
  }

  const label = refLabelOf(f);
  const wide = f.body.length;

  return (
    <div className={s.editor}>
      <div className={s.editorBar}>
        <IconButton icon="close" label="Back to notes" to="/notes" />
        <span className={s.kind}>{KIND_LABELS[f.kind]}</span>
        <span className={s.grow} />
        {dirty ? <span className={s.hint} aria-live="polite">Saving…</span> : null}
        <SyncBadge fromCache={sync.fromCache} hasPendingWrites={sync.hasPendingWrites || dirty} />
        {routeId && <IconButton icon="share" label="Local graph" to={`/notes/graph/${id}`} />}
        <IconButton icon="trash" label="Delete note" onClick={remove} />
      </div>

      <input
        className={s.titleInput}
        aria-label="Title"
        placeholder={label ?? 'Title'}
        value={f.title}
        maxLength={TITLE_MAX}
        onChange={(e) => change({ title: e.target.value })}
      />
      {renameOffer && <RenameBanner old={renameOffer.old} count={renameOffer.count} onUpdate={applyRename} onKeep={() => setBaseline(fRef.current.title.trim())} />}
      {(label || !dated) && (
        <div className={s.passage} data-testid="passage">
          {f.bookId && f.kind === 'book' ? (
            <>
              <Chip icon="read" onClick={() => navigate(`/books/${f.bookId}/${f.bookSection ?? 0}${f.bookStart ? `?block=${f.bookStart}` : ''}`)}>
                {label}
              </Chip>
              <IconButton size="sm" icon="edit" label="Change passage" onClick={() => setPassageSheet(true)} />
            </>
          ) : f.anchorStart !== undefined ? (
            <>
              <Chip icon="read" onClick={() => { const v = decodeVerseId(f.anchorStart!); navigate(readPath({ book: v.book, chapter: v.chapter, ...(v.verse > 0 ? { verse: v.verse } : {}) })); }}>
                {label}
                {f.anchorEnd !== undefined && chapterCount(f.anchorStart, f.anchorEnd) > 1 ? ` · ${chapterCount(f.anchorStart, f.anchorEnd)} chapters` : ''}
              </Chip>
              <IconButton size="sm" icon="edit" label="Change passage" onClick={() => setPassageSheet(true)} />
            </>
          ) : (
            <Chip icon="link" onClick={() => setPassageSheet(true)}>Attach to a passage</Chip>
          )}
        </div>
      )}
      {passageQuote.text && f.kind !== 'book' && (
        <blockquote className={`${s.mdQuote} scripture ${s.passageQuote}`}>{passageQuote.text}</blockquote>
      )}
      {f.bookQuote && (
        <blockquote className={`${s.mdQuote} scripture`} style={{ margin: '0 0 8px' }}>
          “{f.bookQuote}”
        </blockquote>
      )}

      <div className={`${s.modeSwitch}`}>
        <Segmented label="Editor mode" size="sm" value={mode} onChange={setMode} options={[{ value: 'write', label: 'Write', icon: 'edit' }, { value: 'preview', label: 'Preview', icon: 'eye' }]} />
      </div>

      <div className={s.toolbar} role="toolbar" aria-label="Formatting">
        <IconButton size="sm" icon="type" label="Bold" onClick={() => apply(Edit.bold)} />
        <IconButton size="sm" icon="highlight" label="Italic" onClick={() => apply(Edit.italic)} />
        <IconButton size="sm" icon="menu" label="Heading" onClick={() => apply(Edit.heading)} />
        <IconButton size="sm" icon="list" label="List" onClick={() => apply(Edit.bullet)} />
        <IconButton size="sm" icon="check" label="Checklist" onClick={() => apply(Edit.checklist)} />
        <IconButton size="sm" icon="notes" label="Quote" onClick={() => apply(Edit.quote)} />
        <IconButton size="sm" icon="link" label="Link" onClick={() => apply(Edit.link)} />
        <IconButton size="sm" icon="read" label="Insert verse" onClick={() => setVerseSheet(true)} />
        <button type="button" className={t.tbtn} aria-label="Scan slide text" title="Scan slide text" onClick={() => setScanSheet(true)}>
          <CameraGlyph />
        </button>
        {tx && (
          <button type="button" className={t.tbtn} aria-label="Live sermon transcript" title="Live sermon transcript" aria-pressed={speech.isListening} onClick={toggleTranscript}>
            <MicGlyph off={!speech.isListening} />
          </button>
        )}
      </div>

      {picks.length > 0 && <PickBar picks={picks} label={linkQuery !== undefined ? 'Link suggestions' : 'Tag suggestions'} onPick={pick} />}

      {activeOffer && (
        <div className={s.offer} role="status">
          <span>Insert {activeOffer.label} text?</span>
          <Button size="sm" variant="tonal" onClick={insertOffered}>Insert verse</Button>
        </div>
      )}

      <div className={s.panes}>
        <div className={s.pane} data-active={mode === 'write'}>
          <textarea
            ref={areaRef}
            className={s.body}
            aria-label="Note body (Markdown)"
            placeholder="Start writing. Type a reference like John 3:16, then v18 for a follow-up verse."
            value={f.body}
            maxLength={BODY_MAX}
            onChange={onBodyChange}
            onSelect={(e) => setCursor(e.currentTarget.selectionEnd)}
            onFocus={() => setFocused(true)}
            onBlur={() => setFocused(false)}
          />
        </div>
        <div className={`${s.pane} ${s.preview}`} data-active={mode === 'preview'} aria-label="Preview">
          {wide === 0 ? <p className={s.muted}>Nothing to preview yet.</p> : <MarkdownView md={f.body} wiki={index} onToggleTask={(line) => change({ body: toggleTask(fRef.current.body, line) })} />}
        </div>
      </div>

      <div className={s.tagRow}>
        {f.tags.map((t) => (
          <Chip key={t} icon="tag" onRemove={() => change({ tags: f.tags.filter((x) => x !== t) })}>{t}</Chip>
        ))}
        <input
          className={s.tagInput}
          aria-label="Add tag"
          placeholder="Add tag"
          value={tagDraft}
          list="note-tag-suggestions"
          onChange={(e) => (e.target.value.endsWith(',') ? addTags(e.target.value) : setTagDraft(e.target.value))}
          onKeyDown={(e) => {
            if (e.key === 'Enter') {
              e.preventDefault();
              addTags(tagDraft);
            }
          }}
          onBlur={() => addTags(tagDraft)}
        />
        <datalist id="note-tag-suggestions">
          {known.filter((t) => !f.tags.includes(t)).map((t) => <option key={t} value={t} />)}
        </datalist>
      </div>
      {saveError && <p className={s.error} role="alert">{saveError}</p>}
      {index.note(id) && <Backlinks index={index} noteId={id} onLink={linkMention} />}

      <VerseSheet
        open={verseSheet}
        onClose={() => setVerseSheet(false)}
        onInsert={(text, start, end) => {
          setVerseSheet(false);
          const el = areaRef.current;
          const st = { text: fRef.current.body, start: el?.selectionStart ?? fRef.current.body.length, end: el?.selectionEnd ?? fRef.current.body.length };
          applyState(insertAtCursor(st, quote(text, RefText.wikilink(start, end))));
        }}
      />
      <SlideScanSheet open={scanSheet} onClose={() => setScanSheet(false)} onInsert={insertSnippet} />
      {tx && drawer && (
        <TranscriptDrawer
          tx={tx}
          state={speech}
          onInsert={insertSnippet}
          onClose={() => {
            setDrawer(false);
            tx.stop();
          }}
        />
      )}
      <PassageSheet open={passageSheet} hasPassage={f.anchorStart !== undefined || !!f.bookId} onClose={() => setPassageSheet(false)} onAttach={attach} onDetach={detach} />
    </div>
  );
}

function VerseSheet({ open, onClose, onInsert }: { open: boolean; onClose: () => void; onInsert: (text: string, start: number, end: number) => void }) {
  const [input, setInput] = useState('');
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const ref = parseReference(input.trim());
  const range = useMemo(() => {
    if (!ref) return undefined;
    const r = refRange(ref);
    return ref.verseStart === undefined ? { start: r.start - 1, end: r.end, whole: true, first: r.start } : { start: r.start, end: r.end, whole: false, first: r.start };
  }, [ref]);

  useEffect(() => {
    setText('');
    if (!range) return;
    let live = true;
    setBusy(true);
    void versesInRange(range.first, range.end, 40).then((v) => {
      if (live) {
        setText(RefText.quoteText(v));
        setBusy(false);
      }
    });
    return () => {
      live = false;
    };
  }, [range?.first, range?.end]); // eslint-disable-line react-hooks/exhaustive-deps

  return (
    <Sheet open={open} onClose={onClose} title="Insert verse">
      <div className={s.sheetBody}>
        <label className={s.field}>
          Reference
          <input value={input} onChange={(e) => setInput(e.target.value)} placeholder="John 3:16-18" autoFocus />
        </label>
        {input.trim() && !ref && <p className={s.error}>Could not find that reference.</p>}
        {busy && <Spinner />}
        {text && <p className={`${s.versePreview} scripture`}>{text}</p>}
        <Button disabled={!text || !range} onClick={() => range && onInsert(text, range.start, range.end)}>Insert as quote</Button>
      </div>
    </Sheet>
  );
}
