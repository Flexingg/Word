/**
 * Pasting verse text into a note from a reference typed in it (port of Android `VerseInsert`): finds the reference the
 * cursor sits right after and places the verse as a Markdown quote.
 */
import { findReferences, parseWikilink, type BibleRef } from '../bible';
import { insert, type EditState } from './edit';

export interface Typed {
  ref: BibleRef;
  /** Where the reference's line ends in the text. */
  lineEnd: number;
  /** True when the line holds nothing but the reference (the quote then needs no attribution). */
  wholeLine: boolean;
}

/**
 * The verse reference (`John 3:16`, `Jn 3:16-18` or `[[John 3#16]]`) that ends at `cursor`, ignoring trailing spaces and
 * punctuation. Undefined for chapter-only references, inside quotes, or when the next line is already a quote.
 */
export function typedReferenceAt(text: string, cursor: number): Typed | undefined {
  const c = Math.min(Math.max(cursor, 0), text.length);
  const lineStart = text.lastIndexOf('\n', c - 1) + 1;
  const nl = text.indexOf('\n', c);
  const lineEnd = nl < 0 ? text.length : nl;
  const before = text.slice(lineStart, c);
  if (before.trimStart().startsWith('>')) return undefined;
  const trimmed = before.replace(/[\s.,;)!?]+$/, '');

  let ref: BibleRef | undefined;
  let matchStart: number;
  if (trimmed.endsWith(']]')) {
    const open = trimmed.lastIndexOf('[[');
    if (open < 0) return undefined;
    const target = trimmed.slice(open + 2, trimmed.length - 2).split('|')[0]!.trim();
    ref = parseWikilink(target);
    matchStart = open;
  } else {
    const hits = findReferences(trimmed).filter((h) => h.end === trimmed.length);
    const hit = hits[hits.length - 1];
    ref = hit?.ref;
    matchStart = hit?.start ?? 0;
  }
  if (!ref || ref.verseStart === undefined) return undefined;

  if (lineEnd < text.length) {
    const next = text.slice(lineEnd + 1).split('\n')[0]!;
    if (next.trimStart().startsWith('>')) return undefined;
  }
  const whole = before.slice(0, matchStart).trim() === '' && text.slice(c, lineEnd).trim() === '';
  return { ref, lineEnd, wholeLine: whole };
}

/** `> text`, with ` — attribution` when given; the verse text is kept on one line. */
export function quote(text: string, attribution?: string): string {
  return `> ${text.trim().replace(/\s*\n\s*/g, ' ')}${attribution ? ` — ${attribution}` : ''}`;
}

/** Puts the quote on the line below the reference's line; the cursor lands after it. */
export function insertBelow(text: string, typed: Typed, q: string): EditState {
  const atEnd = typed.lineEnd === text.length;
  const ins = `\n${q}${atEnd ? '\n' : ''}`;
  const pos = typed.lineEnd + ins.length;
  return { text: text.slice(0, typed.lineEnd) + ins + text.slice(typed.lineEnd), start: pos, end: pos };
}

/** Puts the quote as its own line at the cursor, starting a new line first when needed. */
export function insertAtCursor(s: EditState, q: string): EditState {
  const lead = s.start === 0 || s.text[s.start - 1] === '\n' ? '' : '\n';
  return insert(s, `${lead}${q}\n`);
}
