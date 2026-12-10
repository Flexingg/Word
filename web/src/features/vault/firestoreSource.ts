/** The app side of the vault sync on the web: notes, highlights and bookmarks through the shared data layer (src/data). */
import { doc, serverTimestamp, setDoc, Timestamp } from 'firebase/firestore';
import { codecs, collectionRef, put, remove, subscribe, updateNote, type Doc, type NoteData } from '../../data';
import { BODY_MAX, TAGS_MAX, TITLE_MAX } from '../../data/noteModel';
import { newNoteData } from '../../lib/vault/noteMap';
import type { AppSnapshot, ImportArgs, NoteSource } from '../../lib/vault/syncer';
import { loadExportContext, toExportBookmarks, toExportHighlights, toExportNote } from '../notes/exportVault';
import type { ExportNote } from '../../lib/notes/export';

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

async function waitUntil(pred: () => boolean, ms: number): Promise<boolean> {
  const end = Date.now() + ms;
  while (Date.now() < end) {
    if (pred()) return true;
    await sleep(40);
  }
  return pred();
}

interface Live<T> {
  docs: T[];
  ready: boolean;
  fromCache: boolean;
}

/** `NoteSource` over Firestore. Holds live listeners while it exists: call `close()` when done. */
export class FirestoreSource implements NoteSource {
  private notes: Live<Doc<'notes'>> = { docs: [], ready: false, fromCache: true };
  private highlights: Live<Doc<'highlights'>> = { docs: [], ready: false, fromCache: true };
  private bookmarks: Live<Doc<'bookmarks'>> = { docs: [], ready: false, fromCache: true };
  private readonly unsub: (() => void)[] = [];
  private readonly changeListeners = new Set<() => void>();

  constructor(private readonly uid: string) {
    // includeDeleted: tombstones carry the kind and anchor a restore must keep, and the planner needs to see them.
    this.unsub.push(
      subscribe(uid, 'notes', (s) => {
        this.notes = s;
        for (const l of [...this.changeListeners]) l();
      }, { includeDeleted: true }),
      subscribe(uid, 'highlights', (s) => (this.highlights = s)),
      subscribe(uid, 'bookmarks', (s) => (this.bookmarks = s)),
    );
  }

  close(): void {
    for (const u of this.unsub) u();
    this.unsub.length = 0;
    this.changeListeners.clear();
  }

  /** Called whenever the notes change (including our own writes). */
  onChange(l: () => void): () => void {
    this.changeListeners.add(l);
    return () => void this.changeListeners.delete(l);
  }

  /**
   * Waits for the first snapshots, and (briefly) for server data when the first one came from the cache, so a stale cache
   * does not look like "the note did not change". Offline it gives up and works from the cache.
   */
  async ready(): Promise<void> {
    await waitUntil(() => this.notes.ready && this.highlights.ready && this.bookmarks.ready, 10_000);
    await waitUntil(() => !this.notes.fromCache, 3_000);
  }

  private doc(id: string): Doc<'notes'> | undefined {
    return this.notes.docs.find((d) => d.id === id);
  }

  async load(): Promise<AppSnapshot> {
    await this.ready();
    const hl = toExportHighlights(this.highlights.docs);
    const bm = toExportBookmarks(this.bookmarks.docs);
    const rows = this.notes.docs.map((d) => ({ id: d.id, deleted: d.deleted, note: toExportNote(d) }));
    const ctx = await loadExportContext(rows.filter((r) => !r.deleted).map((r) => r.note), hl, bm);
    return { rows, highlights: hl, bookmarks: bm, ctx };
  }

  async get(id: string): Promise<ExportNote | null> {
    const d = this.doc(id);
    return d && !d.deleted ? toExportNote(d) : null;
  }

  async importNote(a: ImportArgs): Promise<void> {
    const body = a.body;
    if (body.length > BODY_MAX) throw new Error(`the note is longer than ${BODY_MAX.toLocaleString()} characters, so it was not imported`);
    const title = a.title.slice(0, TITLE_MAX);
    const tags = a.tags.slice(0, TAGS_MAX);
    const existing = this.doc(a.id);
    let write: Promise<void>;
    if (existing && (a.restore || existing.deleted)) {
      // `put` also un-deletes; an existing note keeps its kind, anchor and dates.
      const data: NoteData = { ...pickData(existing), title, bodyMd: body, tags };
      write = put(this.uid, 'notes', data, a.id).done;
    } else if (existing) {
      write = updateNote(this.uid, a.id, { title, bodyMd: body, tags });
    } else {
      const data = newNoteData({ title, body, tags, parsed: a.parsed });
      const fields = Object.fromEntries(Object.entries(codecs.notes.encode(data)).filter(([, v]) => v !== undefined));
      // `put` stamps `created` with the server time; a file brings its own date, as on Android.
      write = setDoc(doc(collectionRef(this.uid, 'notes'), a.id), {
        ...fields,
        created: Timestamp.fromMillis(a.created),
        updated: serverTimestamp(),
        deleted: false,
      });
    }
    // The local listeners already show the write; wait for the server's own `updated` so the note's rendered hash is final.
    write.catch(() => undefined);
    const ok = await waitUntil(() => {
      const d = this.doc(a.id);
      return !!d && !d.deleted && d.bodyMd === body && !d.pending;
    }, 6_000);
    if (!ok && !this.doc(a.id)) throw new Error('the note could not be saved');
  }

  newNoteId(): string {
    return crypto.randomUUID();
  }

  async softDelete(id: string): Promise<void> {
    void remove(this.uid, 'notes', id).catch(() => undefined);
    await waitUntil(() => this.doc(id)?.deleted === true && !this.doc(id)?.pending, 4_000);
  }
}

function pickData(n: Doc<'notes'>): NoteData {
  const d: NoteData = { kind: n.kind, title: n.title, bodyMd: n.bodyMd, tags: n.tags };
  for (const k of ['anchorStart', 'anchorEnd', 'day', 'planId', 'planDay', 'bookId', 'bookTitle', 'bookSection', 'bookStart', 'bookEnd', 'bookQuote'] as const) {
    if (n[k] !== undefined) (d as unknown as Record<string, unknown>)[k] = n[k];
  }
  return d;
}
