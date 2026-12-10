/**
 * Port of Android `VaultSyncer`: one sync run between the notes in the app and the vault folder. Safe to run repeatedly: a
 * diff decides which files to touch, every operation records its result on success, and files that Word did not write are
 * never overwritten or deleted.
 *
 * With two-way sync off it is one-way (`planOneWay`). With two-way sync it first scans `Notes/` (reading only files whose
 * size or modification time changed since the last run) and `planTwoWay` decides per note whether to import, export or
 * keep a conflict copy.
 *
 * The per-note tracking (export path, rendered hash, file mark) lives in `tracks`, which the caller keeps in IndexedDB: it
 * is never a note field, because Firestore rejects unknown note fields.
 */
import { render, buildExportSet, displayTitle, type ExportBookmark, type ExportContext, type ExportHighlight, type ExportNote, type ExportSet, type RenderedNote } from '../notes/export';
import type { VaultFs } from './fs';
import { allTags, isGenerated, parse, sameContentAs, withId, type ImportedNote } from './importer';
import { planOneWay, planTwoWay, type FileMark, type NoteSyncState, type SyncOp, type VaultFile } from './planner';
import { sha256 } from './sha256';

export const NOTES_DIR = 'Notes';
/** Generator marker written to aggregate files; the sync refuses to overwrite foreign files lacking it. */
export const MARKER = 'generator: Word';

/** What the vault remembers about one note between runs. */
export interface NoteTrack {
  exportPath: string | null;
  exportHash: string | null;
  /** Two-way only: the file as of the last sync. */
  mark?: FileMark;
}

export interface AppNoteRow {
  id: string;
  deleted: boolean;
  /** The note's fields (also for deleted rows, which carry whatever the tombstone kept). */
  note: ExportNote;
}

export interface AppSnapshot {
  rows: AppNoteRow[];
  highlights: ExportHighlight[];
  bookmarks: ExportBookmark[];
  /** Bible lookups for every note and highlight in the snapshot. */
  ctx: ExportContext;
}

export interface ImportArgs {
  id: string;
  title: string;
  body: string;
  tags: string[];
  created: number;
  /** Un-delete a tombstoned note. */
  restore: boolean;
  /** The parsed file, for the fields a new note takes from it. */
  parsed: ImportedNote;
}

/** The app side of the sync (Android `UserRepository`), implemented over src/data in the browser and in memory in tests. */
export interface NoteSource {
  load(): Promise<AppSnapshot>;
  /** The live, not deleted note as the exporter sees it, after any pending write of ours settled. */
  get(id: string): Promise<ExportNote | null>;
  /** Saves a file's content as a note: an existing note keeps its kind, anchor and dates; a new one is a free note. */
  importNote(a: ImportArgs): Promise<void>;
  newNoteId(): string;
  /** Deletes a note whose file was removed from the vault. */
  softDelete(id: string): Promise<void>;
}

export interface SyncResult {
  written: number;
  moved: number;
  deleted: number;
  errors: string[];
  imported: number;
  conflicts: number;
  twoWay: boolean;
}

export const exported = (r: SyncResult): number => r.written + r.moved + r.deleted;

export function summary(r: SyncResult): string {
  const ex = exported(r);
  if (r.errors.length > 0) return `${r.errors.length} problem(s): ${r.errors[0]}`;
  if (ex + r.imported + r.conflicts === 0) return 'Up to date';
  if (r.twoWay) return `Synced: ${r.imported} imported, ${ex} exported${r.conflicts > 0 ? `, ${r.conflicts} conflict(s) kept as copies` : ''}`;
  return `Synced: ${r.written} written, ${r.moved} moved, ${r.deleted} removed`;
}

export interface SyncOptions {
  fs: VaultFs;
  source: NoteSource;
  /** Per-note tracking; mutated in place. */
  tracks: Map<string, NoteTrack>;
  /** Hash of every aggregate file written so far (README, Highlights, Bookmarks); mutated in place. */
  aggregates: Map<string, string>;
  twoWay: boolean;
  force?: boolean;
  /** For the conflict copy's name. */
  now?: Date;
}

