import { useEffect, useRef, useState } from 'react';
import type { GoalProgress } from '../../lib/habit/types';
import s from './today.module.css';

const R = 38;
const C = 2 * Math.PI * R;

function label(p: GoalProgress): { big: string; small: string } {
  switch (p.type) {
    case 'minutes':
      return { big: `${p.current}`, small: `of ${p.target} min` };
    case 'chapters':
      return { big: `${p.current}`, small: `of ${p.target} ${p.target === 1 ? 'chapter' : 'chapters'}` };
    default:
      return p.target === 1 && p.current === 0 ? { big: '0', small: 'a little time' } : { big: `${p.current}`, small: `of ${p.target} readings` };
  }
}

/** The daily goal ring. Fills from today's reading and listening; celebrates when it completes (CSS only, so reduced motion is honoured globally). */
export function GoalRing({ progress }: { progress: GoalProgress }) {
  const prevMet = useRef(progress.met);
  const [celebrate, setCelebrate] = useState(false);
  useEffect(() => {
    if (progress.met && !prevMet.current) {
      setCelebrate(true);
      const t = setTimeout(() => setCelebrate(false), 1600);
      prevMet.current = true;
      return () => clearTimeout(t);
    }
    prevMet.current = progress.met;
  }, [progress.met]);
  const { big, small } = label(progress);
  const pct = Math.round(progress.fraction * 100);
  return (
    <div
      className={`${s.ringWrap} ${celebrate ? s.celebrate : ''} ${progress.met ? s.ringDone : ''}`}
      role="progressbar"
      aria-label="Daily goal"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={pct}
      aria-valuetext={progress.met ? 'Goal complete' : `${big} ${small}`}
      data-testid="goal-ring"
      data-met={progress.met}
      data-fraction={progress.fraction.toFixed(3)}
    >
      <svg viewBox="0 0 100 100" className={s.ringSvg} aria-hidden="true">
        <circle cx="50" cy="50" r={R} className={s.ringTrack} />
        <circle
          cx="50"
          cy="50"
          r={R}
          className={s.ringFill}
          strokeDasharray={C}
          strokeDashoffset={C * (1 - progress.fraction)}
          transform="rotate(-90 50 50)"
        />
      </svg>
      <div className={s.ringText}>
        {progress.met ? <span className={s.ringCheck}>{'✓'}</span> : <strong>{big}</strong>}
        {progress.met ? <span className="sr-only">Done today</span> : <span>{small}</span>}
      </div>
      {celebrate && (
        <span className={s.sparks} aria-hidden="true">
          {Array.from({ length: 8 }, (_, i) => (
            <i key={i} style={{ ['--a' as string]: `${i * 45}deg` }} />
          ))}
        </span>
      )}
    </div>
  );
}
