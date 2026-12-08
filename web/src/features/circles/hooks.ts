/** Live (snapshot listener) hooks for Circles. */
import { useEffect, useMemo, useState } from 'react';
import { collection, doc, limit, onSnapshot, orderBy, query, where, type DocumentData, type FirestoreError, type Query, type QuerySnapshot } from 'firebase/firestore';
import { useAuth } from '../../auth/AuthContext';
import { db } from '../../firebase';
import {
  ACTIVITY_LIMIT,
  readActivity,
  readCircle,
  readMember,
  readPrayer,
  readProgress,
  readUpdate,
  toMs,
  type Activity,
  type Circle,
  type CirclePrayer,
  type Member,
  type MemberProgress,
  type PrayerUpdate,
} from '../../lib/circles/model';
import { readCircleCatechism, type CircleCatechism } from '../../lib/catechism/model';

export interface Live<T> {
  data: T;
  loading: boolean;
  error: FirestoreError | null;
  fromCache: boolean;
}

/** One snapshot listener mapped through `map`. `key` null disables it. */
export function useLive<T>(key: string | null, build: () => { subscribe: (next: (s: QuerySnapshot<DocumentData>) => void, err: (e: FirestoreError) => void) => () => void }, map: (s: QuerySnapshot<DocumentData>) => T, empty: T): Live<T> {
  const [state, setState] = useState<{ key: string | null; data: T; error: FirestoreError | null; fromCache: boolean }>({ key: null, data: empty, error: null, fromCache: false });
  useEffect(() => {
    if (!key) return;
    return build().subscribe(
      (s) => setState({ key, data: map(s), error: null, fromCache: s.metadata.fromCache }),
      (error) => setState((p) => ({ key, data: p.key === key ? p.data : empty, error, fromCache: false })),
    );
    // build/map/empty are stable per key by construction
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);
  const ready = state.key === key && key !== null;
  return { data: ready ? state.data : empty, loading: key !== null && !ready, error: ready ? state.error : null, fromCache: ready && state.fromCache };
}

export const EMPTY: never[] = [];
export const sub = (cid: string, name: string) => collection(db, 'circles', cid, name);
export const live = (q: Query<DocumentData>) => ({ subscribe: (next: (s: QuerySnapshot<DocumentData>) => void, err: (e: FirestoreError) => void) => onSnapshot(q, { includeMetadataChanges: true }, next, err) });

/** My circles: `where('members','array-contains', uid)`, sorted by name. */
export function useMyCircles(): Live<Circle[]> {
  const { user } = useAuth();
  const uid = user?.uid ?? null;
  return useLive<Circle[]>(
    uid && `circles/${uid}`,
    () => live(query(collection(db, 'circles'), where('members', 'array-contains', uid))),
    (s) => s.docs.map((d) => readCircle(d.id, d.data())).sort((a, b) => a.name.localeCompare(b.name)),
    EMPTY,
  );
}

export function useMembers(cid: string | undefined): Live<Member[]> {
  return useLive<Member[]>(
    cid ? `members/${cid}` : null,
    () => live(query(sub(cid!, 'members'))),
    (s) => s.docs.map((d) => readMember(d.id, d.data())).sort((a, b) => (a.joinedMs ?? Infinity) - (b.joinedMs ?? Infinity)),
    EMPTY,
  );
}

export function useProgressDocs(cid: string | undefined): Live<Map<string, MemberProgress>> {
  const empty = useMemo(() => new Map<string, MemberProgress>(), []);
  return useLive(
    cid ? `progress/${cid}` : null,
    () => live(query(sub(cid!, 'progress'))),
    (s) => new Map(s.docs.map((d) => [d.id, readProgress(d.data())])),
    empty,
  );
}

export function usePrayers(cid: string | undefined): Live<CirclePrayer[]> {
  return useLive<CirclePrayer[]>(
    cid ? `prayers/${cid}` : null,
    () => live(query(sub(cid!, 'prayers'), orderBy('created', 'desc'))),
    (s) => s.docs.map((d) => readPrayer(d.id, d.data({ serverTimestamps: 'estimate' }))),
    EMPTY,
  );
}

export function usePrayerUpdates(cid: string, pid: string, enabled: boolean): Live<PrayerUpdate[]> {
  return useLive<PrayerUpdate[]>(
    enabled ? `updates/${cid}/${pid}` : null,
    () => live(query(collection(db, 'circles', cid, 'prayers', pid, 'updates'), orderBy('created', 'asc'))),
    (s) => s.docs.map((d) => readUpdate(d.id, d.data({ serverTimestamps: 'estimate' }))),
    EMPTY,
  );
}

/** Last 50 activity docs, newest first. */
export function useActivity(cid: string | undefined, max = ACTIVITY_LIMIT): Live<Activity[]> {
  return useLive<Activity[]>(
    cid ? `activity/${cid}/${max}` : null,
    () => live(query(sub(cid!, 'activity'), orderBy('at', 'desc'), limit(max))),
    (s) => s.docs.map((d) => readActivity(d.id, d.data({ serverTimestamps: 'estimate' }))),
    EMPTY,
  );
}

export interface InviteRow {
  token: string;
  createdMs: number | null;
  expiresMs: number | null;
}

/** Active invites (owners only: the rules let only owners list them). */
export function useInvites(cid: string | undefined, enabled: boolean): Live<InviteRow[]> {
  return useLive<InviteRow[]>(
    cid && enabled ? `invites/${cid}` : null,
    () => live(query(sub(cid!, 'invites'))),
    (s) =>
      s.docs
        .map((d) => ({ token: d.id, createdMs: toMs(d.data({ serverTimestamps: 'estimate' }).created), expiresMs: toMs(d.data().expires) }))
        .sort((a, b) => (b.createdMs ?? 0) - (a.createdMs ?? 0)),
    EMPTY,
  );
}

/** Catechisms published in a circle, by title. */
export function useCircleCatechisms(cid: string | undefined): Live<CircleCatechism[]> {
  return useLive<CircleCatechism[]>(
    cid ? `catechisms/${cid}` : null,
    () => live(query(sub(cid!, 'catechisms'))),
    (s) => s.docs.map((d) => readCircleCatechism(d.id, d.data({ serverTimestamps: 'estimate' }))).sort((a, b) => a.title.localeCompare(b.title)),
    EMPTY,
  );
}

export interface MySwitches {
  progress: boolean;
  memory: boolean;
}

/** My own member doc in each circle (for the progress writer). Returns cid -> which of my shares are on. */
export function useMyProgressSwitches(circles: readonly Circle[], uid: string | undefined): Map<string, MySwitches> {
  const [state, setState] = useState<Map<string, MySwitches>>(new Map());
  const ids = circles.map((c) => c.id).join(',');
  useEffect(() => {
    if (!uid || !ids) {
      setState(new Map());
      return;
    }
    const unsubs = ids.split(',').map((cid) =>
      onSnapshot(
        doc(db, 'circles', cid, 'members', uid),
        (s) => setState((prev) => new Map(prev).set(cid, { progress: s.exists() && s.data().shares?.progress === true, memory: s.exists() && s.data().shares?.memory === true })),
        () => setState((prev) => new Map(prev).set(cid, { progress: false, memory: false })),
      ),
    );
    return () => unsubs.forEach((u) => u());
  }, [ids, uid]);
  return state;
}
