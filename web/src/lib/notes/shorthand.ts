/**
 * Verse shorthand: "v3", "v7-12" followed by a space or newline expands to a full reference using the most recent
 * reference above it (port of Android `VerseShorthand`).
 */
import { books, findReferences, parseReference, parseWikilink, type BibleRef } from '../bible';
import type { EditState } from './edit';

const SHORTHAND = /\bv(\d+)(?:[-–](\d+))?([ \n])$/i;
const WIKILINK = /\[\[(.*?)\]\]/g;

export function tryExpand(text: string, cursor: number, bookName: (id: number) => string = (b) => books.name(b)): EditState | null {
  const c = Math.min(Math.max(cursor, 0), text.length);
  if (c < 2) return null;
  const last = text[c - 1];
  if (last !== ' ' && last !== '\n') return null;
  const windowStart = Math.max(c - 30, 0);
  const slice = text.slice(windowStart, c);
  const m = SHORTHAND.exec(slice);
  if (!m) return null;
  const vStart = Number.parseInt(m[1]!, 10);
  const vEnd = m[2] ? Number.parseInt(m[2], 10) : undefined;
  const delimiter = m[3]!;
  const shorthandStart = windowStart + m.index;
  const ref = findMostRecentReferenceAbove(text.slice(0, shorthandStart));
  if (!ref) return null;
  const name = bookName(ref.book);
  const expanded =
    vEnd !== undefined && vEnd > vStart ? `${name} ${ref.chapter}:${vStart}-${vEnd}${delimiter}` : `${name} ${ref.chapter}:${vStart}${delimiter}`;
  const newText = text.slice(0, shorthandStart) + expanded + text.slice(c);
  const pos = shorthandStart + expanded.length;
  return { text: newText, start: pos, end: pos };
}

/** The reference (plain or `[[wikilink]]`) that starts closest to the end of `text`. */
export function findMostRecentReferenceAbove(text: string): BibleRef | undefined {
  if (!text.trim()) return undefined;
  let bestPos = -1;
  let best: BibleRef | undefined;
  for (const f of findReferences(text)) {
    if (f.start >= bestPos) {
      bestPos = f.start;
      best = f.ref;
    }
  }
  for (const m of text.matchAll(WIKILINK)) {
    const target = (m[1] ?? '').split('|')[0]!.trim();
    const ref = parseWikilink(target) ?? parseReference(target);
    if (ref && m.index >= bestPos) {
      bestPos = m.index;
      best = ref;
    }
  }
  return best;
}
