/**
 * FSRS-6, a port of Android `core/model/.../memory/Fsrs.kt` (same formulas, 21 default weights, learning steps and no
 * interval fuzzing), so a card scheduled on the web continues seamlessly on Android. Pure: no clock, no storage.
 * Times are epoch milliseconds, stability is in days, difficulty is 1..10.
 */

export type Rating = 1 | 2 | 3 | 4;
export const AGAIN: Rating = 1;
export const HARD: Rating = 2;
export const GOOD: Rating = 3;
export const EASY: Rating = 4;
export const RATINGS: readonly Rating[] = [AGAIN, HARD, GOOD, EASY];

/** `CardState` ids as stored in `memoryCards.state`. */
export const NEW = 0;
export const LEARNING = 1;
export const REVIEW = 2;
export const RELEARNING = 3;
export type CardState = 0 | 1 | 2 | 3;

export interface FsrsCard {
  due: number;
  state: CardState;
  step: number;
  stability: number;
  difficulty: number;
  lastReview: number | null;
  reps: number;
  lapses: number;
}

export const DAY_MS = 86_400_000;
const MINUTE_MS = 60_000;

export const DEFAULT_WEIGHTS: readonly number[] = [
  0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912,
  0.0658, 0.1542,
];

export interface FsrsParameters {
  weights: readonly number[];
  desiredRetention: number;
  learningSteps: readonly number[];
  relearningSteps: readonly number[];
  maximumIntervalDays: number;
}

export const DEFAULT_PARAMETERS: FsrsParameters = {
  weights: DEFAULT_WEIGHTS,
  desiredRetention: 0.9,
  learningSteps: [1 * MINUTE_MS, 10 * MINUTE_MS],
  relearningSteps: [10 * MINUTE_MS],
  maximumIntervalDays: 36_500,
};

/** A brand-new card, due at `now`. */
export const newSchedule = (now: number): FsrsCard => ({ due: now, state: NEW, step: 0, stability: 0, difficulty: 0, lastReview: null, reps: 0, lapses: 0 });

/** Whole days since the last review as of `now`, never negative; null for a card that was never reviewed. */
export const elapsedDays = (card: FsrsCard, now: number): number | null =>
  card.lastReview === null ? null : Math.max(0, Math.trunc((now - card.lastReview) / DAY_MS));

const MIN_STABILITY = 0.001;
const MIN_DIFFICULTY = 1.0;
const MAX_DIFFICULTY = 10.0;
const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));
/** Kotlin `Double.roundToLong()`: half rounds up. */
const roundHalfUp = (v: number) => Math.floor(v + 0.5);

export class Fsrs {
  private readonly w: readonly number[];
  private readonly decay: number;
  private readonly factor: number;

  constructor(readonly parameters: FsrsParameters = DEFAULT_PARAMETERS) {
    if (parameters.weights.length !== 21) throw new Error('FSRS-6 takes 21 weights');
    this.w = parameters.weights;
    this.decay = -this.w[20]!;
    this.factor = Math.pow(0.9, 1 / this.decay) - 1;
  }

  /** Probability of recalling `card` at `now` (0 for a card without memory). */
  retrievability(card: FsrsCard, now: number): number {
    if (card.stability <= 0 || card.lastReview === null) return 0;
    return this.r(elapsedDays(card, now) ?? 0, card.stability);
  }

  private r(elapsed: number, stability: number): number {
    return Math.pow(1 + (this.factor * elapsed) / stability, this.decay);
  }

  /** The card after being reviewed at `now` with `rating`. */
  review(card: FsrsCard, rating: Rating, now: number): FsrsCard {
    const grade = rating;
    const elapsed = elapsedDays(card, now);
    let next: FsrsCard = { ...card, lastReview: now, reps: card.reps + 1 };
    if (card.stability <= 0) {
      next = { ...next, stability: Math.max(MIN_STABILITY, this.w[grade - 1]!), difficulty: this.initialDifficulty(grade) };
    } else if (elapsed !== null && elapsed < 1) {
      next = { ...next, stability: this.shortTermStability(card.stability, grade), difficulty: this.nextDifficulty(card.difficulty, grade) };
    } else {
      next = {
        ...next,
        stability: this.nextStability(card.difficulty, card.stability, this.r(elapsed ?? 0, card.stability), grade),
        difficulty: this.nextDifficulty(card.difficulty, grade),
      };
    }
    const p = this.parameters;
    switch (card.state) {
      case NEW:
      case LEARNING:
        return this.schedule(next, LEARNING, p.learningSteps, rating, now, card.state === LEARNING ? card.step : 0);
      case RELEARNING:
        return this.schedule(next, RELEARNING, p.relearningSteps, rating, now, card.step);
      default:
        if (rating !== AGAIN) return this.graduate(next, now);
        if (p.relearningSteps.length === 0) return this.graduate({ ...next, lapses: card.lapses + 1 }, now);
        return { ...next, state: RELEARNING, step: 0, lapses: card.lapses + 1, due: now + p.relearningSteps[0]! };
    }
  }

