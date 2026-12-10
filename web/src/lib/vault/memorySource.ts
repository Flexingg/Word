/** In-memory `NoteSource` for unit tests (stands in for Firestore). */
import type { ExportBookmark, ExportContext, ExportHighlight, ExportNote } from '../notes/export';
import { newNoteData } from './noteMap';
import type { AppSnapshot, ImportArgs, NoteSource } from './syncer';

export class MemorySource implements NoteSource {
  readonly notes = new Map<string, { note: ExportNote; deleted: boolean }>();
  highlights: ExportHighlight[] = [];
  bookmarks: ExportBookmark[] = [];
  private clock: number;
  private seq = 0;

  constructor(
    private readonly ctx: ExportContext,
    start: number,
  ) {
    this.clock = start;
  }

  add(n: ExportNote): void {
    this.notes.set(n.id, { note: n, deleted: false });
  }

  /** An edit made in the app. */
  edit(id: string, patch: Partial<ExportNote>): void {
    const r = this.notes.get(id)!;
    r.note = { ...r.note, ...patch, updated: (this.clock += 1000) };
  }

  /** Delete in the app (tombstone). */
  remove(id: string): void {
    this.notes.get(id)!.deleted = true;
  }

  live(): ExportNote[] {
    return [...this.notes.values()].filter((r) => !r.deleted).map((r) => r.note);
  }

  async load(): Promise<AppSnapshot> {
    return {
      rows: [...this.notes].map(([id, r]) => ({ id, deleted: r.deleted, note: { ...r.note } })),
      highlights: this.highlights,
      bookmarks: this.bookmarks,
      ctx: this.ctx,
    };
  }

  async get(id: string): Promise<ExportNote | null> {
    const r = this.notes.get(id);
    return r && !r.deleted ? r.note : null;
  }

  async importNote(a: ImportArgs): Promise<void> {
    const now = (this.clock += 1000);
    const old = this.notes.get(a.id);
    if (old) {
      old.deleted = a.restore ? false : old.deleted;
      old.note = { ...old.note, title: a.title, body: a.body, tags: a.tags, updated: now };
    } else {
      const { bodyMd, ...d } = newNoteData(a);
      this.notes.set(a.id, { note: { ...d, id: a.id, body: bodyMd, created: a.created, updated: now }, deleted: false });
    }
  }

  newNoteId(): string {
    return `new-${++this.seq}`;
  }

  async softDelete(id: string): Promise<void> {
    this.notes.get(id)!.deleted = true;
  }
}
