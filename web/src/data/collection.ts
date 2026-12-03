/**
 * Generic synced collection layer over `users/{uid}/apps/word/{collection}`.
 *
 *   const stop = subscribe(uid, 'highlights', ({ docs }) => ..., { orderBy: ['verseStart', 'asc'] });
 *   const { id, done } = put(uid, 'highlights', { verseStart, verseEnd, color: 'yellow' });   // create
 *   put(uid, 'bookmarks', { label: '' }, String(verseId));                                    // explicit id
 *   patch(uid, 'prayers', id, { prayedCount: 3 });                                           // partial update
 *   remove(uid, 'highlights', id);                                                            // tombstone
 *
 * React code normally uses the hooks in `hooks.ts` instead of calling these directly.
 *
 * Semantics:
 *  - Reads never return tombstones (unless `includeDeleted`). Filtering is client side so no composite index is
 *    needed; prefer `orderBy` on one field and filter the rest in memory.
 *  - Writes set `updated: serverTimestamp()` and `deleted: false` (put) or `true` (remove). `created` is set on the
 *    first put of a document. Whether a doc with an explicit id already exists is decided from the live
 *    subscriptions / the local cache; a document only on the server and never cached would get a fresh `created`.
 *  - Writes work offline (queued by the Firestore persistent cache); `done` resolves when the server acknowledged.
 *  - Identical subscriptions are shared (one Firestore listener per uid/collection/query).
 */
import {
  collection,
  deleteField,
  doc,
  getDocFromCache,
  limit as fsLimit,
  onSnapshot,
  orderBy as fsOrderBy,
  query as fsQuery,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where as fsWhere,
  type CollectionReference,
  type DocumentData,
  type FirestoreDataConverter,
  type FirestoreError,
  type QueryConstraint,
  type QueryDocumentSnapshot,
  type SnapshotOptions,
  type WhereFilterOp,
} from 'firebase/firestore';
import { db } from '../firebase';
import { codecs, parseMeta } from './codec';
import type { CollectionMap, CollectionName, Doc } from './schema';

export interface QuerySpec {
  where?: readonly [field: string, op: WhereFilterOp, value: unknown][];
  orderBy?: readonly [field: string, direction?: 'asc' | 'desc'];
  limit?: number;
  /** Keep tombstoned documents in the result (they are never needed by UI code). */
  includeDeleted?: boolean;
}

export interface CollectionSnapshot<N extends CollectionName> {
  /** Live documents, tombstones filtered out (unless `includeDeleted`). */
  docs: Doc<N>[];
  /** False until the first snapshot arrived. */
  ready: boolean;
  /** Served from the local cache (typically offline). */
  fromCache: boolean;
  /** Local writes not yet acknowledged by the server. */
  hasPendingWrites: boolean;
}

const ESTIMATE: SnapshotOptions = { serverTimestamps: 'estimate' };

export function collectionRef(uid: string, name: CollectionName): CollectionReference<DocumentData> {
  return collection(db, 'users', uid, 'apps', 'word', name);
}

/** Typed Firestore converter for a collection: reads give `Doc<N> | null` (null = malformed document, skipped). */
export function converterFor<N extends CollectionName>(name: N): FirestoreDataConverter<Doc<N> | null> {
  const codec = codecs[name];
  return {
    toFirestore(): never {
      throw new Error('Write through put/patch/remove so created/updated/deleted are set correctly.');
    },
    fromFirestore(snap: QueryDocumentSnapshot, options?: SnapshotOptions): Doc<N> | null {
      const raw = snap.data(options ?? ESTIMATE);
      const data = codec.parse(raw);
      if (!data) return null;
      return { ...(data as CollectionMap[N]), ...parseMeta(snap.id, raw, snap.metadata.hasPendingWrites) } as Doc<N>;
    },
  };
}

function constraints(spec: QuerySpec | undefined): QueryConstraint[] {
  const c: QueryConstraint[] = [];
  for (const [field, op, value] of spec?.where ?? []) c.push(fsWhere(field, op, value));
  if (spec?.orderBy) c.push(fsOrderBy(spec.orderBy[0], spec.orderBy[1] ?? 'asc'));
  if (spec?.limit) c.push(fsLimit(spec.limit));
  return c;
}

// ---- shared subscriptions ---------------------------------------------------------------------------------------------

interface Entry<N extends CollectionName> {
  listeners: Set<(s: CollectionSnapshot<N>) => void>;
  errorListeners: Set<(e: FirestoreError) => void>;
  unsubscribe: () => void;
  last: CollectionSnapshot<N>;
  /** Every doc of the last snapshot including tombstones, by id (used to find `created` on put). */
  all: Map<string, Doc<N>>;
}

const entries = new Map<string, Entry<CollectionName>>();

const keyOf = (uid: string, name: string, spec?: QuerySpec) => `${uid}/${name}/${JSON.stringify(spec ?? {})}`;

/** Stable key for a query spec, for React dependency arrays. */
export const specKey = (spec?: QuerySpec) => JSON.stringify(spec ?? {});

export const EMPTY_SNAPSHOT: CollectionSnapshot<CollectionName> = { docs: [], ready: false, fromCache: false, hasPendingWrites: false };

