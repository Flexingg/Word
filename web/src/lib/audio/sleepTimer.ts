/** Sleep timer logic (port of Android `SleepTimerLogic`). Pure: the caller supplies a monotonic clock in ms. */

export type SleepTimerState =
  | { kind: 'off' }
  | { kind: 'countdown'; totalMs: number; remainingMs: number }
  | { kind: 'chapter' };

export const SLEEP_FADE_MS = 10_000;
export const SLEEP_MIN_MINUTES = 1;
export const SLEEP_MAX_MINUTES = 600;
export const SLEEP_PRESET_MINUTES = [15, 30, 45, 60] as const;

export class SleepTimerLogic {
  private totalMs = 0;
  private deadlineMs: number | null = null;
  private endOfChapter = false;

  constructor(private readonly fadeMs = SLEEP_FADE_MS) {}

  startMinutes(minutes: number, nowMs: number): void {
    const m = Math.min(SLEEP_MAX_MINUTES, Math.max(SLEEP_MIN_MINUTES, Math.round(minutes)));
    this.totalMs = m * 60_000;
    this.deadlineMs = nowMs + this.totalMs;
    this.endOfChapter = false;
  }

  startEndOfChapter(): void {
    this.deadlineMs = null;
    this.endOfChapter = true;
  }

  cancel(): void {
    this.deadlineMs = null;
    this.endOfChapter = false;
  }

  state(nowMs: number): SleepTimerState {
    if (this.deadlineMs !== null) {
      return { kind: 'countdown', totalMs: this.totalMs, remainingMs: Math.max(0, this.deadlineMs - nowMs) };
    }
    return this.endOfChapter ? { kind: 'chapter' } : { kind: 'off' };
  }

  isExpired(nowMs: number): boolean {
    return this.deadlineMs !== null && nowMs >= this.deadlineMs;
  }

  /** Volume multiplier 0..1: 1 until the last `fadeMs`, then linear down to 0. */
  volume(nowMs: number): number {
    if (this.deadlineMs === null) return 1;
    const remaining = Math.max(0, this.deadlineMs - nowMs);
    return remaining >= this.fadeMs ? 1 : Math.min(1, Math.max(0, remaining / this.fadeMs));
  }

  /** A chapter finished; returns true when playback should stay stopped (end-of-chapter timer). */
  onChapterEnded(): boolean {
    const stop = this.endOfChapter;
    if (stop) this.cancel();
    return stop;
  }
}

/** "12:05 left", "End of chapter" or "Off". */
export function sleepLabel(s: SleepTimerState): string {
  if (s.kind === 'off') return 'Off';
  if (s.kind === 'chapter') return 'End of chapter';
  const total = Math.ceil(s.remainingMs / 1000);
  const m = Math.floor(total / 60);
  const sec = total % 60;
  return `${m}:${String(sec).padStart(2, '0')} left`;
}
