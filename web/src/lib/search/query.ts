/** Pure query building: user text -> FTS5 MATCH expressions, scopes -> verse id ranges, query classification. */
import { books, parseReference, parseStrongs, type BibleRef } from '../bible';
import type { Scope } from './types';

export interface QueryTerm {
  text: string;
  /** Written in "quotes": match the words as an exact phrase. */
  phrase: boolean;
}

/** Splits `love "lamp to my feet" OR light` into terms; a bare uppercase OR is kept as the string 'OR'. */
export function tokenize(q: string): (QueryTerm | 'OR')[] {
  const out: (QueryTerm | 'OR')[] = [];
  const re = /"([^"]*)"?|(\S+)/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(q))) {
    if (m[1] !== undefined) {
      const text = words(m[1]).join(' ');
      if (text) out.push({ text, phrase: true });
    } else if (m[2] === 'OR') {
      out.push('OR');
    } else {
      for (const w of words(m[2] ?? '')) out.push({ text: w, phrase: false });
    }
  }
  return out;
}

/** Letters, digits and apostrophes only; everything else is a separator (so FTS operators can never leak in). */
function words(s: string): string[] {
  return s.split(/[^\p{L}\p{N}']+/u).map((w) => w.replace(/^'+|'+$/g, '')).filter(Boolean);
}

const quote = (s: string) => `"${s.replace(/"/g, '""')}"`;

/**
 * FTS5 expression for the verse/lexicon index: every word is quoted (implicit AND), quotes make phrases, `OR` works,
 * and the last word is a prefix match (`lam*`) so results appear while typing. Returns null when nothing is searchable.
 */
export function buildFtsQuery(q: string, opts: { prefix?: boolean } = {}): string | null {
  const prefix = opts.prefix ?? true;
  const toks = tokenize(q);
  const lastRaw = toks[toks.length - 1];
  // Trim dangling ORs.
  while (toks[0] === 'OR') toks.shift();
  while (toks[toks.length - 1] === 'OR') toks.pop();
  if (toks.length === 0) return null;
  const endsOpen = prefix && !/["\s]$/.test(q) && typeof lastRaw === 'object' && !lastRaw.phrase;
  const parts: string[] = [];
  toks.forEach((t, i) => {
    if (t === 'OR') {
      parts.push('OR');
      return;
    }
    const last = i === toks.length - 1;
    // Single letters as prefixes would match half the Bible; require two characters.
    parts.push(quote(t.text) + (last && endsOpen && t.text.length >= 2 ? '*' : ''));
  });
  return parts.join(' ');
}

/** Lower-cased words a client side matcher (notes, marks) must all find; phrases stay together. */
export function matchTerms(q: string): string[] {
  const out: string[] = [];
  for (const t of tokenize(q)) if (t !== 'OR') out.push(t.text.toLowerCase());
  return out;
}

/** Inclusive verse id range of a scope. */
export function scopeRange(scope: Scope): { min: number; max: number } {
  let first = 1;
  let last = 66;
  if (scope.kind === 'ot') last = 39;
  else if (scope.kind === 'nt') first = 40;
  else if (scope.kind === 'book') first = last = scope.book;
  return { min: first * 1_000_000, max: (last + 1) * 1_000_000 - 1 };
}

export function scopeLabel(scope: Scope): string {
  if (scope.kind === 'ot') return 'Old Testament';
  if (scope.kind === 'nt') return 'New Testament';
  if (scope.kind === 'book') return books.name(scope.book);
  return 'Whole Bible';
}

export type QueryKind =
  | { kind: 'empty' }
  | { kind: 'strongs'; code: string }
  | { kind: 'text' };

/** What a trimmed query is: nothing, a Strong's number (G26, h2617), or words. */
export function classifyQuery(q: string): QueryKind {
  const t = q.trim();
  if (!t) return { kind: 'empty' };
  const code = parseStrongs(t);
  return code ? { kind: 'strongs', code } : { kind: 'text' };
}

/** The "Go to ..." reference of a query, if it is one. A bare Strong's code or lone number is not a reference. */
export function referenceOf(q: string): BibleRef | undefined {
  const t = q.trim();
  if (!t || parseStrongs(t)) return undefined;
  return parseReference(t);
}
