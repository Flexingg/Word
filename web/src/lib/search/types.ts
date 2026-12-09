/** Shared types of the search library (main thread and worker). */

/** Markers wrapped around matched words by FTS5 `highlight()`; never occur in Bible text. */
export const HL_OPEN = '\u0001';
export const HL_CLOSE = '\u0002';

export type SearchDomain = 'all' | 'verses' | 'books' | 'notes' | 'marks' | 'words';

/** Which part of the Bible a verse search covers. */
export type Scope = { kind: 'all' } | { kind: 'ot' } | { kind: 'nt' } | { kind: 'book'; book: number };

export const ALL_SCOPE: Scope = { kind: 'all' };

/** A verse found by full text search or a Strong's lookup. `text` carries HL markers around the matches. */
export interface VerseHit {
  id: number;
  text: string;
}

export interface BookHit {
  bookId: string;
  bookTitle: string;
  sectionIdx: number;
  sectionTitle: string;
  blockIdx: number;
  snippet: string;
}

export interface LexiconHit {
  strongs: string;
  lemma: string;
  translit: string;
  definition: string;
}

export interface NoteHit {
  id: string;
  title: string;
  /** Excerpt around the first match, with HL markers. */
  snippet: string;
  kind: string;
  tags: string[];
  /** Verse the note is anchored to, if any. */
  anchorStart?: number;
}

export interface MarkHit {
  /** Doc id. */
  id: string;
  type: 'highlight' | 'bookmark';
  verseStart: number;
  verseEnd: number;
  /** Verse text with HL markers around matches. */
  text: string;
  label?: string;
  color?: string;
}

export interface TextSegment {
  text: string;
  hit: boolean;
}

/** Splits text with HL markers into plain and highlighted runs (no HTML involved, so nothing to escape). */
export function segments(marked: string): TextSegment[] {
  const out: TextSegment[] = [];
  let hit = false;
  let buf = '';
  for (const ch of marked) {
    if (ch === HL_OPEN || ch === HL_CLOSE) {
      if (buf) out.push({ text: buf, hit });
      buf = '';
      hit = ch === HL_OPEN;
    } else buf += ch;
  }
  if (buf) out.push({ text: buf, hit });
  return out;
}

/** Marked text without markers. */
export const stripMarks = (marked: string): string => marked.split(HL_OPEN).join('').split(HL_CLOSE).join('');
