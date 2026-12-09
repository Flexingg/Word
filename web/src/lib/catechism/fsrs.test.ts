/** Ported from Android `FsrsTest` (same vectors), so a card stays compatible across devices. */
import { describe, expect, it } from 'vitest';
import { AGAIN, DAY_MS, DEFAULT_WEIGHTS, EASY, Fsrs, GOOD, HARD, LEARNING, NEW, RELEARNING, REVIEW, formatInterval, newSchedule, type FsrsCard, type Rating } from './fsrs';

const fsrs = new Fsrs();
const t0 = 1_767_258_000_000;
const minute = 60_000;
const fresh = () => newSchedule(t0);

describe('FSRS-6', () => {
  it('has the 21 published default weights', () => {
    expect(DEFAULT_WEIGHTS).toHaveLength(21);
    expect(DEFAULT_WEIGHTS.slice(0, 4)).toEqual([0.212, 1.2931, 2.3065, 8.2956]);
    expect(DEFAULT_WEIGHTS[20]).toBe(0.1542);
  });

  it('uses the learning steps, then graduates', () => {
    const first = fsrs.review(fresh(), GOOD, t0);
    expect(first.state).toBe(LEARNING);
    expect(first.due).toBe(t0 + 10 * minute);
    const second = fsrs.review(first, GOOD, first.due);
    expect(second.state).toBe(REVIEW);
    expect(second.due - first.due).toBe(2 * DAY_MS);
  });

  it('restarts the steps on Again, graduates at once on Easy, and waits between steps on Hard', () => {
    const first = fsrs.review(fresh(), GOOD, t0);
    const again = fsrs.review(first, AGAIN, first.due);
    expect(again.state).toBe(LEARNING);
    expect(again.due - first.due).toBe(minute);
    const easy = fsrs.review(fresh(), EASY, t0);
    expect(easy.state).toBe(REVIEW);
    expect(Math.floor((easy.due - t0) / DAY_MS)).toBe(8);
    const hard = fsrs.review(fresh(), HARD, t0);
    expect(hard.state).toBe(LEARNING);
    expect(hard.step).toBe(0);
    expect(hard.due).toBe(t0 + (1 * minute + 10 * minute) / 2);
  });

  it('starts from the published initial stabilities and difficulties', () => {
    const expected: [Rating, number][] = [[AGAIN, 0.212], [HARD, 1.2931], [GOOD, 2.3065], [EASY, 8.2956]];
    for (const [rating, s] of expected) expect(fsrs.review(fresh(), rating, t0).stability).toBeCloseTo(s, 9);
    expect(fsrs.review(fresh(), GOOD, t0).difficulty).toBeCloseTo(2.1181, 3);
    expect(fsrs.review(fresh(), EASY, t0).difficulty).toBeCloseTo(1.0, 9);
  });

  it('replays a known sequence to the Android reference intervals', () => {
    let card: FsrsCard = fresh();
    let now = t0;
    const review = (rating: Rating) => {
      card = fsrs.review(card, rating, now);
      now = card.due;
      return card;
    };
    const days = () => Math.floor((card.due - card.lastReview!) / DAY_MS);
    review(GOOD);
    review(GOOD);
    expect(card.state).toBe(REVIEW);
    const intervals = [days()];
    for (let i = 0; i < 4; i++) {
      review(GOOD);
      intervals.push(days());
    }
    expect(intervals).toEqual([2, 11, 46, 163, 498]);
    expect(card.stability).toBeCloseTo(497.88, 2);
    expect(card.difficulty).toBeCloseTo(2.084, 3);

    review(AGAIN);
    expect(card.state).toBe(RELEARNING);
    expect(card.lapses).toBe(1);
    expect(card.stability).toBeCloseTo(6.89, 2);
    expect(card.due - card.lastReview!).toBe(10 * minute);
    review(GOOD);
    expect(card.state).toBe(REVIEW);
    expect(days()).toBe(7);
    review(GOOD);
    expect(days()).toBe(17);
    review(HARD);
    expect(days()).toBe(29);
    review(EASY);
    expect(days()).toBe(76);
    expect(card.reps).toBe(11);
  });

  it('never schedules a harder grade later than an easier one', () => {
    let card = fsrs.review(fsrs.review(fresh(), GOOD, t0), GOOD, t0 + 10 * minute);
    let now = card.due;
    for (let i = 0; i < 6; i++) {
      const p = fsrs.preview(card, now);
      const due = [1, 2, 3, 4].map((r) => p[r as Rating].due);
      expect(due.every((d, k) => k === 0 || due[k - 1]! <= d)).toBe(true);
      card = p[GOOD];
      now = card.due;
    }
  });

  it('retrievability is 90% at the stability in days; early reviews grow stability less', () => {
    const card = fsrs.review(fsrs.review(fresh(), GOOD, t0), GOOD, t0 + 10 * minute);
    expect(fsrs.retrievability({ ...card, stability: 11 }, card.lastReview! + 11 * DAY_MS)).toBeCloseTo(0.9, 9);
    expect(fsrs.retrievability(fresh(), t0)).toBe(0);
    const early = fsrs.review(card, GOOD, card.lastReview! + DAY_MS);
    const onTime = fsrs.review(card, GOOD, card.due);
    expect(early.stability).toBeLessThan(onTime.stability);
  });

  it('uses the short-term formula within a day and caps intervals', () => {
    const r = fsrs.review(fsrs.review(fsrs.review(fresh(), EASY, t0), GOOD, t0 + 1000), GOOD, t0 + 2000);
    expect(r.stability).toBeGreaterThanOrEqual(8.2956);
    expect(fsrs.intervalDays(0.001)).toBe(1);
    expect(fsrs.intervalDays(1e9)).toBe(36_500);
    expect(NEW).toBe(0);
  });
});

describe('formatInterval (Android IntervalFormat)', () => {
  it('matches the labels', () => {
    expect(formatInterval(30_000)).toBe('<1m');
    expect(formatInterval(10 * minute)).toBe('10m');
    expect(formatInterval(3 * 3_600_000)).toBe('3h');
    expect(formatInterval(3 * DAY_MS)).toBe('3d');
    expect(formatInterval(76 * DAY_MS)).toBe('2.5mo');
    expect(formatInterval(60 * DAY_MS)).toBe('2mo');
    expect(formatInterval(475 * DAY_MS)).toBe('1.3y');
  });
});
