/** Live hooks for round two (shared notes, studies, plans, layers). */
import { useEffect, useMemo, useState } from 'react';
import { collection, doc, onSnapshot, orderBy, query, where, type FirestoreError } from 'firebase/firestore';
import { db } from '../../firebase';
import {
  parseBookLayerItems,
  parseLayerItems,
  readPlan,
  readStudy,
  type BookLayerSpan,
  type CirclePlan,
  type Study,
  type VerseRange,
} from '../../lib/circles/extras';
import {
  readBookRef,
  readCircleBook,
  readCircleCrossLink,
  toMs,
  type BookRef,
  type CircleBook,
  type CircleCrossLink,
} from '../../lib/circles/model';
import { EMPTY, live, sub, useLive, type Live } from './hooks';

export interface SharedNote {
  id: string;
  title: string;
  body: string;
  rev: number;
  updatedBy: string;
  kind: string;
  studyId: string | null;
  passage: VerseRange | null;
  bookRef: BookRef | null;
  day: string | null;
  updatedMs: number | null;
}

export function readNote(id: string, d: Record<string, unknown>): SharedNote {
  const p = d.passage as { start?: unknown; end?: unknown } | null | undefined;
  return {
    id,
    title: typeof d.title === 'string' ? d.title : '',
    body: typeof d.body === 'string' ? d.body : '',
    rev: typeof d.rev === 'number' ? d.rev : 0,
    updatedBy: typeof d.updatedBy === 'string' ? d.updatedBy : '',
    kind: typeof d.kind === 'string' ? d.kind : 'note',
    studyId: typeof d.studyId === 'string' ? d.studyId : null,
    passage: p && typeof p.start === 'number' && typeof p.end === 'number' ? { start: p.start, end: p.end } : null,
    bookRef: readBookRef(d.bookRef),
    day: typeof d.day === 'string' ? d.day : null,
    updatedMs: toMs(d.updated),
  };
}

export function useSharedNotes(cid: string | undefined): Live<SharedNote[]> {
  return useLive<SharedNote[]>(
    cid ? `snotes/${cid}` : null,
    () => live(query(sub(cid!, 'notes'))),
    (s) => s.docs.map((d) => readNote(d.id, d.data({ serverTimestamps: 'estimate' }))).sort((a, b) => (b.updatedMs ?? Infinity) - (a.updatedMs ?? Infinity)),
    EMPTY,
  );
}

/** One note, live. `exists` is false once it is known to be missing. */
export function useSharedNote(cid: string, nid: string): { note: SharedNote | null; loading: boolean; hasPendingWrites: boolean; error: FirestoreError | null } {
  const [state, setState] = useState<{ key: string; note: SharedNote | null; pending: boolean; error: FirestoreError | null } | null>(null);
  const key = `${cid}/${nid}`;
  useEffect(
    () =>
      onSnapshot(
        doc(db, 'circles', cid, 'notes', nid),
        { includeMetadataChanges: true },
        (s) => setState({ key, note: s.exists() ? readNote(s.id, s.data({ serverTimestamps: 'estimate' })) : null, pending: s.metadata.hasPendingWrites, error: null }),
        (error) => setState({ key, note: null, pending: false, error }),
      ),
    [cid, nid, key],
  );
  const ready = state?.key === key;
  return { note: ready ? state.note : null, loading: !ready, hasPendingWrites: ready && state.pending, error: ready ? state.error : null };
}

export interface PresenceRow {
  uid: string;
  name: string;
  editing: boolean;
  atMs: number | null;
}
export function usePresence(cid: string, nid: string): PresenceRow[] {
  return useLive<PresenceRow[]>(
    `presence/${cid}/${nid}`,
    () => live(query(collection(db, 'circles', cid, 'notes', nid, 'presence'))),
    (s) =>
      s.docs.map((d) => {
        const x = d.data({ serverTimestamps: 'estimate' });
        return { uid: d.id, name: typeof x.name === 'string' ? x.name : 'Someone', editing: x.editing === true, atMs: toMs(x.at) };
      }),
    EMPTY,
  ).data;
}