const pad = (n: number) => String(n).padStart(2, '0');
/** `yyyy-MM-dd HHmm` in local time, like Android. */
export const conflictStamp = (d: Date): string => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}${pad(d.getMinutes())}`;

export const renderHash = (n: ExportNote, ctx: ExportContext): string => sha256(render(n, ctx));

/** Title for a file without a `title:` key or heading: its name, minus `.md` and the `--shortid` we add. */
export function fileTitle(path: string): string {
  const t = path.slice(path.lastIndexOf('/') + 1).replace(/\.md$/i, '').replace(/--[0-9a-f]{8}$/, '').trim();
  return t || 'Untitled note';
}

function describe(op: SyncOp): string {
  switch (op.type) {
    case 'MoveNote':
      return `${op.from} -> ${op.to}`;
    case 'PurgeRow':
    case 'SoftDeleteNote':
      return op.noteId;
    case 'DeleteAggregate':
    case 'WriteAggregate':
    case 'WriteNote':
    case 'DeleteNoteFile':
    case 'ImportNote':
    case 'CreateNote':
    case 'AdoptPath':
    case 'AcknowledgeNote':
    case 'ConflictCopy':
      return op.path;
  }
}

const message = (e: unknown) => (e instanceof Error ? e.message : String(e));

/** Runs one sync. Never throws for a single operation: problems are collected in `errors`. */
export async function runSync(o: SyncOptions): Promise<SyncResult> {
  return new Run(o).execute();
}

class Run {
  private readonly fs: VaultFs;
  private readonly tracks: Map<string, NoteTrack>;
  private readonly previous: Map<string, string>;
  private readonly manifest: Map<string, string>;
  private readonly twoWay: boolean;
  private readonly force: boolean;
  private readonly errors: string[] = [];
  private readonly failedDeletes = new Set<string>();
  private readonly conflictFailed = new Set<string>();
  private written = 0;
  private moved = 0;
  private deleted = 0;
  private imported = 0;
  private conflicts = 0;

  private set!: ExportSet;
  private ctx!: ExportContext;
  private rows = new Map<string, AppNoteRow>();
  private marks = new Map<string, FileMark>();
  private readonly dbNotes = new Map<string, ExportNote>();
  private readonly scanned = new Map<string, VaultFile>();
  /** exportHash of each note as of the start of the run (a move keeps it). */
  private readonly startHash = new Map<string, string | null>();

  constructor(private readonly o: SyncOptions) {
    this.fs = o.fs;
    this.tracks = o.tracks;
    this.previous = new Map(o.aggregates);
    this.manifest = new Map(o.aggregates);
    this.twoWay = o.twoWay;
    this.force = o.force ?? false;
  }

  async execute(): Promise<SyncResult> {
    try {
      const snap = await this.o.source.load();
      this.ctx = snap.ctx;
      this.set = buildExportSet(snap.rows.filter((r) => !r.deleted).map((r) => r.note), snap.highlights, snap.bookmarks, snap.ctx, this.twoWay);
      this.rows = new Map(snap.rows.map((r) => [r.id, r]));
      for (const r of snap.rows) if (!r.deleted) this.dbNotes.set(r.id, r.note);
      if (this.twoWay) for (const [id, t] of this.tracks) if (t.mark) this.marks.set(id, { ...t.mark });
      for (const [id, t] of this.tracks) this.startHash.set(id, t.exportHash);

      // A deleted note nobody tracks has no file of ours to remove: it is as good as purged (Android deletes the row).
      const states: NoteSyncState[] = [];
      for (const r of snap.rows) {
        const t = this.tracks.get(r.id);
        if (r.deleted && !t) continue;
        states.push({ id: r.id, deleted: r.deleted, exportPath: t?.exportPath ?? null, exportHash: t?.exportHash ?? null });
      }
      const ops = this.twoWay ? await this.planTwoWay(states) : planOneWay(states, this.set.notes, this.set.aggregates, this.previous, this.force);
      const byId = new Map(this.set.notes.map((n) => [n.id, n]));
      for (const op of ops) {
        try {
          await this.apply(op, byId);
        } catch (e) {
          if (op.type === 'DeleteNoteFile') this.failedDeletes.add(op.noteId);
          this.errors.push(`${describe(op)}: ${message(e)}`);
        }
      }
    } catch (e) {
      this.errors.push(message(e));
    } finally {
      this.saveMarks();
      this.o.aggregates.clear();
      for (const [k, v] of this.manifest) this.o.aggregates.set(k, v);
    }
    return { written: this.written, moved: this.moved, deleted: this.deleted, errors: this.errors, imported: this.imported, conflicts: this.conflicts, twoWay: this.twoWay };
  }

  private saveMarks() {
    if (!this.twoWay) return;
    for (const [id, m] of this.marks) {
      const t = this.tracks.get(id) ?? { exportPath: null, exportHash: null };
      t.mark = m;
      this.tracks.set(id, t);
    }
    for (const [id, t] of this.tracks) if (!this.marks.has(id)) delete t.mark;
  }

  private markExported(id: string, path: string | null, hash: string | null) {
    const t = this.tracks.get(id) ?? { exportPath: null, exportHash: null };
    t.exportPath = path;
    t.exportHash = hash;
    this.tracks.set(id, t);
  }

  // ----- scanning and planning (two-way) --------------------------------------------------------------------------

  private async planTwoWay(states: NoteSyncState[]): Promise<SyncOp[]> {
    const idByPath = new Map([...this.marks].map(([id, m]) => [m.path, id]));
    const files: VaultFile[] = [];
    for (const e of await this.fs.listNotes(NOTES_DIR)) {
      const markId = idByPath.get(e.path);
      const mark = markId !== undefined ? this.marks.get(markId) : undefined;
      if (!this.force && mark && mark.size === e.size && mark.modified === e.modified) {
        files.push({ path: e.path, id: markId!, hash: mark.hash, matchesDb: false }); // untouched since the last sync
        continue;
      }
      const text = await this.fs.readText(e.path);
      if (text === null) continue;
      const parsed = parse(text);
      if (isGenerated(parsed)) continue;
      const id = parsed.id ?? markId ?? null;
      const hash = sha256(text);
      const note = id !== null ? this.dbNotes.get(id) : undefined;
      const same = note !== undefined && sameContentAs(parsed, note, this.ctx);
      files.push({ path: e.path, id, hash, matchesDb: same });
      if (mark && mark.hash === hash && markId === id) this.marks.set(markId!, { ...mark, size: e.size, modified: e.modified });
    }
    for (const f of files) this.scanned.set(f.path, f);
    const stamp = conflictStamp(this.o.now ?? new Date());
    return planTwoWay(states, this.set.notes, files, this.marks, this.set.aggregates, this.previous, stamp, this.force);
  }

  // ----- operations -------------------------------------------------------------------------------------------------

  private async apply(op: SyncOp, rendered: Map<string, RenderedNote>): Promise<void> {
    switch (op.type) {
      case 'DeleteNoteFile':
        if (await this.fs.delete(op.path)) this.deleted++;
        this.marks.delete(op.noteId);
        return;
      case 'MoveNote': {
        if (this.conflictFailed.has(op.noteId)) throw new Error('left alone: its conflict copy could not be written');
        const r = rendered.get(op.noteId)!;
        if (!(await this.fs.exists(op.from))) {
          await this.guardedWrite(op.to, r.content, null, op.noteId);
          this.markExported(op.noteId, op.to, r.hash);
          await this.remember(op.noteId, op.to, r.content, false);
          this.written++;
        } else {
          if (await this.fs.exists(op.to)) throw new Error(`'${op.to}' already exists`);
          await this.fs.move(op.from, op.to);
          this.markExported(op.noteId, op.to, this.startHash.get(op.noteId) ?? null);
          const m = this.marks.get(op.noteId);
          if (m) this.marks.set(op.noteId, { ...m, path: op.to, size: -1 });
          this.moved++;
        }
        return;
      }
      case 'WriteNote': {
        if (this.conflictFailed.has(op.noteId)) throw new Error('left alone: its conflict copy could not be written');
        const r = rendered.get(op.noteId)!;
        const owned = this.tracks.get(op.noteId)?.exportPath ?? null;
        await this.guardedWrite(op.path, r.content, owned, op.noteId);
        this.markExported(op.noteId, op.path, op.hash);
        await this.remember(op.noteId, op.path, r.content, this.marks.get(op.noteId)?.pinned === true);
        this.written++;
        return;
      }
      case 'PurgeRow':
        if (!this.failedDeletes.has(op.noteId)) {
          this.tracks.delete(op.noteId);
          this.marks.delete(op.noteId);
        }
        return;
      case 'WriteAggregate': {
        const content = this.set.aggregates.get(op.path)!;
        const known = this.previous.has(op.path);
        const head = await this.fs.readHead(op.path);
        if (head !== null && !known && !head.includes(MARKER)) throw new Error(`'${op.path}' exists and was not written by Word; left untouched`);
        await this.fs.write(op.path, content);
        this.manifest.set(op.path, op.hash);
        this.written++;
        return;
      }
      case 'DeleteAggregate': {
        const head = await this.fs.readHead(op.path);
        if (head === null) this.manifest.delete(op.path);
        else if (head.includes(MARKER)) {
          await this.fs.delete(op.path);
          this.manifest.delete(op.path);
          this.deleted++;
        } else this.manifest.delete(op.path); // not ours anymore: forget it, do not delete
        return;
      }
      case 'ImportNote':
        return this.importFile(op);
      case 'CreateNote':
        return this.createFromFile(op);
      case 'AdoptPath': {
        const old = this.marks.get(op.noteId);
        const base = old?.hash ?? this.tracks.get(op.noteId)?.exportHash ?? this.scanned.get(op.path)?.hash ?? '';
        this.markExported(op.noteId, op.path, this.startHash.get(op.noteId) ?? null);
        this.marks.set(op.noteId, { path: op.path, hash: base, size: -1, modified: 0, pinned: true });
        return;
      }
      case 'AcknowledgeNote': {
        const file = this.scanned.get(op.path)!;
        this.markExported(op.noteId, op.path, op.dbHash);
        this.marks.set(op.noteId, await this.fileMark(op.path, file.hash, this.marks.get(op.noteId)?.pinned === true));
        return;
      }
      case 'SoftDeleteNote':
        await this.o.source.softDelete(op.noteId);
        this.marks.delete(op.noteId);
        this.imported++;
        return;
      case 'ConflictCopy':
        try {
          const text = await this.fs.readText(op.path);
          if (text === null) throw new Error(`'${op.path}' vanished`);
          await this.fs.write(op.copyPath, text);
          this.conflicts++;
        } catch (e) {
          this.conflictFailed.add(op.noteId);
          throw e;
        }
    }
  }

  /** The file changed and the note did not: save the file's content as the note. */
  private async importFile(op: Extract<SyncOp, { type: 'ImportNote' }>): Promise<void> {
    const existing = this.dbNotes.get(op.noteId);
    if (op.dbHash !== null) {
      const cur = await this.o.source.get(op.noteId);
      if ((cur ? renderHash(cur, this.ctx) : null) !== op.dbHash) throw new Error('the note changed in the app meanwhile; will be resolved on the next sync');
    }
    const text = await this.fs.readText(op.path);
    if (text === null) throw new Error('file vanished');
    const parsed = parse(text);
    // a note without a title is exported under its reference: do not turn that into a real title
    const keep = parsed.title !== undefined && !(existing && existing.title.trim() === '' && parsed.title === displayTitle(existing, this.ctx));
    const title = (keep ? parsed.title : undefined) ?? existing?.title ?? fileTitle(op.path);
    await this.o.source.importNote({ id: op.noteId, title, body: parsed.body, tags: allTags(parsed), created: parsed.created ?? Date.now(), restore: op.restore, parsed });
    await this.settle(op.noteId, op.path, text, this.marks.get(op.noteId)?.pinned === true);
    this.imported++;
  }

  /** A new file (or a copy): make it a note and write its id into the file so it is tracked from now on. */
  private async createFromFile(op: Extract<SyncOp, { type: 'CreateNote' }>): Promise<void> {
    const text = await this.fs.readText(op.path);
    if (text === null) throw new Error('file vanished');
    const parsed = parse(text);
    const id = op.noteId ?? this.o.source.newNoteId();
    const content = op.rewriteId || parsed.id !== id ? withId(text, id) : text;
    const created = parsed.created ?? (await this.fs.stat(op.path))?.modified ?? Date.now();
    await this.o.source.importNote({ id, title: parsed.title ?? fileTitle(op.path), body: parsed.body, tags: allTags(parsed), created, restore: false, parsed });
    if (content !== text) await this.fs.write(op.path, content);
    await this.settle(id, op.path, content, true);
    this.imported++;
  }

  /** After an import: the app now holds what the file says, so record both hashes as the new base. */
  private async settle(id: string, path: string, fileContent: string, pinned: boolean): Promise<void> {
    const note = await this.o.source.get(id);
    if (!note) return;
    this.markExported(id, path, renderHash(note, this.ctx));
    await this.remember(id, path, fileContent, pinned);
  }

  /** Writes `content` unless `path` already holds a file that is not ours. */
  private async guardedWrite(path: string, content: string, ownedPath: string | null, noteId: string): Promise<void> {
    if (path !== ownedPath && (await this.fs.exists(path))) {
      const head = await this.fs.readHead(path);
      // ours if it carries this note's id (e.g. the app died before recording the export, or we adopted the file)
      if (head === null || !head.includes(noteId)) throw new Error(`'${path}' exists and was not written by Word; left untouched`);
    }
    await this.fs.write(path, content);
  }

  private async remember(id: string, path: string, content: string, pinned: boolean): Promise<void> {
    this.marks.set(id, await this.fileMark(path, sha256(content), pinned));
  }

  private async fileMark(path: string, hash: string, pinned: boolean): Promise<FileMark> {
    const st = await this.fs.stat(path);
    return { path, hash, size: st?.size ?? -1, modified: st?.modified ?? 0, pinned };
  }
}
