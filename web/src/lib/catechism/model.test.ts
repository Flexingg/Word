import { describe, expect, it } from 'vitest';
import { newCatechismCard, buildQueue, gradeCard, ReviewQueue, newCardsStartedSince, newVerseCard, scheduleOf, addToSummary, emptySummary } from './cards';
import { REVIEW } from './fsrs';
import {
  CAT_LIMITS,
  applyCircleUpdate,
  cardFront,
  catechismSummaries,
  clipCatechism,
  docBytes,
  hasUpdate,
  isMemorized,
  learnFromCircle,
  memorizedCount,
  nextNumber,
  personalFor,
  progressMap,
  readCatechismOfWeek,
  readCircleCatechism,
  toCircleFields,
  type CircleCatechism,
} from './model';

const circleCat: CircleCatechism = {
  id: 'cat-1',
  title: 'Westminster Shorter Catechism',
  description: 'd',
  items: [
    { id: 'i1', n: 1, q: 'What is the chief end of man?', a: 'To glorify God (1 Cor 10:31).' },
    { id: 'i2', n: 2, q: 'What rule?', a: 'The Word of God.' },
  ],
  rev: 1,
  publishedBy: 'u1',
  publishedByName: 'Randall',
  createdMs: 1,
  updatedMs: 2,
};

describe('mapping between circle and personal catechisms', () => {
  it('Learn this copies the catechism, keeps item ids and records the source', () => {
    const mine = learnFromCircle(circleCat, 'circ');
    expect(mine).toEqual({ title: circleCat.title, description: 'd', items: circleCat.items, source: { circle: 'circ', id: 'cat-1', rev: 1 } });
    expect(mine.items[0]).not.toBe(circleCat.items[0]);
    expect(hasUpdate(mine, circleCat)).toBe(false);
    expect(hasUpdate(mine, { rev: 2 })).toBe(true);
    expect(hasUpdate({}, { rev: 2 })).toBe(false);
  });

  it('builds the circle doc fields within the contract limits', () => {
    const f = toCircleFields({ title: `  ${'x'.repeat(300)} `, description: 'd', items: [{ id: 'a', n: 1, q: 'q'.repeat(1200), a: 'a'.repeat(9000) }] });
    expect(f.title).toHaveLength(CAT_LIMITS.title);
    expect(f.items[0]!.q).toHaveLength(CAT_LIMITS.question);
    expect(f.items[0]!.a).toHaveLength(CAT_LIMITS.answer);
    expect(Object.keys(f.items[0]!).sort()).toEqual(['a', 'id', 'n', 'q']);
    expect(clipCatechism({ title: 't', description: '', items: Array.from({ length: 600 }, (_, i) => ({ id: String(i), n: i, q: 'q', a: '' })) }).items).toHaveLength(500);
  });

  it('applies an update: matches by id then number, keeps ids, adds and removes items', () => {
    const mine = learnFromCircle(circleCat, 'circ');
    const updated: CircleCatechism = {
      ...circleCat,
      rev: 2,
      title: 'WSC',
      items: [
        { id: 'i1', n: 1, q: 'What is the chief end of man?', a: 'To glorify God and enjoy him.' }, // changed
        { id: 'zz', n: 3, q: 'New question?', a: 'x' }, // new
      ],
    };
    const r = applyCircleUpdate(mine, updated, 'circ');
    expect(r.data.title).toBe('WSC');
    expect(r.data.source).toEqual({ circle: 'circ', id: 'cat-1', rev: 2 });
    expect(r.data.items.map((i) => i.id)).toEqual(['i1', 'zz']);
    expect(r.changed).toEqual(['i1']);
    expect(r.added).toEqual(['zz']);
    expect(r.removed).toEqual(['i2']);
  });

  it('matches by number when the publisher retyped the file (new ids), so the cards keep their history', () => {
    const mine = learnFromCircle(circleCat, 'circ');
    const retyped: CircleCatechism = { ...circleCat, rev: 2, items: [{ id: 'n1', n: 1, q: 'What is the chief end of man?', a: 'Changed.' }, { id: 'n2', n: 2, q: 'What rule?', a: 'The Word of God.' }] };
    const r = applyCircleUpdate(mine, retyped, 'circ');
    expect(r.data.items.map((i) => i.id)).toEqual(['i1', 'i2']);
    expect(r.changed).toEqual(['i1']);
    expect(r.added).toEqual([]);
    expect(r.removed).toEqual([]);
  });

  it('finds my copy of a circle catechism: learned (by source) or published by me (same id)', () => {
    const mine = [{ id: 'p1', source: { circle: 'circ', id: 'cat-1', rev: 1 } }, { id: 'cat-9' }, { id: 'x' }];
    expect(personalFor(mine, 'circ', { id: 'cat-1' })?.id).toBe('p1');
    expect(personalFor(mine, 'circ', { id: 'cat-9' })?.id).toBe('cat-9');
    expect(personalFor(mine, 'other', { id: 'cat-1' })).toBeUndefined();
  });

  it('reads circle docs and the question of the week leniently', () => {
    expect(readCircleCatechism('c', { title: 't', items: [{ id: 'a', n: 2, q: 'q', a: 'x' }, { nope: 1 }], rev: 3, publishedBy: 'u' })).toMatchObject({ id: 'c', title: 't', rev: 3, items: [{ id: 'a', n: 2, q: 'q', a: 'x' }], publishedBy: 'u' });
    expect(readCircleCatechism('c', {}).rev).toBe(1);
    expect(readCatechismOfWeek({ catechismId: 'c', itemId: 'i', n: 4, q: 'Q?', setBy: 'u', at: 5 })).toEqual({ catechismId: 'c', itemId: 'i', n: 4, q: 'Q?', setBy: 'u', atMs: 5 });
    expect(readCatechismOfWeek({ catechismId: 'c' })).toBeNull();
    expect(readCatechismOfWeek(undefined)).toBeNull();
  });

  it('words the activity summaries as the spec does', () => {
    expect(catechismSummaries.shared('Randall', 'Westminster Shorter Catechism')).toBe('Randall shared the Westminster Shorter Catechism');
    expect(catechismSummaries.questionOfWeek('Randall', 1, 'What is the chief end of man?')).toBe('Randall set the question of the week: Q1. What is the chief end of man?');
  });
});

