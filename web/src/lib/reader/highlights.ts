/** Highlight range math (port of Android `HighlightMath`) and per-verse lookup. */
import type { HighlightColorId } from '../../data/schema';

export interface HlRange {
  id: string;
  verseStart: number;
  verseEnd: number;
  color: HighlightColorId;
}

export interface HighlightChange {
  /** Ids of highlight docs to remove (tombstone). */
  remove: string[];
  /** New ranges to write (new docs). */
  add: { verseStart: number; verseEnd: number; color: HighlightColorId }[];
}

/**
 * Applies `color` (or clears when null) to start..end. Overlapping ranges are trimmed or split, so highlights never
 * overlap each other.
 */
export function applyHighlight(existing: readonly HlRange[], start: number, end: number, color: HighlightColorId | null): HighlightChange {
  const remove: string[] = [];
  const add: HighlightChange['add'] = [];
  for (const h of existing) {
    if (h.verseEnd < start || h.verseStart > end) continue;
    remove.push(h.id);
    if (h.verseStart < start) add.push({ verseStart: h.verseStart, verseEnd: start - 1, color: h.color });
    if (h.verseEnd > end) add.push({ verseStart: end + 1, verseEnd: h.verseEnd, color: h.color });
  }
  if (color) add.push({ verseStart: start, verseEnd: end, color });
  return { remove, add };
}

/** Binary-searchable lookup: colour of the highlight covering a verse. */
export class HighlightIndex {
  private readonly sorted: HlRange[];
  constructor(ranges: readonly HlRange[]) {
    this.sorted = [...ranges].sort((a, b) => a.verseStart - b.verseStart);
  }
  colorAt(verse: number): HighlightColorId | undefined {
    let lo = 0;
    let hi = this.sorted.length - 1;
    let found = -1;
    while (lo <= hi) {
      const mid = (lo + hi) >> 1;
      if (this.sorted[mid]!.verseStart <= verse) {
        found = mid;
        lo = mid + 1;
      } else hi = mid - 1;
    }
    // Ranges should not overlap, but tolerate it: look back a little for one that still covers the verse.
    for (let i = found; i >= 0 && i > found - 4; i--) {
      const h = this.sorted[i]!;
      if (verse >= h.verseStart && verse <= h.verseEnd) return h.color;
    }
    return undefined;
  }
}
