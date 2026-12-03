import { Card, Icon } from '../../ui';
import type { HabitStats } from '../../lib/habit/assemble';
import { totalsAny, weeklyTotalMinutes } from '../../lib/habit/types';
import { finishedBooks } from '../../lib/progress/coverage';
import { formatDuration } from '../../lib/progress/heatmap';
import { weekComparison } from '../../lib/progress/share';
import s from './progress.module.css';

function Tile({ id, label, value, detail }: { id: string; label: string; value: string; detail?: string }) {
  return (
    <Card variant="surface" className={s.tile} data-testid={`stat-${id}`}>
      <span className={s.tileLabel}>{label}</span>
      <span className={s.tileValue} data-testid={`stat-${id}-value`}>{value}</span>
      {detail && <span className={s.tileDetail}>{detail}</span>}
    </Card>
  );
}

export function StatsSection({ stats }: { stats: HabitStats }) {
  const whole = stats.coverage.whole;
  const { current, longest } = stats.streak;
  const thisWeek = weeklyTotalMinutes(stats.weekly);
  const lastWeek = weeklyTotalMinutes(stats.previousWeekly);
  const streakDetail =
    current > 0
      ? stats.streak.todayDone
        ? 'Today is done. Lovely.'
        : 'Keep it going with a little time today.'
      : 'Start a new streak any day you like.';
  return (
    <section className={s.section} aria-labelledby="stats-h">
      <h2 id="stats-h" className={s.h}>Your journey</h2>
      <Card variant="tonal" className={s.week} data-testid="stat-week">
        <div className={s.weekHead}>
          <Icon name="clock" size={20} />
          <span className={s.tileLabel}>This week</span>
        </div>
        <div className={s.weekNumbers}>
          <span className={s.tileValue} data-testid="stat-week-value">{formatDuration(thisWeek)}</span>
          <span className={s.tileDetail}>Last week: {formatDuration(lastWeek)}</span>
        </div>
        <p className={s.tileDetail}>{weekComparison(thisWeek, lastWeek)}</p>
      </Card>
      <div className={s.tiles}>
        <Tile id="minutes" label="Time in the Word" value={formatDuration(stats.totalMinutes)} detail={`${formatDuration(stats.totalReadMinutes)} reading, ${formatDuration(stats.totalListenMinutes)} listening`} />
        <Tile id="chapters" label="Chapters" value={`${totalsAny(whole)}`} detail={`${whole.read} read, ${whole.listened} listened of ${whole.chapters}`} />
        <Tile id="books" label="Books finished" value={`${finishedBooks(stats.coverage)}`} detail="of 66" />
        <Tile id="streak" label="Current streak" value={current === 1 ? '1 day' : `${current} days`} detail={streakDetail} />
        <Tile id="longest" label="Longest streak" value={longest === 1 ? '1 day' : `${longest} days`} detail={longest > 0 ? 'Something to be proud of.' : 'Your first one is waiting.'} />
      </div>
    </section>
  );
}
