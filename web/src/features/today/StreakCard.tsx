import { Icon } from '../../ui';
import { parseDate } from '../../lib/habit/dates';
import type { StreakState, WeekDot } from '../../lib/habit/types';
import s from './today.module.css';

const WEEKDAY = new Intl.DateTimeFormat(undefined, { weekday: 'narrow', timeZone: 'UTC' });
const WEEKDAY_LONG = new Intl.DateTimeFormat(undefined, { weekday: 'long', timeZone: 'UTC' });
const dayDate = (d: string) => {
  const p = parseDate(d);
  return new Date(Date.UTC(p.year, p.month - 1, p.day));
};

/** Encouraging, never guilt: copy for the streak state (port of Android StreakSection wording in spirit). */
export function streakMessage(st: StreakState): string {
  if (st.current === 0) return st.todayDone ? 'A fresh start. Well done.' : 'Starts with today. A few quiet minutes is enough.';
  if (st.graceEarnedToday) return 'A grace day earned. A week in the Word!';
  if (st.protectedYesterday) return 'A grace day kept your streak safe yesterday. Welcome back.';
  if (!st.todayDone) return `Keep it going: ${st.current} ${st.current === 1 ? 'day' : 'days'} so far.`;
  return st.current === 1 ? 'Day one done. Beautiful.' : `${st.current} days in a row. Quietly, faithfully.`;
}

export function WeekStrip({ dots }: { dots: WeekDot[] }) {
  return (
    <ol className={s.week} aria-label="This week">
      {dots.map((d) => (
        <li
          key={d.date}
          className={`${s.dot} ${d.active ? s.dotOn : ''} ${d.isToday ? s.dotToday : ''} ${d.protected ? s.dotProtected : ''}`}
          data-active={d.active}
          data-protected={d.protected}
          aria-label={`${WEEKDAY_LONG.format(dayDate(d.date))}: ${d.active ? 'in the Word' : d.protected ? 'protected by a grace day' : d.isFuture ? 'ahead' : 'rest'}`}
        >
          <span>{WEEKDAY.format(dayDate(d.date))}</span>
          <i aria-hidden="true">{d.active ? '✓' : d.protected ? '•' : ''}</i>
        </li>
      ))}
    </ol>
  );
}

export function StreakCard({ streak, dots }: { streak: StreakState; dots: WeekDot[] }) {
  return (
    <section className={s.streak} aria-label="Streak" data-testid="streak-card">
      <div className={s.streakTop}>
        <Icon name="flame" size={40} />
        <div>
          <div className={s.streakNum}>
            <strong data-testid="streak-current">{streak.current}</strong>
            <span>{streak.current === 1 ? 'day' : 'days'}</span>
          </div>
          <p className={s.streakMsg}>{streakMessage(streak)}</p>
        </div>
      </div>
      <WeekStrip dots={dots} />
      <ul className={s.streakFacts}>
        <li>
          Longest: <strong data-testid="streak-longest">{streak.longest}</strong>
        </li>
        <li>
          Grace days held: <strong data-testid="streak-grace">{streak.graceHeld}</strong>
        </li>
        <li>
          {streak.current > 0 || streak.longest > 0
            ? `${streak.daysToNextGrace} ${streak.daysToNextGrace === 1 ? 'day' : 'days'} to the next grace day`
            : 'Earn a grace day every 7 days'}
        </li>
      </ul>
    </section>
  );
}