export function useStudies(cid: string | undefined): Live<Study[]> {
  return useLive<Study[]>(
    cid ? `studies/${cid}` : null,
    () => live(query(sub(cid!, 'studies'))),
    (s) => s.docs.map((d) => readStudy(d.id, d.data({ serverTimestamps: 'estimate' }))).sort((a, b) => a.title.localeCompare(b.title)),
    EMPTY,
  );
}

export interface Question {
  id: string;
  text: string;
  index: number;
  author: string;
  authorName: string;
  order: number;
}
export function useQuestions(cid: string, sid: string): Live<Question[]> {
  return useLive<Question[]>(
    `questions/${cid}/${sid}`,
    () => live(query(collection(db, 'circles', cid, 'studies', sid, 'questions'), orderBy('order', 'asc'))),
    (s) =>
      s.docs.map((d) => {
        const x = d.data();
        return { id: d.id, text: String(x.text ?? ''), index: typeof x.index === 'number' ? x.index : 0, author: String(x.author ?? ''), authorName: String(x.authorName ?? ''), order: typeof x.order === 'number' ? x.order : 0 };
      }),
    EMPTY,
  );
}

export interface Answer {
  id: string;
  text: string;
  author: string;
  authorName: string;
  createdMs: number | null;
}
export function useAnswers(cid: string, sid: string, qid: string, enabled: boolean): Live<Answer[]> {
  return useLive<Answer[]>(
    enabled ? `answers/${cid}/${sid}/${qid}` : null,
    () => live(query(collection(db, 'circles', cid, 'studies', sid, 'questions', qid, 'answers'), orderBy('created', 'asc'))),
    (s) =>
      s.docs.map((d) => {
        const x = d.data({ serverTimestamps: 'estimate' });
        return { id: d.id, text: String(x.text ?? ''), author: String(x.author ?? ''), authorName: String(x.authorName ?? ''), createdMs: toMs(x.created) };
      }),
    EMPTY,
  );
}

export function useCirclePlans(cid: string | undefined): Live<CirclePlan[]> {
  return useLive<CirclePlan[]>(
    cid ? `cplans/${cid}` : null,
    () => live(query(sub(cid!, 'plans'))),
    (s) => s.docs.map((d) => readPlan(d.id, d.data({ serverTimestamps: 'estimate' }))),
    EMPTY,
  );
}

export interface Reflection {
  id: string;
  day: number;
  text: string;
  author: string;
  authorName: string;
}
export function useReflections(cid: string, planId: string): Live<Reflection[]> {
  return useLive<Reflection[]>(
    `refl/${cid}/${planId}`,
    () => live(query(collection(db, 'circles', cid, 'plans', planId, 'reflections'))),
    (s) =>
      s.docs.map((d) => {
        const x = d.data();
        return { id: d.id, day: typeof x.day === 'number' ? x.day : 0, text: String(x.text ?? ''), author: String(x.author ?? ''), authorName: String(x.authorName ?? '') };
      }),
    EMPTY,
  );
}

export interface MemberLayer {
  uid: string;
  ranges: VerseRange[];
}
/** Members' shared highlight layers (the rules only let me read them when I am a member). */
export function useLayers(cid: string | undefined, enabled: boolean): MemberLayer[] {
  const live1 = useLive<MemberLayer[]>(
    cid && enabled ? `layers/${cid}` : null,
    () => live(query(sub(cid!, 'highlights'))),
    (s) => s.docs.map((d) => ({ uid: d.id, ranges: parseLayerItems(d.data().items) })),
    EMPTY,
  );
  return live1.data;
}

/** One study doc, live (used by the reader to follow a leader). */
export function useStudyDoc(cid: string | undefined, sid: string | undefined): Study | null {
  const [state, setState] = useState<{ key: string; study: Study | null } | null>(null);
  const key = `${cid}/${sid}`;
  useEffect(() => {
    if (!cid || !sid) return;
    return onSnapshot(
      doc(db, 'circles', cid, 'studies', sid),
      (s) => setState({ key, study: s.exists() ? readStudy(s.id, s.data({ serverTimestamps: 'estimate' })) : null }),
      () => setState({ key, study: null }),
    );
  }, [cid, sid, key]);
  return useMemo(() => (state?.key === key ? state.study : null), [state, key]);
}