describe('progress: memorized counts', () => {
  const card = (itemId: string, state: number, stability: number, catechismId = 'p1') => ({ kind: 'catechism', catechismId, itemId, state, stability });
  const items = [{ id: 'i1' }, { id: 'i2' }, { id: 'i3' }];
  it('counts review-state cards with stability >= 21 days', () => {
    expect(isMemorized({ state: REVIEW, stability: 21 })).toBe(true);
    expect(isMemorized({ state: REVIEW, stability: 20.9 })).toBe(false);
    expect(isMemorized({ state: 1, stability: 100 })).toBe(false);
    const cards = [card('i1', 2, 30), card('i2', 2, 5), card('i3', 3, 90), card('gone', 2, 99), card('i1', 2, 99, 'other'), { kind: 'verse', state: 2, stability: 99 }];
    expect(memorizedCount(cards, 'p1', items)).toBe(1);
  });
  it('maps circle catechism ids to my counts', () => {
    const mine = [{ id: 'p1', items, source: { circle: 'circ', id: 'cat-1', rev: 1 } }, { id: 'cat-2', items: [{ id: 'q1' }] }];
    const cards = [card('i1', 2, 30), card('i2', 2, 30), card('q1', 2, 40, 'cat-2')];
    expect(progressMap('circ', ['cat-1', 'cat-2', 'cat-3'], mine, cards)).toEqual({ 'cat-1': 2, 'cat-2': 1 });
  });
});

