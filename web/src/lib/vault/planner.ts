/**
 * Ports of Android `SyncPlanner` (one-way) and `TwoWayPlanner`: pure diffs between the notes in the app and the files in
 * the vault. Paths are relative to the `Word/` folder.
 */
import { conflictPath } from './ignore';
import { sha256 } from './sha256';

/** What the app side knows about a note's last export (kept in IndexedDB on the web, never in Firestore). */
export interface NoteSyncState {
  id: string;
  deleted: boolean;
  exportPath: string | null;
  exportHash: string | null;
}

/** A note rendered to a file. */
export interface RenderedRef {
  id: string;
  path: string;
  hash: string;
}

/** A note file found in the vault; `id` comes from its front matter (or from where we last saw it). */
export interface VaultFile {
  /** Relative to the Word folder, e.g. `Notes/2026/jesus-wept--1f0c2a9e.md`. */
  path: string;
  id: string | null;
  /** SHA-256 of the raw file content. */
  hash: string;
  /** The file says the same as the app note with this `id` (see `sameContentAs`). */
  matchesDb: boolean;
}

/** What we remember about a note's file between syncs. */
export interface FileMark {
  path: string;
  /** Hash of the file as of the last sync (what both sides agreed on). */
  hash: string;
  size: number;
  modified: number;
  /** The user moved or created this file: keep its name and folder instead of renaming it after the title. */
  pinned?: boolean;
}

export type SyncOp =
  /** Create or overwrite the note file, then record `path` and `hash`. */
  | { type: 'WriteNote'; noteId: string; path: string; hash: string }
  /** Rename/move an exported note file (title or year changed); a WriteNote follows if the content changed too. */
  | { type: 'MoveNote'; noteId: string; from: string; to: string }
  /** Delete the exported file of a deleted note. */
  | { type: 'DeleteNoteFile'; noteId: string; path: string }
  /** Forget the tracking row of a deleted note (after its file, if any, is gone). */
  | { type: 'PurgeRow'; noteId: string }
  | { type: 'WriteAggregate'; path: string; hash: string }
  | { type: 'DeleteAggregate'; path: string }
  // ----- two-way only -----
  /** The file changed and the note did not: save the file's content into the note (`restore`: un-delete it). */
  | { type: 'ImportNote'; noteId: string; path: string; dbHash: string | null; restore: boolean }
  /** A new or duplicated file: create a note from it. `noteId` null mints one; `rewriteId` writes it into the file. */
  | { type: 'CreateNote'; path: string; noteId: string | null; rewriteId: boolean }
  /** The user moved or renamed the file: remember the new path and keep it there from now on. */
  | { type: 'AdoptPath'; noteId: string; path: string }
  /** File and note say the same thing (only layout differs): just record that they are in sync. */
  | { type: 'AcknowledgeNote'; noteId: string; path: string; dbHash: string }
  /** Both sides changed: keep the file's version as `copyPath`; the app version is written to `path` next. */
  | { type: 'ConflictCopy'; noteId: string; path: string; copyPath: string }
  /** The file was deleted in the folder and the note did not change: delete the note. */
  | { type: 'SoftDeleteNote'; noteId: string };

const byKey = <T>(key: (t: T) => string) => (a: T, b: T) => (key(a) < key(b) ? -1 : key(a) > key(b) ? 1 : 0);

/**
 * Order of the result: deletes, moves, writes, purges, so a failure midway never loses data.
 */
