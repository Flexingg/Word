import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { FirestoreError } from 'firebase/firestore';
import { useAuth } from '../auth/AuthContext';
import {
  EMPTY_SNAPSHOT,
  patch,
  put,
  remove,
  specKey,
  subscribe,
  type CollectionSnapshot,
  type QuerySpec,
  type WriteResult,
} from './collection';
import type { CollectionMap, CollectionName, Doc } from './schema';

export interface UseCollection<N extends CollectionName> extends CollectionSnapshot<N> {
  /** True until the first snapshot. */
  loading: boolean;
  error: FirestoreError | null;
}

/**
 * Live documents of one of the signed-in user's collections (tombstones filtered out). `spec` may be an inline
 * object: it is compared by value.
 *
 *     const { docs, loading, hasPendingWrites } = useCollection('highlights', { orderBy: ['verseStart'] });
 */
export function useCollection<N extends CollectionName>(name: N, spec?: QuerySpec): UseCollection<N> {
  const { user } = useAuth();
  const uid = user?.uid ?? null;
  const key = specKey(spec);
  const specRef = useRef(spec);
  specRef.current = spec;
  const [state, setState] = useState<{ key: string; snap: CollectionSnapshot<N>; error: FirestoreError | null }>(() => ({
    key: '',
    snap: EMPTY_SNAPSHOT as CollectionSnapshot<N>,
    error: null,
  }));
  const wanted = `${uid}/${name}/${key}`;

  useEffect(() => {
    if (!uid) return;
    return subscribe(
      uid,
      name,
      (snap) => setState({ key: wanted, snap, error: null }),
      specRef.current,
      (error) => setState((s) => ({ ...s, key: wanted, error })),
    );
  }, [uid, name, key, wanted]);

  const current = state.key === wanted ? state : { snap: EMPTY_SNAPSHOT as CollectionSnapshot<N>, error: null };
  return { ...current.snap, loading: !current.snap.ready && !current.error, error: current.error };
}

/** One document by id (undefined while loading or when it does not exist / is deleted). */
export function useDoc<N extends CollectionName>(name: N, id: string | null | undefined): { doc: Doc<N> | undefined; loading: boolean } {
  const { docs, loading } = useCollection(name);
  const found = useMemo(() => (id ? docs.find((d) => d.id === id) : undefined), [docs, id]);
  return { doc: found, loading };
}

export interface Writer<N extends CollectionName> {
  /** Create (no id) or replace by id. */
  put(data: CollectionMap[N], id?: string): WriteResult;
  patch(id: string, partial: Partial<CollectionMap[N]>): Promise<void>;
  /** Tombstone delete. */
  remove(id: string): Promise<void>;
}

/** Writers bound to the signed-in user. Throws when called while signed out (the app shell only renders signed in). */
export function useWriter<N extends CollectionName>(name: N): Writer<N> {
  const { user } = useAuth();
  const uid = user?.uid;
  return useMemo(() => {
    const need = (): string => {
      if (!uid) throw new Error('Not signed in');
      return uid;
    };
    return {
      put: (data, id) => put(need(), name, data, id),
      patch: (id, partial) => patch(need(), name, id, partial),
      remove: (id) => remove(need(), name, id),
    };
  }, [uid, name]);
}

/** Convenience: `[docs, writer]` with a stable writer. */
export function useSynced<N extends CollectionName>(name: N, spec?: QuerySpec) {
  const state = useCollection(name, spec);
  const writer = useWriter(name);
  return [state, writer] as const;
}

/** The signed-in uid or throws; for code that only runs inside the authenticated shell. */
export function useUid(): string {
  const { user } = useAuth();
  if (!user) throw new Error('Not signed in');
  return user.uid;
}

/** Stable callback helper used by small features that report write failures. */
export function useWriteReporter(onError: (message: string) => void) {
  return useCallback(
    (p: Promise<void> | WriteResult) => {
      const promise = 'done' in p ? p.done : p;
      promise.catch((e: unknown) => onError(`Save failed: ${e instanceof Error ? e.message : String(e)}`));
    },
    [onError],
  );
}

// re-exported so features import everything from one place
export type { CollectionSnapshot, QuerySpec } from './collection';
