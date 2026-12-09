/** Round two Firestore operations: shared notes, studies, plans together, highlights layer, follow-me, verse of the week. */
import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  orderBy,
  query,
  runTransaction,
  serverTimestamp,
  setDoc,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';
import { db } from '../../firebase';
import { resolveSave } from '../../lib/circles/merge';
import { rangeLabel, trimSchedule, type StudyItem } from '../../lib/circles/extras';
import {
  LIMITS,
  clip,
  ellipsize,
  readCircleBookChapter,
  type BookRef,
  type CircleBookChapter,
  type SharedBookQuote,
} from '../../lib/circles/model';
import type { LocalBookMeta } from '../../lib/books/store';
import type { BookChapter } from '../../lib/books/txt';

const reflectionLimit = 2000;
import type { Who } from './api';
import { circleRef } from './api';

const sub = (cid: string, name: string) => collection(db, 'circles', cid, name);
const noteRef = (cid: string, nid: string) => doc(db, 'circles', cid, 'notes', nid);

// ---- shared notes -----------------------------------------------------------------------------------------------------

export type NoteKindC = 'note' | 'meeting' | 'journal';
export interface NewNote {
  title: string;
  kind: NoteKindC;
  body?: string;
  studyId?: string;
  passage?: { start: number; end: number };
  bookRef?: BookRef;
  day?: string;
}

function bookRefPayload(r: BookRef) {
  return {
    bookId: clip(r.bookId, 128),
    bookTitle: clip(r.bookTitle, 200),
    section: Math.max(0, r.section),
    sectionTitle: clip(r.sectionTitle, 200),
    start: Math.max(0, r.start),
    end: Math.max(Math.max(0, r.start), r.end),
    ...(r.quote && r.quote.trim() ? { quote: clip(r.quote, 500) } : {}),
  };
}

function noteActivity(me: Who, path: string, title: string, verb: 'started' | 'edited') {
  return {
    type: 'note',
    uid: me.uid,
    name: me.name,
    ref: path,
    summary: ellipsize(`${me.name} ${verb} the shared note ${title || 'Untitled'}`, 200),
    reactions: {},
    at: serverTimestamp(),
  };
}

const SAVE_QUIET_MS = 60 * 60 * 1000;
const saveKey = (cid: string, nid: string, uid: string) => `word.circles.lastsave.${cid}.${nid}.${uid}`;
/** True when I have not saved this note for 60 minutes (or never on this device): the next save announces itself. */
export function savedLongAgo(cid: string, nid: string, uid: string, now = Date.now()): boolean {
  try {
    const last = Number(localStorage.getItem(saveKey(cid, nid, uid)));
    return !Number.isFinite(last) || last === 0 || now - last > SAVE_QUIET_MS;
  } catch {
    return false;
  }
}
function markSaved(cid: string, nid: string, uid: string) {
  try {
    localStorage.setItem(saveKey(cid, nid, uid), String(Date.now()));
  } catch {
    /* ignore */
  }
}

/** Creates the note when it does not exist yet (rev 0); an existing one is left alone. Safe for two people at once. */
export async function ensureNote(cid: string, nid: string, me: Who, n: NewNote): Promise<void> {
  const ref = noteRef(cid, nid);
  await runTransaction(db, async (tx) => {
    if ((await tx.get(ref)).exists()) return;
    tx.set(doc(sub(cid, 'activity')), noteActivity(me, ref.path, n.title, 'started'));
    tx.set(ref, {
      title: clip(n.title, 200),
      body: n.body ?? '',
      rev: 0,
      updatedBy: me.uid,
      kind: n.kind,
      ...(n.studyId ? { studyId: n.studyId } : {}),
      ...(n.passage ? { passage: n.passage } : {}),
      ...(n.bookRef ? { bookRef: bookRefPayload(n.bookRef) } : {}),
      ...(n.day ? { day: n.day } : {}),
      created: serverTimestamp(),
      updated: serverTimestamp(),
    });
  });
}

export async function createNote(cid: string, me: Who, n: NewNote): Promise<string> {
  const id = doc(sub(cid, 'notes')).id;
  await ensureNote(cid, id, me, n);
  return id;
}

export const journalId = (day: string) => `journal-${day}`;
export const meetingId = (sid: string, day: string) => `meeting-${sid}-${day}`;

export interface SyncState {
  baseRev: number;
  base: string;
  local: string;
}