export function planOneWay(
  notes: readonly NoteSyncState[],
  desiredNotes: readonly RenderedRef[],
  desiredAggregates: ReadonlyMap<string, string>,
  previousAggregateHashes: ReadonlyMap<string, string>,
  force = false,
): SyncOp[] {
  const desired = new Map(desiredNotes.map((d) => [d.id, d]));
  const deletes: SyncOp[] = [];
  const moves: SyncOp[] = [];
  const writes: SyncOp[] = [];
  const purges: SyncOp[] = [];

  for (const n of [...notes].sort(byKey((x) => x.id))) {
    if (n.deleted) {
      if (n.exportPath !== null) deletes.push({ type: 'DeleteNoteFile', noteId: n.id, path: n.exportPath });
      purges.push({ type: 'PurgeRow', noteId: n.id });
      continue;
    }
    const d = desired.get(n.id);
    if (!d) continue;
    if (n.exportPath === null) writes.push({ type: 'WriteNote', noteId: n.id, path: d.path, hash: d.hash });
    else if (n.exportPath !== d.path) {
      moves.push({ type: 'MoveNote', noteId: n.id, from: n.exportPath, to: d.path });
      if (n.exportHash !== d.hash || force) writes.push({ type: 'WriteNote', noteId: n.id, path: d.path, hash: d.hash });
    } else if (n.exportHash !== d.hash || force) writes.push({ type: 'WriteNote', noteId: n.id, path: d.path, hash: d.hash });
  }
  const hashes = [...desiredAggregates].map(([p, c]): [string, string] => [p, sha256(c)]).sort(byKey((e) => e[0]));
  const wanted = new Set(hashes.map(([p]) => p));
  for (const [path, hash] of hashes) {
    if (force || previousAggregateHashes.get(path) !== hash) writes.push({ type: 'WriteAggregate', path, hash });
  }
  for (const path of [...previousAggregateHashes.keys()].sort()) {
    if (!wanted.has(path)) deletes.push({ type: 'DeleteAggregate', path });
  }
  return [...deletes, ...moves, ...writes, ...purges];
}

/** Missing files at or above this count (and over half of all tracked ones) mean the folder is unavailable, not edited. */
const MASS_MISSING_MIN = 5;

/**
 * Pure two-way diff of the notes in the app against the files in the vault. The last-synced state is the common base:
 * the app side changed when its rendered hash differs from `exportHash`, the file side when its hash differs from the
 * FileMark (or, for files we have no mark for, from `exportHash`, the hash we wrote).
 *
 * | file          | app           | result                                             |
 * |---------------|---------------|----------------------------------------------------|
 * | changed       | unchanged     | import into the app                                |
 * | unchanged     | changed       | export, as in one-way mode                         |
 * | changed       | changed       | app wins; the file is kept as a conflict copy      |
 * | deleted       | unchanged     | delete the note                                    |
 * | deleted       | changed       | export again (nothing is lost)                     |
 * | unchanged/any | deleted       | delete the file (a file edited since is restored)  |
 * | new, no id    | -             | create a note                                      |
 *
 * Aggregate files stay export-only. Order of the result: conflict copies, imports, soft-deletes, deletes, moves, writes,
 * purges, so a failure midway never loses data.
 */
