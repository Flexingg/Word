/** Pure result merging: client side matching of notes and marks, and assembling the unified result sections. */
import { matchTerms } from './query';
import { HL_CLOSE, HL_OPEN, type BookHit, type LexiconHit, type MarkHit, type NoteHit, type SearchDomain, type VerseHit } from './types';

/** Caps used by the "All" tab (same as Android): a few of each secondary kind, the full verse list. */
export const ALL_LIMIT = 3;

/** Inserts HL markers around every occurrence of any term (case-insensitive, longest first, no overlaps). */
export function markTerms(text: string, terms: string[]): string {
  const ts = [...new Set(terms.filter(Boolean))].sort((a, b) => b.length - a.length);
  if (ts.length === 0) return text;
  const lower = text.toLowerCase();
  // Lower-casing can change string length for rare characters; fall back to unmarked text then.
  if (lower.length !== text.length) return text;
  const ranges: [number, number][] = [];
  for (const t of ts) {
    for (let i = lower.indexOf(t); i !== -1; i = lower.indexOf(t, i + t.length)) {
      if (!ranges.some(([a, b]) => i < b && i + t.length > a)) ranges.push([i, i + t.length]);
    }
  }
  ranges.sort((a, b) => a[0] - b[0]);
  let out = '';
  let pos = 0;
  for (const [a, b] of ranges) {
    out += text.slice(pos, a) + HL_OPEN + text.slice(a, b) + HL_CLOSE;
    pos = b;
  }
  return out + text.slice(pos);
}