describe('cards', () => {
  const now = 1_767_258_000_000;
  it('creates catechism cards with zero verse ids and verse cards without a kind', () => {
    const c = newCatechismCard('p1', 'i1', now);
    expect(c).toMatchObject({ kind: 'catechism', catechismId: 'p1', itemId: 'i1', verseStart: 0, verseEnd: 0, state: 0, due: now, clozeStage: 0, stability: 0 });
    const v = newVerseCard(43003018, 43003016, now);
    expect(v.kind).toBeUndefined();
    expect([v.verseStart, v.verseEnd]).toEqual([43003016, 43003018]);
  });

  it('grades a card: schedule, cloze stage and the review log entry', () => {
    const base = { id: 'card1', created: new Date(now), ...newCatechismCard('p1', 'i1', now) };
    const first = gradeCard(base, 3, now);
    expect(first.data.state).toBe(1);
    expect(first.data.reps).toBe(1);
    expect(first.data.kind).toBe('catechism');
    expect(first.data.lastReview).toBe(now);
    expect(first.log).toEqual({ cardId: 'card1', reviewedAt: now, rating: 3, state: 0, elapsedDays: 0, scheduledDays: 10 / 1440 });
    expect(first.logId).toBe(`card1_${now}`);
    const second = gradeCard({ ...first.data, id: 'card1' }, 3, scheduleOf(first.data).due);
    expect(second.data.state).toBe(2);
    expect(second.data.clozeStage).toBe(1); // stability 2.3 >= 2
    expect(second.log.state).toBe(1);
  });

  it('builds the queue: due cards oldest first, then new cards up to the allowance', () => {
    const mk = (id: string, state: number, due: number, createdMin: number) => ({ id, created: new Date(createdMin * 60_000), ...newCatechismCard('p', id, now), state, due });
    const cards = [mk('n2', 0, now, 2), mk('d2', 2, now - 10, 0), mk('n1', 0, now, 1), mk('later', 2, now + 1000, 0), mk('d1', 2, now - 100, 0), mk('n3', 0, now, 3)];
    expect(buildQueue(cards, now, 2).map((c) => c.id)).toEqual(['d1', 'd2', 'n1', 'n2']);
    expect(buildQueue(cards, now, 0).map((c) => c.id)).toEqual(['d1', 'd2']);
    expect(newCardsStartedSince([{ reviewedAt: now, state: 0 }, { reviewedAt: now - 10 * 86_400_000, state: 0 }, { reviewedAt: now, state: 2 }], now - 1000)).toBe(1);
  });

  it('re-queues a card that comes due again within the learn-ahead window', () => {
    const q = new ReviewQueue([{ due: 0, isNew: false, id: 'a' }, { due: 5, isNew: false, id: 'b' }, { due: 9, isNew: true, id: 'c' }]);
    expect(q.current).toMatchObject({ id: 'a' });
    q.answered({ due: 60_000, isNew: false, id: 'a' }, 100);
    expect(q.remaining).toBe(3);
    expect(q.current).toMatchObject({ id: 'b' });
    q.answered({ due: 100 + 86_400_000, isNew: false, id: 'b' }, 100);
    expect(q.remaining).toBe(2);
  });

  it('summarises a session and numbers items', () => {
    const s = addToSummary(addToSummary(emptySummary(), 1, true), 3, false);
    expect(s).toEqual({ reviewed: 2, byRating: { 1: 1, 2: 0, 3: 1, 4: 0 }, newCards: 1 });
    expect(nextNumber([{ id: 'a', n: 4, q: '', a: '' }])).toBe(5);
    expect(nextNumber([])).toBe(1);
    expect(cardFront({ n: 1, q: 'What is the chief end of man?' })).toBe('Q1. What is the chief end of man?');
    expect(docBytes({ title: 'é', description: '', items: [] })).toBeGreaterThan(200);
  });
});
