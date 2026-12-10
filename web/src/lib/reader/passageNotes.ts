/**
 * Which notes reach which chapters (port of Android `PassageIndex`): a note reaches a chapter when its own passage covers
 * it (a verse note on John 3:16, a chapter note on Genesis 1-9 reaches nine chapters) or when its title/text mentions it
 * ("see Psalm 23-25", `[[John 3#16]]`). Pure functions; the reader's "Chapter notes" / "Notes in this book" sheets use it.
 */
import { decodeVerseId, findReferences, type BibleRef } from '../bible';
import type { NoteKind } from '../../data/schema';

/** The slice of a note the index needs. */
export interface IndexableNote {
  id: string;
  kind: NoteKind;
  title: string;
  bodyMd: string;
  anchorStart?: number | undefined;
  anchorEnd?: number | undefined;
  /** epoch ms */
  updated: number;
}

export interface PassageNote {
  id: string;
  kind: NoteKind;
  title: string;
  snippet: string;
  updated: number;
  /** The passage is the note's own (otherwise the note only mentions it). */
  anchored: boolean;
}

/** Longest run of chapters one reference may cover (Psalms has 150), so a typo cannot flood the index. */
export const MAX_CHAPTERS = 150;

const key = (book: number, chapter: number) => book * 1000 + chapter;

/** The first line worth showing: markdown markers are dropped. */
export function snippet(body: string, max = 120): string {
  for (const raw of body.split('\n')) {
    const line = raw.trim().replace(/^[#>\-*+\s]+/, '').trim();
    if (line) return line.length <= max ? line : line.slice(0, max - 1).trimEnd() + '…';
  }
  return '';
}

function ownChapters(n: IndexableNote): number[] {
  if (n.anchorStart === undefined || n.kind === 'day' || n.kind === 'plan') return [];
  const s = decodeVerseId(n.anchorStart);
  if (s.book <= 0 || s.chapter <= 0) return [];
  const e = decodeVerseId(n.anchorEnd ?? n.anchorStart);
  if ((n.anchorEnd ?? n.anchorStart) < n.anchorStart) return [key(s.book, s.chapter)];
  if (e.book !== s.book) return [key(s.book, s.chapter), key(e.book, Math.max(1, e.chapter))];
  const last = Math.min(e.chapter, s.chapter + MAX_CHAPTERS - 1);
  const out: number[] = [];
  for (let c = s.chapter; c <= last; c++) out.push(key(s.book, c));
  return out;
}

function mentionedChapters(n: IndexableNote): number[] {
  const out = new Set<number>();
  const add = (ref: BibleRef) => {
    const last = ref.endChapter ?? ref.chapter;
    for (let c = ref.chapter; c <= Math.min(last, ref.chapter + MAX_CHAPTERS - 1); c++) out.add(key(ref.book, c));
  };
  for (const text of [n.title, n.bodyMd]) if (text.trim()) for (const f of findReferences(text)) add(f.ref);
  return [...out];
}

export class PassageIndex {
  private constructor(private readonly byChapter: ReadonlyMap<number, readonly PassageNote[]>) {}

  static readonly EMPTY = new PassageIndex(new Map());

  static build(notes: readonly IndexableNote[]): PassageIndex {
    const acc = new Map<number, Map<string, PassageNote>>();
    for (const n of notes) {
      const base: PassageNote = { id: n.id, kind: n.kind, title: n.title, snippet: snippet(n.bodyMd), updated: n.updated, anchored: false };
      const put = (k: number, v: PassageNote) => {
        let m = acc.get(k);
        if (!m) acc.set(k, (m = new Map()));
        m.set(n.id, v);
      };
      for (const k of mentionedChapters(n)) put(k, base);
      // Its own passage wins over a mention of the same chapter.
      for (const k of ownChapters(n)) put(k, { ...base, anchored: true });
    }
    const sorted = new Map<number, PassageNote[]>();
    for (const [k, m] of acc) sorted.set(k, [...m.values()].sort((a, b) => Number(b.anchored) - Number(a.anchored) || b.updated - a.updated || (a.id < b.id ? -1 : 1)));
    return new PassageIndex(sorted);
  }

  /** Notes reaching a chapter: the ones attached to the passage first, then most recently edited. */
  notesIn(book: number, chapter: number): readonly PassageNote[] {
    return this.byChapter.get(key(book, chapter)) ?? [];
  }

  /** The notes of a book grouped by chapter, in chapter order. */
  chaptersOf(book: number): { chapter: number; notes: readonly PassageNote[] }[] {
    return [...this.byChapter]
      .filter(([k]) => Math.floor(k / 1000) === book)
      .sort((a, b) => a[0] - b[0])
      .map(([k, notes]) => ({ chapter: k % 1000, notes }));
  }

  /** How many different notes reach a book. */
  countIn(book: number): number {
    return new Set(this.chaptersOf(book).flatMap((c) => c.notes.map((n) => n.id))).size;
  }
}

export interface BookEntry {
  note: PassageNote;
  firstChapter: number;
  /** "Chapter 3" / "Chapters 1-9, 12" */
  reach: string;
}

/** "1-3, 5" for a sorted list of numbers. */
export function chapterList(chapters: readonly number[]): string {
  const out: string[] = [];
  for (let i = 0; i < chapters.length; ) {
    let j = i;
    while (j + 1 < chapters.length && chapters[j + 1] === chapters[j]! + 1) j++;
    out.push(j > i ? `${chapters[i]}-${chapters[j]}` : String(chapters[i]));
    i = j + 1;
  }
  return out.join(', ');
}

/** Each note once, in chapter order, with a compact description of the chapters it reaches. */
export function bookEntries(index: PassageIndex, book: number): BookEntry[] {
  const reach = new Map<string, { note: PassageNote; chapters: number[] }>();
  for (const { chapter, notes } of index.chaptersOf(book)) {
    for (const n of notes) {
      const e = reach.get(n.id);
      if (e) e.chapters.push(chapter);
      else reach.set(n.id, { note: n, chapters: [chapter] });
    }
  }
  return [...reach.values()]
    .map(({ note, chapters }) => ({
      note,
      firstChapter: Math.min(...chapters),
      reach: (chapters.length === 1 ? 'Chapter ' : 'Chapters ') + chapterList(chapters),
    }))
    .sort((a, b) => a.firstChapter - b.firstChapter || Number(b.note.anchored) - Number(a.note.anchored) || b.note.updated - a.note.updated);
}