  /** What each button would do right now, for showing the next interval on the buttons. */
  preview(card: FsrsCard, now: number): Record<Rating, FsrsCard> {
    return { 1: this.review(card, 1, now), 2: this.review(card, 2, now), 3: this.review(card, 3, now), 4: this.review(card, 4, now) };
  }

  private schedule(card: FsrsCard, state: CardState, steps: readonly number[], rating: Rating, now: number, step: number): FsrsCard {
    if (steps.length === 0 || (step >= steps.length && rating !== AGAIN)) return this.graduate(card, now);
    const stay = (newStep: number, delay: number): FsrsCard => ({ ...card, state, step: newStep, due: now + delay });
    switch (rating) {
      case AGAIN:
        return stay(0, steps[0]!);
      case HARD:
        return stay(step, step === 0 && steps.length === 1 ? Math.trunc(steps[0]! * 1.5) : step === 0 ? Math.trunc((steps[0]! + steps[1]!) / 2) : steps[step]!);
      case GOOD:
        return step + 1 >= steps.length ? this.graduate(card, now) : stay(step + 1, steps[step + 1]!);
      default:
        return this.graduate(card, now);
    }
  }

  private graduate(card: FsrsCard, now: number): FsrsCard {
    return { ...card, state: REVIEW, step: 0, due: now + this.intervalDays(card.stability) * DAY_MS };
  }

  /** Whole days until retrievability falls to the desired retention (1 day at the least). */
  intervalDays(stability: number): number {
    const days = roundHalfUp((stability / this.factor) * (Math.pow(this.parameters.desiredRetention, 1 / this.decay) - 1));
    return clamp(days, 1, this.parameters.maximumIntervalDays);
  }

  private initialDifficulty(grade: number, doClamp = true): number {
    const d = this.w[4]! - Math.exp(this.w[5]! * (grade - 1)) + 1;
    return doClamp ? clamp(d, MIN_DIFFICULTY, MAX_DIFFICULTY) : d;
  }

  private nextDifficulty(difficulty: number, grade: number): number {
    const delta = -this.w[6]! * (grade - 3);
    const damped = difficulty + ((10.0 - difficulty) * delta) / 9.0;
    return clamp(this.w[7]! * this.initialDifficulty(4, false) + (1 - this.w[7]!) * damped, MIN_DIFFICULTY, MAX_DIFFICULTY);
  }

  private shortTermStability(stability: number, grade: number): number {
    let increase = Math.exp(this.w[17]! * (grade - 3 + this.w[18]!)) * Math.pow(stability, -this.w[19]!);
    if (grade >= HARD) increase = Math.max(increase, 1.0);
    return Math.max(stability * increase, MIN_STABILITY);
  }

  private nextStability(difficulty: number, stability: number, retrievability: number, grade: number): number {
    const w = this.w;
    let next: number;
    if (grade === AGAIN) {
      const longTerm = w[11]! * Math.pow(difficulty, -w[12]!) * (Math.pow(stability + 1, w[13]!) - 1) * Math.exp((1 - retrievability) * w[14]!);
      next = Math.min(longTerm, stability / Math.exp(w[17]! * w[18]!));
    } else {
      const hardPenalty = grade === HARD ? w[15]! : 1.0;
      const easyBonus = grade === EASY ? w[16]! : 1.0;
      next = stability * (1 + Math.exp(w[8]!) * (11 - difficulty) * Math.pow(stability, -w[9]!) * (Math.exp((1 - retrievability) * w[10]!) - 1) * hardPenalty * easyBonus);
    }
    return Math.max(next, MIN_STABILITY);
  }
}

/** Anki-style "mature": a graduated card whose memory is expected to last three weeks or more. */
export const MATURE_STABILITY_DAYS = 21.0;
export const isMature = (c: FsrsCard): boolean => c.state === REVIEW && c.stability >= MATURE_STABILITY_DAYS;

/** Short interval labels for the grade buttons, like Anki's: "<1m", "10m", "3h", "3d", "2.5mo", "1.3y" (Android `IntervalFormat`). */
export function formatInterval(millis: number): string {
  const ms = Math.max(0, millis);
  const HOUR = 60 * MINUTE_MS;
  if (ms < MINUTE_MS) return '<1m';
  if (ms < HOUR) return `${Math.floor(ms / MINUTE_MS)}m`;
  if (ms < DAY_MS) return `${Math.floor(ms / HOUR)}h`;
  const days = ms / DAY_MS;
  const decimal = (v: number) => {
    const tenths = Math.round(v * 10);
    return tenths % 10 === 0 ? String(tenths / 10) : `${Math.trunc(tenths / 10)}.${tenths % 10}`;
  };
  if (days < 30.4) return `${Math.round(days)}d`;
  if (days < 365) return `${decimal(days / 30.4)}mo`;
  return `${decimal(days / 365)}y`;
}