/** Markdown to plain text, good enough for a one line excerpt. */
export function plainMarkdown(md: string): string {
  return md
    .replace(/```[\s\S]*?```/g, ' ')
    .replace(/!\[[^\]]*]\([^)]*\)/g, ' ')
    .replace(/\[([^\]]*)]\([^)]*\)/g, '$1')
    .replace(/\[\[([^\]|]*)(?:\|([^\]]*))?]]/g, (_m, a: string, b?: string) => b ?? a)
    .replace(/^\s{0,3}(?:#{1,6}|>|[-*+]|\d+\.)\s+(?:\[[ xX]]\s+)?/gm, '')
    .replace(/[*_`~]+/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

/** A window of about `width` characters around the first match, ellipsised, with matches marked. */
export function excerpt(text: string, terms: string[], width = 140): string {
  const lower = text.toLowerCase();
  let at = -1;
  for (const t of terms) {
    const i = lower.indexOf(t);
    if (i !== -1 && (at === -1 || i < at)) at = i;
  }
  let start = Math.max(0, at === -1 ? 0 : at - Math.floor(width / 3));
  if (start > 0) {
    const sp = text.indexOf(' ', start);
    if (sp !== -1 && sp < start + 12) start = sp + 1;
  }
  const end = Math.min(text.length, start + width);
  const body = text.slice(start, end);
  return (start > 0 ? '…' : '') + markTerms(body, terms) + (end < text.length ? '…' : '');
}

export interface NoteLike {
  id: string;
  kind: string;
  title: string;
  bodyMd: string;
  tags: string[];
  anchorStart?: number;
  updated?: Date;
}

/**
 * Notes whose title, body or tags contain every term (phrases are single terms). Ranked: title hits, then tag hits,
 * then body hits, newest first within a rank. `hash` and `#` in a term match tags without the `#`.
 */
export function matchNotes(notes: readonly NoteLike[], q: string): NoteHit[] {
  const terms = matchTerms(q).map((t) => t.replace(/^#/, ''));
  if (terms.length === 0) return [];
  const scored: { hit: NoteHit; score: number; at: number }[] = [];
  for (const n of notes) {
    const title = n.title.toLowerCase();
    const body = plainMarkdown(n.bodyMd);
    const bodyLower = body.toLowerCase();
    const tags = n.tags.map((t) => t.toLowerCase());
    const found = terms.every((t) => title.includes(t) || bodyLower.includes(t) || tags.some((g) => g.includes(t)));
    if (!found) continue;
    const score = terms.every((t) => title.includes(t)) ? 3 : terms.some((t) => title.includes(t)) ? 2 : terms.some((t) => tags.some((g) => g.includes(t))) ? 1 : 0;
    scored.push({
      score,
      at: n.updated?.getTime() ?? 0,
      hit: {
        id: n.id,
        title: n.title,
        snippet: excerpt(body || n.title, terms),
        kind: n.kind,
        tags: n.tags,
        ...(n.anchorStart !== undefined ? { anchorStart: n.anchorStart } : {}),
      },
    });
  }
  return scored.sort((a, b) => b.score - a.score || b.at - a.at).map((x) => x.hit);
}

export interface MarkLike {
  id: string;
  type: 'highlight' | 'bookmark';
  verseStart: number;
  verseEnd: number;
  label?: string;
  color?: string;
}

/**
 * Highlights and bookmarks whose verse text, bookmark label or reference label contain every term, in verse order.
 * `textOf` gives the verse text, `refLabel` e.g. "John 3:16".
 */
export function matchMarks(
  marks: readonly MarkLike[],
  q: string,
  textOf: (verseId: number) => string | undefined,
  refLabel: (verseId: number) => string,
  inScope: (verseId: number) => boolean = () => true,
): MarkHit[] {
  const terms = matchTerms(q);
  if (terms.length === 0) return [];
  const out: MarkHit[] = [];
  for (const m of marks) {
    if (!inScope(m.verseStart)) continue;
    const text = textOf(m.verseStart) ?? '';
    const hay = `${text} ${m.label ?? ''} ${refLabel(m.verseStart)}`.toLowerCase();
    if (!terms.every((t) => hay.includes(t))) continue;
    out.push({
      id: m.id,
      type: m.type,
      verseStart: m.verseStart,
      verseEnd: m.verseEnd,
      text: markTerms(text, terms),
      ...(m.label ? { label: m.label } : {}),
      ...(m.color ? { color: m.color } : {}),
    });
  }
  return out.sort((a, b) => a.verseStart - b.verseStart || (a.type === b.type ? 0 : a.type === 'highlight' ? -1 : 1));
}

// ---- unified sections ---------------------------------------------------------------------------------------------

export interface ResultSections<R> {
  reference?: R;
  strongs?: { code: string; count: number };
  words: LexiconHit[];
  books: BookHit[];
  notes: NoteHit[];
  marks: MarkHit[];
  verses: VerseHit[];
}

export interface MergeInput<R> {
  reference?: R | undefined;
  strongs?: { code: string; count: number } | undefined;
  words: LexiconHit[];
  books?: BookHit[];
  notes: NoteHit[];
  marks: MarkHit[];
  verses: VerseHit[];
}

export interface MergedResults<R> extends ResultSections<R> {
  /** Sections cut short on the All tab: how many more exist (to render "See all N"). */
  more: { words: number; books: number; notes: number; marks: number };
}

/**
 * Applies the tab to raw results. The reference jump and Strong's header always lead (All and Verses tab; the jump also
 * on the others), the All tab shows the first few books, notes, marks and words with a "more" count, a specific tab shows only
 * its own kind.
 */
export function mergeResults<R>(input: MergeInput<R>, domain: SearchDomain): MergedResults<R> {
  const all = domain === 'all';
  const cut = <T>(items: T[], kind: SearchDomain): { items: T[]; more: number } => {
    if (domain === kind) return { items, more: 0 };
    if (!all) return { items: [], more: 0 };
    return { items: items.slice(0, ALL_LIMIT), more: Math.max(0, items.length - ALL_LIMIT) };
  };
  const words = cut(input.words, 'words');
  const books = cut(input.books ?? [], 'books');
  const notes = cut(input.notes, 'notes');
  const marks = cut(input.marks, 'marks');
  const verses = all || domain === 'verses';
  return {
    ...(input.reference !== undefined ? { reference: input.reference } : {}),
    ...(verses && input.strongs ? { strongs: input.strongs } : {}),
    words: words.items,
    books: books.items,
    notes: notes.items,
    marks: marks.items,
    verses: verses ? input.verses : [],
    more: { words: words.more, books: books.more, notes: notes.more, marks: marks.more },
  };
}

export function isEmpty<R>(r: MergedResults<R>): boolean {
  return !r.reference && !r.strongs && r.words.length + r.books.length + r.notes.length + r.marks.length + r.verses.length === 0;
}
