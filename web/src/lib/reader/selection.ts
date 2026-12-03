/** Verse selection helpers: toggling, range extension, contiguous runs, share text. */
import { books, decodeVerseId, formatSelection } from '../bible';

/** Tap toggles one verse. Returns a new sorted array. */
export function toggleVerse(sel: readonly number[], id: number): number[] {
  return sel.includes(id) ? sel.filter((x) => x !== id) : [...sel, id].sort((a, b) => a - b);
}

/** Shift-click: select everything between the anchor (last toggled verse) and `id` that exists in `order`. */
export function extendTo(sel: readonly number[], anchor: number | undefined, id: number, order: readonly number[]): number[] {
  if (anchor === undefined) return toggleVerse(sel, id);
  const a = order.indexOf(anchor);
  const b = order.indexOf(id);
  if (a < 0 || b < 0) return toggleVerse(sel, id);
  const [lo, hi] = a < b ? [a, b] : [b, a];
  return [...new Set([...sel, ...order.slice(lo, hi + 1)])].sort((x, y) => x - y);
}

/** Groups verse ids into contiguous runs (`{start, end}` inclusive). */
export function runsOf(ids: readonly number[]): { start: number; end: number }[] {
  const sorted = [...new Set(ids)].sort((a, b) => a - b);
  const out: { start: number; end: number }[] = [];
  for (const id of sorted) {
    const last = out[out.length - 1];
    if (last && id === last.end + 1) last.end = id;
    else out.push({ start: id, end: id });
  }
  return out;
}

/** Plain share text: `[16] For God so loved...` lines plus a reference footer (Android `shareText`). */
export function shareText(verses: readonly { id: number; text: string }[], translation = 'BSB'): string {
  const sorted = [...verses].sort((a, b) => a.id - b.id);
  if (!sorted.length) return '';
  let out = '';
  sorted.forEach((v, i) => {
    if (i > 0) out += v.id === sorted[i - 1]!.id + 1 ? ' ' : '\n';
    if (sorted.length > 1) out += `[${decodeVerseId(v.id).verse}] `;
    out += v.text;
  });
  return `${out}\n— ${formatSelection(sorted.map((v) => v.id))} (${translation})`;
}

/** Note anchor for a selection: first..last verse. */
export function noteAnchor(ids: readonly number[]): { start: number; end: number } {
  const sorted = [...ids].sort((a, b) => a - b);
  return { start: sorted[0]!, end: sorted[sorted.length - 1]! };
}

export const bookName = (id: number) => books.name(id);
