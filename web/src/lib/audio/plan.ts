/** Today's plan as a listening queue (kept light: whole chapters of the readings of the current day). */
import { parseReference, type BibleRef } from '../bible';
import type { QueueItem } from '../stores/player';

/** Local date as yyyy-MM-dd. */
export function isoDate(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** 1-based plan day for `today` given the start date (Android `PlanSchedule.dayNumber`); local calendar days. */
export function planDayNumber(startIso: string, today: Date): number {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(startIso);
  if (!m) return 0;
  const start = Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  const now = Date.UTC(today.getFullYear(), today.getMonth(), today.getDate());
  return Math.round((now - start) / 86_400_000) + 1;
}

/** Expands readings such as "John 3:1-21" or "Genesis 1-3" into chapters to play, in order, without duplicates. */
export function referencesToQueue(references: readonly string[], chapterCount: (book: number) => number): QueueItem[] {
  const out: QueueItem[] = [];
  const seen = new Set<number>();
  for (const text of references) {
    const ref: BibleRef | undefined = parseReference(text);
    if (!ref) continue;
    const last = Math.min(chapterCount(ref.book) || ref.chapter, ref.endChapter ?? ref.chapter);
    for (let c = ref.chapter; c <= last; c++) {
      const key = ref.book * 1000 + c;
      if (seen.has(key)) continue;
      seen.add(key);
      const first = c === ref.chapter && ref.verseStart && ref.verseStart > 1 ? { fromVerse: ref.verseStart } : {};
      out.push({ book: ref.book, chapter: c, ...first });
    }
  }
  return out;
}
