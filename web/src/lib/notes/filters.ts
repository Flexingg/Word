/** Pure list logic for the Notes screen: search, filters, tag counts, timeline grouping. */
import { books, decodeVerseId } from '../bible';
import type { NoteKind } from '../../data/schema';
import { preview } from './markdown';
import * as RefText from './refText';

export interface ListNote {
  id: string;
  kind: NoteKind;
  title: string;
  bodyMd: string;
  tags: string[];
  anchorStart?: number;
  anchorEnd?: number;
  bookId?: string;
  bookTitle?: string;
  bookSection?: number;
  bookStart?: number;
  bookEnd?: number;
  bookQuote?: string;
  day?: string;
  updated: Date;
}

export type KindFilter = 'all' | NoteKind;
export interface NoteFilter {
  query: string;
  kind: KindFilter;
  tag: string | null;
  book: number | null;
}
export const NO_FILTER: NoteFilter = { query: '', kind: 'all', tag: null, book: null };

export const KIND_LABELS: Record<NoteKind, string> = { free: 'Free', verse: 'Verse', chapter: 'Chapter', plan: 'Plan', day: 'Day', book: 'Book' };

export const noteBook = (n: ListNote): number | undefined => (n.anchorStart !== undefined ? decodeVerseId(n.anchorStart).book : undefined);

export function refLabelOf(
  n: Pick<ListNote, 'anchorStart' | 'anchorEnd' | 'bookId' | 'bookTitle' | 'bookSection' | 'bookStart' | 'bookEnd'>,
): string | undefined {
  if (n.anchorStart !== undefined) return RefText.label(n.anchorStart, n.anchorEnd);
  if (n.bookId) {
    const title = n.bookTitle || n.bookId;
    const sec = n.bookSection !== undefined ? ` · §${n.bookSection + 1}` : '';
    const para =
      n.bookStart !== undefined && n.bookStart > 0
        ? `, ¶${n.bookEnd !== undefined && n.bookEnd > n.bookStart ? `${n.bookStart}-${n.bookEnd}` : n.bookStart}`
        : '';
    return `${title}${sec}${para}`;
  }
  return undefined;
}

/** Title shown in lists: the title, else the reference, else the first line of the body, else "Untitled". */
export function displayTitle(n: ListNote): string {
  const t = n.title.trim();
  if (t) return t;
  const ref = refLabelOf(n);
  if (ref) return ref;
  const first = preview(n.bodyMd, 60);
  return first || 'Untitled note';
}

export function matches(n: ListNote, f: NoteFilter): boolean {
  if (f.kind !== 'all' && n.kind !== f.kind) return false;
  if (f.tag !== null && !n.tags.some((t) => t.toLowerCase() === f.tag!.toLowerCase())) return false;
  if (f.book !== null && noteBook(n) !== f.book) return false;
  const q = f.query.trim().toLowerCase();
  if (!q) return true;
  const hay = [n.title, n.bodyMd, n.tags.join(' '), refLabelOf(n) ?? ''].join('\n').toLowerCase();
  return q.split(/\s+/).every((w) => hay.includes(w));
}

/** Matching notes, most recently updated first. */
export function filterNotes<T extends ListNote>(notes: readonly T[], f: NoteFilter): T[] {
  return notes.filter((n) => matches(n, f)).sort((a, b) => b.updated.getTime() - a.updated.getTime());
}

export interface TagCount {
  tag: string;
  count: number;
}

/** Tags with counts, most used first then alphabetical. Case-insensitive; shows the first spelling met. */
export function tagCounts(notes: readonly ListNote[]): TagCount[] {
  const map = new Map<string, TagCount>();
  for (const n of notes)
    for (const t of n.tags) {
      const k = t.toLowerCase();
      const cur = map.get(k);
      if (cur) cur.count++;
      else map.set(k, { tag: t, count: 1 });
    }
  return [...map.values()].sort((a, b) => b.count - a.count || a.tag.localeCompare(b.tag));
}

/** Books that have anchored notes, in canonical order. */
export function booksWithNotes(notes: readonly ListNote[]): { book: number; name: string; count: number }[] {
  const counts = new Map<number, number>();
  for (const n of notes) {
    const b = noteBook(n);
    if (b !== undefined) counts.set(b, (counts.get(b) ?? 0) + 1);
  }
  return [...counts].sort(([a], [b]) => a - b).map(([book, count]) => ({ book, name: books.name(book), count }));
}

export interface TimelineGroup<T> {
  key: string;
  title: string;
  notes: T[];
}

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];

function startOfDay(d: Date): number {
  return new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
}

/** Today / This week (the last 7 days) / one group per month (with the year when it is not the current one). Input order is kept. */
export function timeline<T extends { updated: Date }>(notes: readonly T[], now: Date = new Date()): TimelineGroup<T>[] {
  const today = startOfDay(now);
  const weekAgo = today - 6 * 86_400_000;
  const groups: TimelineGroup<T>[] = [];
  const put = (key: string, title: string, n: T) => {
    const g = groups.find((x) => x.key === key);
    if (g) g.notes.push(n);
    else groups.push({ key, title, notes: [n] });
  };
  for (const n of notes) {
    const d = startOfDay(n.updated);
    if (d >= today) put('today', 'Today', n);
    else if (d >= weekAgo) put('week', 'This week', n);
    else {
      const y = n.updated.getFullYear();
      const m = n.updated.getMonth();
      put(`${y}-${m}`, y === now.getFullYear() ? MONTHS[m]! : `${MONTHS[m]} ${y}`, n);
    }
  }
  return groups;
}

/** yyyy-MM-dd in local time. */
export function isoDay(d: Date = new Date()): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** "Journal - Monday, November 9", the default title of a new day note. */
export function dayTitle(day: string): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(day);
  if (!m) return '';
  const d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  const dow = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'][d.getDay()]!;
  return `Journal - ${dow}, ${MONTHS[d.getMonth()]} ${d.getDate()}`;
}
