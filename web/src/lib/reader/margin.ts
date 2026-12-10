/**
 * Margin notes (port of Android `MarginPlacement`): which note cards sit beside / under which reader block.
 *
 * Notes ride along with the block (paragraph, or the chapter header for chapter notes) they belong to, so a card is
 * always top-aligned with its verse's paragraph and the cards of one paragraph stack in order. Pure functions only.
 */
import { books, decodeVerseId, formatReference } from '../bible';
import type { Block } from './blocks';

/** A note as the margin sees it: Markdown plus the VerseId range it is anchored to. */
export interface MarginNote {
  id: string;
  title: string;
  body: string;
  chapterNote: boolean;
  start: number;
  end: number;
}

/** One card, ready to draw. */
export interface MarginCard {
  noteId: string;
  /** "John 3:16-18", or "Genesis 1-9" for a chapter run. */
  label: string;
  title: string;
  body: string;
  /** Long enough that the card starts collapsed. */
  long: boolean;
}

/** The key of the chapter header's slot in a chapter's placement map (paragraph slots use the block key). */
export const HEADER_SLOT = 'header';
/** Cards beyond this many in one paragraph's wide margin sit behind "+N more". */
export const MAX_VISIBLE = 2;
/** A chapter note over a run of chapters is shown in each of them, up to this many. */
const MAX_CHAPTER_RUN = 150;
const LONG_CHARS = 140;
const LONG_LINES = 4;
const CHAPTER_END = 999;

export function isLong(body: string): boolean {
  return body.length > LONG_CHARS || body.split('\n').filter((l) => l.trim() !== '').length > LONG_LINES;
}

/** The reference a card is labelled with. */
export function marginLabel(note: Pick<MarginNote, 'chapterNote' | 'start' | 'end'>): string {
  const s = decodeVerseId(note.start);
  const e = decodeVerseId(note.end);
  if (note.chapterNote) {
    return formatReference({ book: s.book, chapter: s.chapter, ...(e.book === s.book && e.chapter > s.chapter ? { endChapter: e.chapter } : {}) });
  }
  if (note.end <= note.start) return formatReference({ book: s.book, chapter: s.chapter, verseStart: s.verse });
  const endVerse = e.verse === CHAPTER_END ? books.verseCount(e.book, e.chapter) : e.verse;
  if (e.book === s.book && e.chapter === s.chapter) {
    return formatReference({ book: s.book, chapter: s.chapter, verseStart: s.verse, ...(e.verse === CHAPTER_END || endVerse === s.verse ? {} : { verseEnd: endVerse }) });
  }
  if (e.book === s.book) return formatReference({ book: s.book, chapter: s.chapter, verseStart: s.verse, endChapter: e.chapter, verseEnd: endVerse });
  return `${formatReference({ book: s.book, chapter: s.chapter, verseStart: s.verse })} - ${formatReference({ book: e.book, chapter: e.chapter, verseStart: endVerse })}`;
}

function toCard(note: MarginNote): MarginCard {
  const label = marginLabel(note);
  const title = note.title.trim();
  return {
    noteId: note.id,
    label,
    // Reader-created notes are titled with their own reference; showing it twice is noise.
    title: title === label ? '' : title,
    body: note.body.trim(),
    long: isLong(note.body),
  };
}

/** A note shows in the margin when it is anchored and has something to say (a body, or a title of its own). */
export function toMarginNote(n: { id: string; kind: string; title: string; bodyMd: string; anchorStart?: number | undefined; anchorEnd?: number | undefined }): MarginNote | null {
  if ((n.kind !== 'verse' && n.kind !== 'chapter') || n.anchorStart === undefined) return null;
  const start = n.anchorStart;
  const end = n.anchorEnd ?? start;
  const note: MarginNote = { id: n.id, title: n.title, body: n.bodyMd, chapterNote: n.kind === 'chapter', start, end };
  const label = marginLabel(note);
  if (n.bodyMd.trim() === '' && (n.title.trim() === '' || n.title.trim() === label)) return null;
  return note;
}

const firstVerse = (b: Extract<Block, { kind: 'para' }>): number => {
  let min = Infinity;
  for (const l of b.lines) for (const r of l.runs) if (r.verse < min) min = r.verse;
  return min;
};

/**
 * Cards of one chapter by slot: `HEADER_SLOT` for chapter notes, the paragraph block's key for verse notes. A verse the
 * chapter lacks (or verse 0) falls back to the paragraph before it, or the chapter's first paragraph.
 */
export function placeMargin(chapter: { book: number; chapter: number }, blocks: readonly Block[], notes: readonly MarginNote[]): Map<string, MarginCard[]> {
  const out = new Map<string, MarginCard[]>();
  if (!notes.length) return out;
  const paras = blocks.filter((b): b is Extract<Block, { kind: 'para' }> => b.kind === 'para').map((b) => ({ key: b.key, first: firstVerse(b) }));
  const add = (slot: string, card: MarginCard) => {
    const list = out.get(slot);
    if (list) list.push(card);
    else out.set(slot, [card]);
  };
  for (const note of [...notes].sort((a, b) => a.start - b.start || a.end - b.end || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))) {
    const s = decodeVerseId(note.start);
    const e = decodeVerseId(note.end);
    if (note.chapterNote) {
      const last = e.book === s.book && e.chapter >= s.chapter ? Math.min(e.chapter, s.chapter + MAX_CHAPTER_RUN - 1) : s.chapter;
      if (s.book === chapter.book && chapter.chapter >= s.chapter && chapter.chapter <= last) add(HEADER_SLOT, toCard(note));
    } else if (s.book === chapter.book && s.chapter === chapter.chapter && paras.length) {
      let i = -1;
      for (let k = 0; k < paras.length && paras[k]!.first <= note.start; k++) i = k;
      add(paras[Math.max(i, 0)]!.key, toCard(note));
    }
  }
  return out;
}

/** The wide margin's view of one slot's cards: all when expanded, else the first MAX_VISIBLE. */
export function stack(cards: readonly MarginCard[], expanded: boolean): { shown: MarginCard[]; hidden: number } {
  return expanded || cards.length <= MAX_VISIBLE ? { shown: [...cards], hidden: 0 } : { shown: cards.slice(0, MAX_VISIBLE), hidden: cards.length - MAX_VISIBLE };
}