/** The contract's save transaction: read, write local when rev matches, else 3-way merge; rev = server rev + 1. */
export function saveNote(cid: string, nid: string, me: Who | string, sync: SyncState, title?: string): Promise<{ body: string; rev: number }> {
  const ref = noteRef(cid, nid);
  const uid = typeof me === 'string' ? me : me.uid;
  const announce = typeof me === 'string' ? false : savedLongAgo(cid, nid, uid);
  return runTransaction(db, async (tx) => {
    const snap = await tx.get(ref);
    const d = snap.data();
    if (!d) throw new Error('This note was deleted');
    const res = resolveSave(sync, { rev: typeof d.rev === 'number' ? d.rev : 0, body: typeof d.body === 'string' ? d.body : '' });
    const body = res.body.slice(0, 200_000);
    tx.update(ref, { body, rev: res.rev, updatedBy: uid, ...(title !== undefined ? { title: clip(title, 200) } : {}), updated: serverTimestamp() });
    if (announce && typeof me !== 'string') tx.set(doc(sub(cid, 'activity')), noteActivity(me, ref.path, title ?? (typeof d.title === 'string' ? d.title : ''), 'edited'));
    return { body, rev: res.rev };
  }).then((r) => {
    markSaved(cid, nid, uid);
    return r;
  });
}

export const deleteNote = (cid: string, nid: string) => deleteDoc(noteRef(cid, nid));

/** Presence: refreshed every 20 s while the editor is open, deleted on close. */
export const setPresence = (cid: string, nid: string, me: Who, editing: boolean) =>
  setDoc(doc(db, 'circles', cid, 'notes', nid, 'presence', me.uid), { name: me.name, editing, at: serverTimestamp() });
export const clearPresence = (cid: string, nid: string, uid: string) => deleteDoc(doc(db, 'circles', cid, 'notes', nid, 'presence', uid));

// ---- studies ----------------------------------------------------------------------------------------------------------

export interface StudyInput {
  title: string;
  description: string;
  schedule: readonly StudyItem[];
  bookId?: string | null;
  bookTitle?: string | null;
}

export async function createStudy(cid: string, me: Who, s: StudyInput): Promise<string> {
  const ref = doc(sub(cid, 'studies'));
  const batch = writeBatch(db);
  batch.set(ref, {
    title: clip(s.title, 120),
    description: clip(s.description, 2000),
    schedule: trimSchedule(s.schedule),
    current: 0,
    ...(s.bookId ? { bookId: clip(s.bookId, 128) } : {}),
    ...(s.bookTitle ? { bookTitle: clip(s.bookTitle, 200) } : {}),
    createdBy: me.uid,
    created: serverTimestamp(),
    updated: serverTimestamp(),
  });
  batch.set(doc(sub(cid, 'activity')), {
    type: 'study',
    uid: me.uid,
    name: me.name,
    ref: ref.path,
    summary: ellipsize(`${me.name} started the study ${s.title}`, 200),
    reactions: {},
    at: serverTimestamp(),
  });
  await batch.commit();
  return ref.id;
}

export function updateStudy(cid: string, sid: string, s: StudyInput & { current: number }) {
  const schedule = trimSchedule(s.schedule);
  return updateDoc(doc(db, 'circles', cid, 'studies', sid), {
    title: clip(s.title, 120),
    description: clip(s.description, 2000),
    schedule,
    current: schedule.length === 0 ? 0 : Math.max(0, Math.min(s.current, schedule.length - 1)),
    ...(s.bookId !== undefined ? { bookId: s.bookId ? clip(s.bookId, 128) : null } : {}),
    ...(s.bookTitle !== undefined ? { bookTitle: s.bookTitle ? clip(s.bookTitle, 200) : null } : {}),
    updated: serverTimestamp(),
  });
}

export const setCurrentWeek = (cid: string, sid: string, current: number) =>
  updateDoc(doc(db, 'circles', cid, 'studies', sid), { current, updated: serverTimestamp() });

export async function deleteStudy(cid: string, sid: string): Promise<void> {
  const ref = doc(db, 'circles', cid, 'studies', sid);
  for (const q of (await getDocs(collection(ref, 'questions'))).docs) {
    for (const a of (await getDocs(collection(q.ref, 'answers'))).docs) await deleteDoc(a.ref);
    await deleteDoc(q.ref);
  }
  await deleteDoc(ref);
}

export const addQuestion = (cid: string, sid: string, me: Who, text: string, index: number) =>
  setDoc(doc(collection(db, 'circles', cid, 'studies', sid, 'questions')), {
    text: clip(text, 1000),
    index,
    author: me.uid,
    authorName: me.name,
    order: Date.now(),
    created: serverTimestamp(),
  });

