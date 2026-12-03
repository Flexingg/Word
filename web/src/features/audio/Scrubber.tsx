import { useMemo } from 'react';
import { formatClock } from '../../lib/audio/format';
import s from './audio.module.css';

const BARS = 64;

/** Deterministic pseudo-random wave heights (0.25..1), different per seed so each chapter looks its own. */
export function waveHeights(seed: number, n = BARS): number[] {
  let x = (seed * 2654435761) >>> 0 || 1;
  const rnd = () => {
    x ^= x << 13;
    x >>>= 0;
    x ^= x >>> 17;
    x ^= x << 5;
    x >>>= 0;
    return x / 4294967296;
  };
  const out: number[] = [];
  let prev = 0.5;
  for (let i = 0; i < n; i++) {
    prev = prev * 0.55 + rnd() * 0.45 + 0.1 * Math.sin(i / 3.2);
    out.push(Math.min(1, Math.max(0.22, 0.3 + prev * 0.7)));
  }
  return out;
}

interface Props {
  positionMs: number;
  durationMs: number;
  seed: number;
  onSeek: (ms: number) => void;
  disabled?: boolean;
}

/** Waveform-style scrubber: bars filled up to the position, with a native range input on top for touch, mouse and keyboard. */
export function Scrubber({ positionMs, durationMs, seed, onSeek, disabled }: Props) {
  const heights = useMemo(() => waveHeights(seed), [seed]);
  const frac = durationMs > 0 ? Math.min(1, positionMs / durationMs) : 0;
  const filled = frac * BARS;
  return (
    <div className={s.scrub}>
      <div className={s.wave} aria-hidden>
        {heights.map((h, i) => (
          <span key={i} className={i + 0.5 <= filled ? `${s.bar} ${s.barOn}` : s.bar} style={{ height: `${Math.round(h * 100)}%` }} />
        ))}
      </div>
      <input
        className={s.range}
        type="range"
        min={0}
        max={Math.max(1, Math.round(durationMs))}
        step={250}
        value={Math.min(Math.round(positionMs), Math.max(1, Math.round(durationMs)))}
        disabled={disabled || durationMs <= 0}
        aria-label="Seek"
        aria-valuetext={`${formatClock(positionMs)} of ${formatClock(durationMs)}`}
        onChange={(e) => onSeek(Number(e.target.value))}
      />
      <div className={s.times} aria-hidden>
        <span>{formatClock(positionMs)}</span>
        <span>{formatClock(Math.max(0, durationMs - positionMs))} left</span>
      </div>
    </div>
  );
}
