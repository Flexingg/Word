/**
 * "Import zip" / "Import folder" for browsers without live folder sync: reads note files with the same importer the sync
 * uses and merges them into the app. One way only: nothing is written back and nothing is deleted.
 */
import { isNotePath, MAX_FILE_BYTES } from './ignore';
import { displayTitle } from '../notes/export';
import { allTags, isGenerated, parse, sameContentAs } from './importer';
import type { NoteSource } from './syncer';
import { fileTitle } from './syncer';
import { readZip } from './zipRead';

export interface ImportFile {
  /** Path as in the zip or folder (`Word/Notes/2026/a.md`). */
  path: string;
  text: string;
}

export interface ImportResult {
  created: number;
  updated: number;
  /** Already in the app with the same content. */
  unchanged: number;
  /** Older than, or not newer than, the note in the app. */
  older: number;
  errors: string[];
}

/** `.md` files of a zip (Android and web exports have a `Word/` root; any other layout works too). */
export async function filesFromZip(bytes: Uint8Array): Promise<ImportFile[]> {
  const entries = await readZip(bytes, (p) => isNotePath(p));
  const dec = new TextDecoder();
  return entries.map((e) => ({ path: e.path, text: dec.decode(e.bytes) }));
}

/** `.md` files of a folder picked with `<input type=file webkitdirectory>`. */
export async function filesFromFolder(files: Iterable<File>): Promise<ImportFile[]> {
  const out: ImportFile[] = [];
  for (const f of files) {
    const path = (f as File & { webkitRelativePath?: string }).webkitRelativePath || f.name;
    if (!isNotePath(path) || f.size > MAX_FILE_BYTES) continue;
    out.push({ path, text: await f.text() });
  }
  return out;
}

/**
 * Merges files into the app. A file with the id of an existing note updates it when its `updated` stamp is newer (or it has
 * none) and its content differs; a note deleted in the app only comes back for a newer file. Files without a known id become
 * new notes (a file whose content already is a note is skipped, so importing twice does not duplicate).
 */
export async function importFiles(files: readonly ImportFile[], source: NoteSource): Promise<ImportResult> {
  const snap = await source.load();
  const rows = new Map(snap.rows.map((r) => [r.id, r]));
  const live = snap.rows.filter((r) => !r.deleted).map((r) => r.note);
  const res: ImportResult = { created: 0, updated: 0, unchanged: 0, older: 0, errors: [] };
  for (const f of [...files].sort((a, b) => (a.path < b.path ? -1 : a.path > b.path ? 1 : 0))) {
    try {
      const parsed = parse(f.text);
      if (isGenerated(parsed)) continue;
      const title = parsed.title ?? fileTitle(f.path);
      const existing = parsed.id !== undefined ? rows.get(parsed.id) : undefined;
      const args = { title, body: parsed.body, tags: allTags(parsed), created: parsed.created ?? Date.now(), parsed };
      if (existing) {
        if (!existing.deleted && sameContentAs(parsed, existing.note, snap.ctx)) {
          res.unchanged++;
          continue;
        }
        if (parsed.updated !== undefined && parsed.updated <= existing.note.updated) {
          res.older++;
          continue;
        }
        if (existing.deleted && parsed.updated === undefined) {
          res.older++;
          continue;
        }
        // a note without a title is exported under its reference: do not turn that into a real title
        const keepTitle = parsed.title === undefined || (existing.note.title.trim() === '' && parsed.title === displayTitle(existing.note, snap.ctx));
        await source.importNote({ id: existing.id, ...args, title: keepTitle ? existing.note.title : title, restore: existing.deleted });
        res.updated++;
        continue;
      }
      if (parsed.id === undefined && live.some((n) => sameContentAs(parsed, n, snap.ctx))) {
        res.unchanged++;
        continue;
      }
      const id = parsed.id ?? source.newNoteId();
      await source.importNote({ id, ...args, restore: false });
      res.created++;
    } catch (e) {
      res.errors.push(`${f.path}: ${e instanceof Error ? e.message : String(e)}`);
    }
  }
  return res;
}