export const deleteQuestion = async (cid: string, sid: string, qid: string) => {
  const ref = doc(db, 'circles', cid, 'studies', sid, 'questions', qid);
  for (const a of (await getDocs(collection(ref, 'answers'))).docs) await deleteDoc(a.ref);
  await deleteDoc(ref);
};

const answers = (cid: string, sid: string, qid: string) => collection(db, 'circles', cid, 'studies', sid, 'questions', qid, 'answers');
export const addAnswer = (cid: string, sid: string, qid: string, me: Who, text: string) =>
  setDoc(doc(answers(cid, sid, qid)), {
    text: clip(text, 4000),
    author: me.uid,
    authorName: me.name,
    created: serverTimestamp(),
    updated: serverTimestamp(),
  });
export const editAnswer = (cid: string, sid: string, qid: string, aid: string, text: string) =>
  updateDoc(doc(answers(cid, sid, qid), aid), { text: clip(text, 4000), updated: serverTimestamp() });
export const deleteAnswer = (cid: string, sid: string, qid: string, aid: string) => deleteDoc(doc(answers(cid, sid, qid), aid));

// ---- follow-me --------------------------------------------------------------------------------------------------------

export interface FollowWrite {
  start: number;
  end: number;
  verse?: number;
}
export const writeFollow = (cid: string, sid: string, me: Who, f: FollowWrite) =>
  updateDoc(doc(db, 'circles', cid, 'studies', sid), {
    follow: { uid: me.uid, name: me.name, start: f.start, end: f.end, ...(f.verse !== undefined ? { verse: f.verse } : {}), at: serverTimestamp() },
    updated: serverTimestamp(),
  });
/** Written once when someone starts leading (not on each move). */
export const announceLeading = (cid: string, sid: string, me: Who, studyTitle: string) =>
  addActivityRaw(cid, me, 'follow', ellipsize(`${me.name} is leading ${studyTitle} in the reader`, 200), `circles/${cid}/studies/${sid}`);

export const clearFollow = (cid: string, sid: string) => updateDoc(doc(db, 'circles', cid, 'studies', sid), { follow: null, updated: serverTimestamp() });

// ---- plans together ---------------------------------------------------------------------------------------------------

export async function createCirclePlan(cid: string, me: Who, p: { planRef: string; name: string; days: string[]; startDate: string }): Promise<string> {
  const ref = doc(sub(cid, 'plans'));
  await setDoc(ref, {
    planRef: p.planRef.slice(0, 200),
    name: clip(p.name, 120),
    days: p.days.slice(0, 1000),
    startDate: p.startDate,
    progress: {},
    createdBy: me.uid,
    created: serverTimestamp(),
    updated: serverTimestamp(),
  });
  await addActivityRaw(cid, me, 'plan', ellipsize(`${me.name} started the plan ${p.name}`, 200), ref.path);
  return ref.id;
}

/** Sets my highest completed day (and posts activity when it moved forward). */
export async function setMyDay(cid: string, planId: string, me: Who, day: number, planName: string, announce: boolean): Promise<void> {
  const ref = doc(db, 'circles', cid, 'plans', planId);
  const batch = writeBatch(db);
  batch.update(ref, { [`progress.${me.uid}`]: { day, updated: serverTimestamp() }, updated: serverTimestamp() });
  if (announce) {
    batch.set(doc(sub(cid, 'activity')), {
      type: 'plan',
      uid: me.uid,
      name: me.name,
      ref: ref.path,
      summary: ellipsize(`${me.name} finished day ${day} of ${planName}`, 200),
      reactions: {},
      at: serverTimestamp(),
    });
  }
  await batch.commit();
}

export const deleteCirclePlan = async (cid: string, planId: string) => {
  const ref = doc(db, 'circles', cid, 'plans', planId);
  for (const r of (await getDocs(collection(ref, 'reflections'))).docs) await deleteDoc(r.ref);
  await deleteDoc(ref);
};

/** One reflection per member per day (id `{uid}_{day}`): created, or only its text updated. */
export async function saveReflection(cid: string, planId: string, me: Who, day: number, text: string): Promise<void> {
  const ref = doc(db, 'circles', cid, 'plans', planId, 'reflections', `${me.uid}_${day}`);
  const body = clip(text, reflectionLimit);
  if ((await getDoc(ref)).exists()) await updateDoc(ref, { text: body, authorName: me.name });
  else await setDoc(ref, { day, text: body, author: me.uid, authorName: me.name, created: serverTimestamp() });
}
export const deleteReflection = (cid: string, planId: string, uid: string, day: number) =>
  deleteDoc(doc(db, 'circles', cid, 'plans', planId, 'reflections', `${uid}_${day}`));