export function planTwoWay(
  notes: readonly NoteSyncState[],
  desiredNotes: readonly RenderedRef[],
  files: readonly VaultFile[],
  marks: ReadonlyMap<string, FileMark>,
  desiredAggregates: ReadonlyMap<string, string>,
  previousAggregateHashes: ReadonlyMap<string, string>,
  conflictStamp: string,
  force = false,
): SyncOp[] {
  const desired = new Map(desiredNotes.map((d) => [d.id, d]));
  const rows = new Map(notes.map((n) => [n.id, n]));
  const { canonical, duplicates } = claimFiles(files, rows);

  const conflicts: SyncOp[] = [];
  const imports: SyncOp[] = [];
  const softDeletes: SyncOp[] = [];
  const deletes: SyncOp[] = [];
  const moves: SyncOp[] = [];
  const writes: SyncOp[] = [];
  const purges: SyncOp[] = [];

  // New files: no id, an id the app does not know, or an id another file already holds.
  for (const f of files) if (f.id === null) imports.push({ type: 'CreateNote', path: f.path, noteId: null, rewriteId: true });
  for (const f of duplicates) imports.push({ type: 'CreateNote', path: f.path, noteId: null, rewriteId: true });
  for (const f of [...canonical.values()].filter((f) => !rows.has(f.id!)).sort(byKey((x) => x.path))) {
    imports.push({ type: 'CreateNote', path: f.path, noteId: f.id, rewriteId: false });
  }

  const tracked = notes.filter((n) => !n.deleted && n.exportPath !== null).length;
  const missing = notes.filter((n) => !n.deleted && n.exportPath !== null && !canonical.has(n.id)).length;
  // Many files gone at once, or every tracked file gone, means the folder is unmounted, moved or half-synced, not that the
  // user deleted their notes: rewrite the files instead of deleting notes.
  const folderUnavailable = (missing >= MASS_MISSING_MIN && missing * 2 > tracked) || (tracked > 0 && missing === tracked);

  for (const n of [...notes].sort(byKey((x) => x.id))) {
    const f = canonical.get(n.id);
    const base = marks.get(n.id)?.hash ?? n.exportHash;
    if (n.deleted) {
      if (!f) purges.push({ type: 'PurgeRow', noteId: n.id });
      else if (f.hash !== base) imports.push({ type: 'ImportNote', noteId: n.id, path: f.path, dbHash: null, restore: true });
      else {
        deletes.push({ type: 'DeleteNoteFile', noteId: n.id, path: f.path });
        purges.push({ type: 'PurgeRow', noteId: n.id });
      }
      continue;
    }
    const d = desired.get(n.id);
    if (!d) continue;
    const dbChanged = n.exportPath === null || n.exportHash !== d.hash;
    const pinned = marks.get(n.id)?.pinned === true;
    if (!f) {
      if (n.exportPath === null || dbChanged || folderUnavailable) {
        writes.push({ type: 'WriteNote', noteId: n.id, path: pinned ? (n.exportPath ?? d.path) : d.path, hash: d.hash });
      } else softDeletes.push({ type: 'SoftDeleteNote', noteId: n.id });
      continue;
    }
    const moved = n.exportPath !== null && f.path !== n.exportPath;
    if (moved) imports.push({ type: 'AdoptPath', noteId: n.id, path: f.path });
    const fileChanged = f.hash !== base;
    const exportIt = () => {
      const target = pinned || moved ? f.path : d.path;
      if (target !== f.path) moves.push({ type: 'MoveNote', noteId: n.id, from: f.path, to: target });
      writes.push({ type: 'WriteNote', noteId: n.id, path: target, hash: d.hash });
    };
    if (!fileChanged && !dbChanged) continue;
    if (!dbChanged) {
      imports.push(f.matchesDb ? { type: 'AcknowledgeNote', noteId: n.id, path: f.path, dbHash: d.hash } : { type: 'ImportNote', noteId: n.id, path: f.path, dbHash: d.hash, restore: false });
    } else if (!fileChanged) exportIt();
    else if (f.matchesDb) imports.push({ type: 'AcknowledgeNote', noteId: n.id, path: f.path, dbHash: d.hash });
    else {
      conflicts.push({ type: 'ConflictCopy', noteId: n.id, path: f.path, copyPath: conflictPath(f.path, conflictStamp) });
      exportIt();
    }
  }

  const aggregates = planOneWay([], [], desiredAggregates, previousAggregateHashes, force);
  return [...conflicts, ...imports, ...softDeletes, ...deletes, ...moves, ...writes, ...aggregates, ...purges];
}

/**
 * Assigns each id to one file: the one at the note's recorded path, else the first by path. Other files carrying the same
 * id (a copy made in the vault) are returned as duplicates and become notes of their own.
 */
function claimFiles(files: readonly VaultFile[], rows: ReadonlyMap<string, NoteSyncState>): { canonical: Map<string, VaultFile>; duplicates: VaultFile[] } {
  const canonical = new Map<string, VaultFile>();
  const duplicates: VaultFile[] = [];
  const groups = new Map<string, VaultFile[]>();
  for (const f of files.filter((f) => f.id !== null).sort(byKey((x) => x.path))) {
    const g = groups.get(f.id!);
    if (g) g.push(f);
    else groups.set(f.id!, [f]);
  }
  for (const [id, list] of groups) {
    const keep = list.find((f) => f.path === rows.get(id)?.exportPath) ?? list[0]!;
    canonical.set(id, keep);
    duplicates.push(...list.filter((f) => f !== keep));
  }
  return { canonical, duplicates };
}
