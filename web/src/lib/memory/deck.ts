/**
 * The memory verse deck: filters, search, counts, status labels and the CSV export. A port of Android
 * `feature/memory/DeckModel.kt`, `core/model/.../memory/MemoryCsv.kt` and the queue part of `MemoryRepository`. Pure.
 */
import type { MemoryCardData } from '../../data/schema';
import { NEW_CARDS_PER_DAY, buildQueue, isNewCard } from '../catechism/cards';
import { DAY_MS, REVIEW, formatInterval, MATURE_STABILITY_DAYS } from '../catechism/fsrs';

export type DeckFilter = 'all' | 'due' | 'new' | 'learning' | 'mature';
export const DECK_FILTERS: readonly { id: DeckFilter; label: string }[] = [
  { id: 'all', label: 'All' },
  { id: 'due', label: 'Due' },
  { id: 'new', label: 'New' },
  { id: 'learning', label: 'Learning' },
  { id: 'mature', label: 'Mature' },
];

/** Verse cards (Android: every card whose kind is not `catechism`). */
export const isVerseCard = (c: Pick<MemoryCardData, 'kind'>): boolean => c.kind !== 'catechism';

/** Known well: a graduated card whose memory should last three weeks or more (Android `MemoryCard.isMature`). */
export const isMatureCard = (c: MemoryCardData): boolean => c.state === REVIEW && c.stability >= MATURE_STABILITY_DAYS;

/** Android `DeckFilter.matches`. */
export function matchesFilter(c: MemoryCardData, f: DeckFilter, now: number): boolean {
  switch (f) {
    case 'all':
      return true;
    case 'due':
      return !isNewCard(c) && c.due <= now;
    case 'new':
      return isNewCard(c);
    case 'learning':
      return !isNewCard(c) && !isMatureCard(c);
    case 'mature':
      return isMatureCard(c);
  }
}

export interface DeckItem<C extends MemoryCardData = MemoryCardData> {
  card: C;
  reference: string;
  text: string;
}

/** Items passing the filter whose reference or text contains every word of the query (ignoring case). */
export function visibleItems<C extends MemoryCardData>(items: readonly DeckItem<C>[], filter: DeckFilter, query: string, now: number): DeckItem<C>[] {
  const words = query.toLowerCase().split(/[ \t]+/).filter((w) => w.trim() !== '');
  return items.filter((i) => matchesFilter(i.card, filter, now) && words.every((w) => i.reference.toLowerCase().includes(w) || i.text.toLowerCase().includes(w)));
}

/** "New", "Due now", "Due now (learning)", "Due in 3d" (Android `Deck.status`). */
export function deckStatus(c: MemoryCardData, now: number): string {
  if (isNewCard(c)) return 'New';
  if (c.due <= now) return c.state === REVIEW ? 'Due now' : `Due now (${c.state === 3 ? 'relearning' : 'learning'})`;
  return `Due in ${formatInterval(c.due - now)}`;
}

export interface DeckCounts {
  total: number;
  due: number;
  new: number;
  mature: number;
}
export const deckCounts = (cards: readonly MemoryCardData[], now: number): DeckCounts => ({
  total: cards.length,
  due: cards.filter((c) => matchesFilter(c, 'due', now)).length,
  new: cards.filter(isNewCard).length,
  mature: cards.filter(isMatureCard).length,
});

/** The "memory due" count of Today: cards a review sitting would hold (due now plus new cards still allowed today), all kinds. */
export function queueSize(cards: readonly (MemoryCardData & { created: Date })[], now: number, newStartedToday: number): number {
  return buildQueue(cards, now, Math.max(0, NEW_CARDS_PER_DAY - newStartedToday)).length;
}

/** Midnight of the local day containing `now`. */
export const startOfDay = (now: number): number => {
  const d = new Date(now);
  return new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
};

// ---- CSV (Android MemoryCsv, RFC 4180) ----

export const CSV_HEADER = 'reference,text,due,interval_days';

export interface CsvRow {
  reference: string;
  text: string;
  due: string;
  intervalDays: number;
}

/** Quotes a field when it holds a comma, quote or line break. */
export const csvField = (v: string): string => (/[,"\n\r]/.test(v) ? `"${v.replaceAll('"', '""')}"` : v);

/** Whole numbers without decimals, others with one ("5", "2.5"). */
const formatDays = (d: number): string => (Number.isInteger(d) ? String(d) : d.toFixed(1));

export function encodeCsv(rows: readonly CsvRow[]): string {
  let out = `${CSV_HEADER}\r\n`;
  for (const r of rows) out += `${csvField(r.reference)},${csvField(r.text)},${csvField(r.due)},${formatDays(r.intervalDays)}\r\n`;
  return out;
}

/** Local calendar date, `yyyy-mm-dd` (Java `LocalDate.toString`). */
export const isoDate = (ms: number): string => {
  const d = new Date(ms);
  return `${String(d.getFullYear()).padStart(4, '0')}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};

/** One CSV row for a card: days between the last review and the due date (0 for a new card), to one decimal. */
export function csvRowOf(card: MemoryCardData, reference: string, text: string): CsvRow {
  const interval = card.lastReview != null ? (card.due - card.lastReview) / DAY_MS : 0;
  return { reference, text, due: isoDate(card.due), intervalDays: Math.round(interval * 10) / 10 };
}