// ---- highlights layer -------------------------------------------------------------------------------------------------

export const writeLayer = (cid: string, uid: string, items: Record<string, string>, margin: Record<string, string> = {}) =>
  setDoc(doc(db, 'circles', cid, 'highlights', uid), { items, margin, updated: serverTimestamp() });

// ---- verse sharing and verse of the week ------------------------------------------------------------------------------

function addActivityRaw(cid: string, me: Who, type: string, summary: string, ref?: string, verse?: { start: number; end: number; comment: string }) {
  return setDoc(doc(sub(cid, 'activity')), {
    type,
    uid: me.uid,
    name: me.name,
    ...(ref ? { ref } : {}),
    summary,
    ...(verse ? { verse } : {}),
    reactions: {},
    at: serverTimestamp(),
  });
}

/** S6: a verse (range) with an optional comment, written as `type:'verse'` activity. */
export const shareVerse = (cid: string, me: Who, start: number, end: number, comment: string) =>
  addActivityRaw(cid, me, 'verse', ellipsize(`${me.name} shared ${rangeLabel({ start, end })}${comment.trim() ? `: ${comment}` : ''}`, 200), undefined, {
    start,
    end,
    comment: clip(comment, 500),
  });

/** C4: sets the circle's verse of the week and tells the circle. */
export async function setVerseOfWeek(cid: string, me: Who, start: number, end: number): Promise<void> {
  const batch = writeBatch(db);
  batch.update(circleRef(cid), { verseOfWeek: { start, end, setBy: me.uid, at: serverTimestamp() }, updated: serverTimestamp() });
  batch.set(doc(sub(cid, 'activity')), {
    type: 'verseOfWeek',
    uid: me.uid,
    name: me.name,
    summary: ellipsize(`${me.name} set the verse of the week: ${rangeLabel({ start, end })}`, 200),
    reactions: {},
    at: serverTimestamp(),
  });
  await batch.commit();
}

// ---- circle books, book highlights, book quotes, cross-links ----------------------------------------------------------

export const writeBookFollow = (cid: string, sid: string, me: Who, f: { bookId: string; section: number; block: number }) =>
  updateDoc(doc(db, 'circles', cid, 'studies', sid), {
    follow: {
      uid: me.uid,
      name: me.name,
      bookId: clip(f.bookId, 128),
      section: Math.max(0, f.section),
      block: Math.max(0, f.block),
      at: serverTimestamp(),
    },
    updated: serverTimestamp(),
  });

const CIRCLE_CHAPTER_BATCH = 20;

/** Shares a local book to a circle: commits parent doc first (exact 12 keys), then chapters <= 20/batch, then activity. */
export async function shareBookToCircle(
  cid: string,
  me: Who,
  meta: LocalBookMeta,
  chapters: readonly BookChapter[],
): Promise<void> {
  const bookRef = doc(db, 'circles', cid, 'books', meta.id);
  const tocPayload = meta.toc.slice(0, 500).map((t) => ({
    idx: Math.max(0, t.idx),
    level: Math.max(1, t.level),
    title: clip(t.title, 200),
  }));
  await setDoc(bookRef, {
    title: clip(meta.title || 'Untitled', 200),
    author: clip(meta.author, 200),
    language: clip(meta.language || 'en', 32),
    about: clip(meta.about, 4000),
    format: clip(meta.format || 'book', 32),
    contentHash: clip(meta.contentHash, 128),
    sectionCount: Math.max(1, chapters.length, meta.sectionCount),
    toc: tocPayload,
    addedBy: me.uid,
    addedByName: clip(me.name, LIMITS.displayName),
    created: serverTimestamp(),
    updated: serverTimestamp(),
  });

  for (let i = 0; i < chapters.length; i += CIRCLE_CHAPTER_BATCH) {
    const batch = writeBatch(db);
    for (const ch of chapters.slice(i, i + CIRCLE_CHAPTER_BATCH)) {
      batch.set(doc(collection(bookRef, 'chapters'), String(ch.idx)), {
        idx: Math.max(0, ch.idx),
        level: Math.max(1, ch.level),
        title: clip(ch.title, 200),
        text: ch.text.slice(0, 200_000),
        updated: serverTimestamp(),
      });
    }
    await batch.commit();
  }

  await addActivityRaw(cid, me, 'book', ellipsize(`${me.name} shared the book ${meta.title}`, 200), bookRef.path);
}

