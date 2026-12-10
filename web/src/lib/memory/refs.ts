/** Turns what the user types in "Add a verse" into a verse-id range (the Android card key: first..last VerseId). */
import { parseReference, refRange } from '../bible';

export const MAX_VERSES = 40;

/** `John 3:16-18` -> { start, end }. A whole chapter is allowed (the text shown is cut at 40 verses). Undefined for junk. */
export function rangeFromInput(text: string): { start: number; end: number } | undefined {
  const ref = parseReference(text.trim());
  if (!ref) return undefined;
  const r = refRange(ref);
  return { start: Math.min(r.start, r.end), end: Math.max(r.start, r.end) };
}
