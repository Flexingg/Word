import { describe, expect, it } from 'vitest';
import type { MemoryCardData } from '../../data/schema';
import { DAY_MS } from '../catechism/fsrs';
import { CSV_HEADER, csvField, csvRowOf, deckCounts, deckStatus, encodeCsv, isoDate, matchesFilter, queueSize, visibleItems, type DeckItem } from './deck';

const NOW = new Date(2026, 5, 10, 12).getTime();
const card = (o: Partial<MemoryCardData> = {}): MemoryCardData => ({ verseStart: 43003016, verseEnd: 43003016, due: NOW, stability: 0, difficulty: 0, reps: 0, lapses: 0, state: 0, step: 0, clozeStage: 0, ...o });
const review = (o: Partial<MemoryCardData> = {}) => card({ state: 2, stability: 5, reps: 2, lastReview: NOW - 3 * DAY_MS, due: NOW + 2 * DAY_MS, ...o });

describe('filters', () => {
  it('matches like Android', () => {
    const fresh = card();
    const due = review({ due: NOW - 1 });
    const later = review();
    const learning = card({ state: 1, reps: 1, due: NOW + 60_000 });
    const mature = review({ stability: 30 });
    expect(matchesFilter(fresh, 'new', NOW)).toBe(true);
    expect(matchesFilter(fresh, 'due', NOW)).toBe(false); // new cards are never "due"
    expect(matchesFilter(due, 'due', NOW)).toBe(true);
    expect(matchesFilter(later, 'due', NOW)).toBe(false);
    expect(matchesFilter(learning, 'learning', NOW)).toBe(true);
    expect(matchesFilter(later, 'learning', NOW)).toBe(true);
    expect(matchesFilter(mature, 'learning', NOW)).toBe(false);
    expect(matchesFilter(mature, 'mature', NOW)).toBe(true);
    expect(deckCounts([fresh, due, later, learning, mature], NOW)).toEqual({ total: 5, due: 1, new: 1, mature: 1 });
  });
  it('searches every word in reference or text', () => {
    const items: DeckItem[] = [
      { card: card(), reference: 'John 3:16', text: 'For God so loved the world' },
      { card: card({ verseStart: 45008028 }), reference: 'Romans 8:28', text: 'all things work together' },
    ];
    expect(visibleItems(items, 'all', 'john loved', NOW)).toHaveLength(1);
    expect(visibleItems(items, 'all', 'JOHN romans', NOW)).toHaveLength(0);
    expect(visibleItems(items, 'all', '  ', NOW)).toHaveLength(2);
    expect(visibleItems(items, 'due', '', NOW)).toHaveLength(0);
  });
});

describe('status and queue', () => {
  it('labels', () => {
    expect(deckStatus(card(), NOW)).toBe('New');
    expect(deckStatus(review({ due: NOW - 1 }), NOW)).toBe('Due now');
    expect(deckStatus(card({ state: 1, reps: 1, due: NOW - 1 }), NOW)).toBe('Due now (learning)');
    expect(deckStatus(card({ state: 3, reps: 1, due: NOW - 1 }), NOW)).toBe('Due now (relearning)');
    expect(deckStatus(review(), NOW)).toBe('Due in 2d');
  });
  it('queue size = due plus the new cards still allowed today', () => {
    const created = new Date(NOW);
    const cards = [...Array.from({ length: 8 }, () => ({ ...card(), created })), { ...review({ due: NOW - 5 }), created }, { ...review(), created }];
    expect(queueSize(cards, NOW, 0)).toBe(6);
    expect(queueSize(cards, NOW, 3)).toBe(3);
    expect(queueSize(cards, NOW, 9)).toBe(1);
  });
});

describe('CSV', () => {
  it('encodes the Android header and quoting', () => {
    expect(CSV_HEADER).toBe('reference,text,due,interval_days');
    expect(csvField('plain')).toBe('plain');
    expect(csvField('a,b')).toBe('"a,b"');
    expect(csvField('say "hi"')).toBe('"say ""hi"""');
    expect(csvField('l1\nl2')).toBe('"l1\nl2"');
    const csv = encodeCsv([
      { reference: 'John 3:16', text: 'For God, so "loved"', due: '2026-06-12', intervalDays: 5 },
      { reference: 'Romans 8:28', text: 'x', due: '2026-06-13', intervalDays: 2.5 },
    ]);
    expect(csv).toBe('reference,text,due,interval_days\r\nJohn 3:16,"For God, so ""loved""",2026-06-12,5\r\nRomans 8:28,x,2026-06-13,2.5\r\n');
  });
  it('rows: interval between last review and due, 0 for new cards', () => {
    expect(csvRowOf(card(), 'R', 'T')).toEqual({ reference: 'R', text: 'T', due: isoDate(NOW), intervalDays: 0 });
    expect(csvRowOf(review({ lastReview: NOW - DAY_MS, due: NOW + 1.54 * DAY_MS }), 'R', 'T').intervalDays).toBe(2.5);
    expect(isoDate(new Date(2026, 0, 5).getTime())).toBe('2026-01-05');
  });
});