/** Notes of a study (filter in memory by passage). */
export function useStudyNotes(cid: string, sid: string): Live<SharedNote[]> {
  return useLive<SharedNote[]>(
    `studynotes/${cid}/${sid}`,
    () => live(query(sub(cid, 'notes'), where('studyId', '==', sid))),
    (s) => s.docs.map((d) => readNote(d.id, d.data({ serverTimestamps: 'estimate' }))).sort((a, b) => (b.updatedMs ?? Infinity) - (a.updatedMs ?? Infinity)),
    EMPTY,
  );
}

/** Books shared to one circle. */
export function useCircleBooks(cid: string | undefined): Live<CircleBook[]> {
  return useLive<CircleBook[]>(
    cid ? `cbooks/${cid}` : null,
    () => live(query(sub(cid!, 'books'))),
    (s) => s.docs.map((d) => readCircleBook(d.id, d.data({ serverTimestamps: 'estimate' }))).sort((a, b) => a.title.localeCompare(b.title)),
    EMPTY,
  );
}

export interface MemberBookLayer {
  uid: string;
  spans: BookLayerSpan[];
}

/** Members' shared highlight layers for a specific circle book. */
export function useCircleBookLayers(cid: string | undefined, bookId: string | undefined, enabled: boolean): MemberBookLayer[] {
  const res = useLive<MemberBookLayer[]>(
    cid && bookId && enabled ? `booklayers/${cid}/${bookId}` : null,
    () => live(query(collection(db, 'circles', cid!, 'books', bookId!, 'highlights'))),
    (s) => s.docs.map((d) => ({ uid: d.id, spans: parseBookLayerItems(d.data().items) })),
    EMPTY,
  );
  return res.data;
}

/** Cross-links shared in one circle. */
export function useCircleCrossRefs(cid: string | undefined): Live<CircleCrossLink[]> {
  return useLive<CircleCrossLink[]>(
    cid ? `cxrefs/${cid}` : null,
    () => live(query(sub(cid!, 'crossRefs'))),
    (s) =>
      s.docs
        .map((d) => readCircleCrossLink(d.id, d.data({ serverTimestamps: 'estimate' })))
        .filter((x): x is CircleCrossLink => x !== null)
        .sort((a, b) => (b.createdMs ?? Infinity) - (a.createdMs ?? Infinity)),
    EMPTY,
  );
}

export interface TaggedCircleCrossLink extends CircleCrossLink {
  circleId: string;
}

/** Live union of cross-links across multiple circles (used in Bible XrefSheet and BookReaderPage). */
export function useAllCircleCrossRefs(cids: readonly string[]): TaggedCircleCrossLink[] {
  const key = cids.join(',');
  const [byCircle, setByCircle] = useState<Map<string, TaggedCircleCrossLink[]>>(() => new Map());

  useEffect(() => {
    if (!key) {
      setByCircle(new Map());
      return;
    }
    const list = key.split(',').filter(Boolean);
    const unsubs = list.map((cid) =>
      onSnapshot(
        query(sub(cid, 'crossRefs')),
        (snap) => {
          const items = snap.docs
            .map((d) => readCircleCrossLink(d.id, d.data({ serverTimestamps: 'estimate' })))
            .filter((x): x is CircleCrossLink => x !== null)
            .map((x) => ({ ...x, circleId: cid }));
          setByCircle((prev) => new Map(prev).set(cid, items));
        },
        () => setByCircle((prev) => new Map(prev).set(cid, [])),
      ),
    );
    return () => unsubs.forEach((u) => u());
  }, [key]);

  return useMemo(() => {
    const out: TaggedCircleCrossLink[] = [];
    for (const cid of key.split(',').filter(Boolean)) {
      const items = byCircle.get(cid);
      if (items) out.push(...items);
    }
    return out.sort((a, b) => (b.createdMs ?? Infinity) - (a.createdMs ?? Infinity));
  }, [byCircle, key]);
}
