/** Test helpers: an in-memory stand-in for the synced collections (`put` / `remove` semantics of data/collection.ts). */
import type { CollectionMap, CollectionName, Doc } from '../../data/schema';
import { emptyDocs, type CollectionDocs } from './build';
import type { WriteOp } from './plan';

export function doc<N extends CollectionName>(id: string, data: CollectionMap[N], meta: { created?: number; updated?: number; deleted?: boolean } = {}): Doc<N> {
  return { ...data, id, created: new Date(meta.created ?? 1_000), updated: new Date(meta.updated ?? 1_000), deleted: meta.deleted ?? false, pending: false } as Doc<N>;
}

export function docsOf(partial: { [N in CollectionName]?: Doc<N>[] }): CollectionDocs {
  return { ...emptyDocs(), ...partial } as CollectionDocs;
}

/** Applies ops like Firestore would: put creates/overwrites data fields and un-deletes, remove tombstones. `now` becomes `updated`. */
export function applyOps(docs: CollectionDocs, ops: WriteOp[], now = 9_000_000): CollectionDocs {
  const out = { ...docs } as Record<CollectionName, Doc<CollectionName>[]>;
  for (const k of Object.keys(out) as CollectionName[]) out[k] = [...out[k]];
  for (const op of ops) {
    const list = out[op.name];
    const i = list.findIndex((d) => d.id === op.id);
    if (op.op === 'remove') {
      if (i < 0) throw new Error(`remove of a missing doc ${op.name}/${op.id}`);
      list[i] = { ...list[i]!, deleted: true, updated: new Date(now) };
    } else {
      const fields = Object.fromEntries(Object.entries(op.data).filter(([, v]) => v !== undefined));
      if (i < 0) list.push({ ...fields, id: op.id, created: new Date(now), updated: new Date(now), deleted: false, pending: false } as unknown as Doc<CollectionName>);
      else {
        const prev = { ...list[i]! } as Record<string, unknown>;
        for (const [k, v] of Object.entries(op.data)) if (v === undefined) delete prev[k];
        list[i] = { ...prev, ...fields, deleted: false, updated: new Date(now) } as unknown as Doc<CollectionName>;
      }
    }
  }
  return out as unknown as CollectionDocs;
}

export const liveOf = <N extends CollectionName>(docs: CollectionDocs, name: N): Doc<N>[] => (docs[name] as Doc<N>[]).filter((d) => !d.deleted);

/** A deterministic id source: id-1, id-2, ... */
export function ids(prefix = 'id') {
  let n = 0;
  return () => `${prefix}-${++n}`;
}