export async function downloadCircleBookChapters(cid: string, bookId: string): Promise<CircleBookChapter[]> {
  const snap = await getDocs(query(collection(db, 'circles', cid, 'books', bookId, 'chapters'), orderBy('idx', 'asc')));
  const out: CircleBookChapter[] = [];
  for (const d of snap.docs) {
    const parsed = readCircleBookChapter(d.data({ serverTimestamps: 'estimate' }));
    if (parsed) out.push(parsed);
  }
  return out;
}

export async function deleteCircleBook(cid: string, bookId: string): Promise<void> {
  const bookRef = doc(db, 'circles', cid, 'books', bookId);
  for (const subName of ['chapters', 'highlights'] as const) {
    const snap = await getDocs(collection(bookRef, subName));
    for (let i = 0; i < snap.docs.length; i += 200) {
      const batch = writeBatch(db);
      for (const d of snap.docs.slice(i, i + 200)) batch.delete(d.ref);
      await batch.commit();
    }
  }
  await deleteDoc(bookRef);
}

export const writeBookLayer = (cid: string, bookId: string, uid: string, items: Record<string, string>, margin: Record<string, string> = {}) =>
  setDoc(doc(db, 'circles', cid, 'books', bookId, 'highlights', uid), { items, margin, updated: serverTimestamp() });

export const deleteBookLayer = (cid: string, bookId: string, uid: string) =>
  deleteDoc(doc(db, 'circles', cid, 'books', bookId, 'highlights', uid));

export interface CircleCrossRefInput {
  sourceKind: 'bible' | 'book';
  sourceBookId?: string | null;
  sourceSection?: number | null;
  sourceStart: number;
  sourceEnd: number;
  targetKind: 'bible' | 'book';
  targetBookId?: string | null;
  targetSection?: number | null;
  targetStart: number;
  targetEnd: number;
  sourceLabel: string;
  targetLabel: string;
  note: string;
}

/** Writes all 17 keys required by Firestore rules (explicit null for Bible BookId/Section) + crossRef activity. */
export async function addCircleCrossRef(cid: string, me: Who, input: CircleCrossRefInput): Promise<string> {
  const ref = doc(sub(cid, 'crossRefs'));
  const ss = Math.max(0, input.sourceStart);
  const ts = Math.max(0, input.targetStart);
  const batch = writeBatch(db);
  batch.set(ref, {
    sourceKind: input.sourceKind,
    sourceBookId: input.sourceKind === 'book' && input.sourceBookId ? clip(input.sourceBookId, 128) : null,
    sourceSection: input.sourceKind === 'book' ? Math.max(0, input.sourceSection ?? 0) : null,
    sourceStart: ss,
    sourceEnd: Math.max(ss, input.sourceEnd),
    targetKind: input.targetKind,
    targetBookId: input.targetKind === 'book' && input.targetBookId ? clip(input.targetBookId, 128) : null,
    targetSection: input.targetKind === 'book' ? Math.max(0, input.targetSection ?? 0) : null,
    targetStart: ts,
    targetEnd: Math.max(ts, input.targetEnd),
    sourceLabel: clip(input.sourceLabel, 200),
    targetLabel: clip(input.targetLabel, 200),
    note: clip(input.note, 500),
    author: me.uid,
    authorName: clip(me.name, LIMITS.displayName),
    created: serverTimestamp(),
    updated: serverTimestamp(),
  });
  batch.set(doc(sub(cid, 'activity')), {
    type: 'crossRef',
    uid: me.uid,
    name: me.name,
    ref: ref.path,
    summary: ellipsize(`${me.name} linked ${input.sourceLabel} ↔ ${input.targetLabel}`, 200),
    reactions: {},
    at: serverTimestamp(),
  });
  await batch.commit();
  return ref.id;
}

export const deleteCircleCrossRef = (cid: string, xrefId: string) =>
  deleteDoc(doc(db, 'circles', cid, 'crossRefs', xrefId));

export function shareBookQuote(cid: string, me: Who, q: SharedBookQuote) {
  const start = Math.max(0, q.start);
  return setDoc(doc(sub(cid, 'activity')), {
    type: 'book',
    uid: me.uid,
    name: me.name,
    summary: ellipsize(`${me.name} shared a quote from ${q.bookTitle}${q.comment.trim() ? `: ${q.comment}` : ''}`, 200),
    bookQuote: {
      bookId: clip(q.bookId, 128),
      bookTitle: clip(q.bookTitle, 200),
      section: Math.max(0, q.section),
      sectionTitle: clip(q.sectionTitle, 200),
      start,
      end: Math.max(start, q.end),
      quote: clip(q.quote, 500),
      comment: clip(q.comment, 500),
    },
    reactions: {},
    at: serverTimestamp(),
  });
}