/**
 * Live documents of a collection. `listener` is called with the current state right away when another subscriber
 * already loaded it, and on every change. Returns the unsubscribe function.
 */
export function subscribe<N extends CollectionName>(
  uid: string,
  name: N,
  listener: (s: CollectionSnapshot<N>) => void,
  spec?: QuerySpec,
  onError?: (e: FirestoreError) => void,
): () => void {
  const key = keyOf(uid, name, spec);
  let entry = entries.get(key) as Entry<N> | undefined;
  if (!entry) {
    const created: Entry<N> = {
      listeners: new Set(),
      errorListeners: new Set(),
      unsubscribe: () => undefined,
      last: { ...(EMPTY_SNAPSHOT as CollectionSnapshot<N>) },
      all: new Map(),
    };
    const q = fsQuery(collectionRef(uid, name), ...constraints(spec)).withConverter(converterFor(name));
    created.unsubscribe = onSnapshot(
      q,
      { includeMetadataChanges: true },
      (snap) => {
        const all = new Map<string, Doc<N>>();
        for (const d of snap.docs) {
          const v = d.data(ESTIMATE);
          if (v) all.set(v.id, v);
        }
        created.all = all;
        const docs = [...all.values()].filter((d) => spec?.includeDeleted || !d.deleted);
        created.last = { docs, ready: true, fromCache: snap.metadata.fromCache, hasPendingWrites: snap.metadata.hasPendingWrites };
        for (const l of [...created.listeners]) l(created.last);
      },
      (err) => {
        for (const l of [...created.errorListeners]) l(err);
      },
    );
    entries.set(key, created as unknown as Entry<CollectionName>);
    entry = created;
  }
  entry.listeners.add(listener);
  if (onError) entry.errorListeners.add(onError);
  if (entry.last.ready) listener(entry.last);
  const e = entry;
  return () => {
    e.listeners.delete(listener);
    if (onError) e.errorListeners.delete(onError);
    if (e.listeners.size === 0) {
      e.unsubscribe();
      entries.delete(key);
    }
  };
}

/** Current snapshot of an active subscription (for `useSyncExternalStore`-style readers), or the empty one. */
export function peek<N extends CollectionName>(uid: string, name: N, spec?: QuerySpec): CollectionSnapshot<N> {
  return ((entries.get(keyOf(uid, name, spec)) as Entry<N> | undefined)?.last ?? EMPTY_SNAPSHOT) as CollectionSnapshot<N>;
}

// ---- writes -----------------------------------------------------------------------------------------------------------

function docRef(uid: string, name: CollectionName, id: string) {
  return doc(collectionRef(uid, name), id);
}

/** `undefined` values (cleared optional fields) become deleteField(). */
function withDeletes(fields: Record<string, unknown>): Record<string, unknown> {
  return Object.fromEntries(Object.entries(fields).map(([k, v]) => [k, v === undefined ? deleteField() : v]));
}

/** `created` of an existing doc if any live subscription (or the local cache) knows it. */
async function existingCreated(uid: string, name: CollectionName, id: string): Promise<Timestamp | null> {
  for (const [key, e] of entries) {
    if (!key.startsWith(`${uid}/${name}/`)) continue;
    const d = e.all.get(id);
    if (d) return Timestamp.fromDate(d.created);
  }
  try {
    const snap = await getDocFromCache(docRef(uid, name, id));
    const c = snap.data()?.created;
    if (c instanceof Timestamp) return c;
    return snap.exists() ? Timestamp.now() : null;
  } catch {
    return null;
  }
}

export interface WriteResult {
  id: string;
  /** Resolves when the server acknowledged the write (may stay pending while offline). */
  done: Promise<void>;
}

/**
 * Create or fully replace the data fields of a document (fields not in the schema are left alone). Without `id` a
 * uuid is generated. Always sets `updated` and `deleted: false` (so `put` also un-deletes a tombstoned doc).
 * Optional fields given as `undefined` are cleared.
 */
export function put<N extends CollectionName>(uid: string, name: N, data: CollectionMap[N], id?: string): WriteResult {
  const docId = id ?? crypto.randomUUID();
  const fields = withDeletes(codecs[name].encode(data as never));
  const done = (async () => {
    const created = id === undefined ? null : await existingCreated(uid, name, docId);
    const payload: Record<string, unknown> = {
      ...fields,
      updated: serverTimestamp(),
      deleted: false,
      ...(created ? {} : { created: serverTimestamp() }),
    };
    await setDoc(docRef(uid, name, docId), payload, { mergeFields: Object.keys(payload) });
  })();
  return { id: docId, done };
}

/** Update some data fields of an existing document (fails if it does not exist). Sets `updated`. */
export function patch<N extends CollectionName>(uid: string, name: N, id: string, partial: Partial<CollectionMap[N]>): Promise<void> {
  const fields = withDeletes(codecs[name].encode(partial as never));
  return updateDoc(docRef(uid, name, id), { ...fields, updated: serverTimestamp() });
}

/** Tombstone delete: sets `deleted: true` and bumps `updated`; the document stays in Firestore. */
export function remove(uid: string, name: CollectionName, id: string): Promise<void> {
  return updateDoc(docRef(uid, name, id), { deleted: true, updated: serverTimestamp() });
}
