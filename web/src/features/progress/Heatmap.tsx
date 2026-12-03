import { useEffect, useMemo, useRef } from 'react';
import { Card } from '../../ui';
import { formatDate } from '../../lib/habit/dates';
import type { Heatmap as HeatmapData } from '../../lib/habit/types';
import { heatCellLabel, monthLabels } from '../../lib/progress/heatmap';
import s from './progress.module.css';

const monthName = (m: number): string => new Intl.DateTimeFormat(undefined, { month: 'short', timeZone: 'UTC' }).format(new Date(Date.UTC(2000, m - 1, 1)));

export function Heatmap({ heatmap }: { heatmap: HeatmapData }) {
  const scroller = useRef<HTMLDivElement>(null);
  const labels = useMemo(() => monthLabels(heatmap.weeks), [heatmap.weeks]);
  const cols = heatmap.weeks.length;

  useEffect(() => {
    const el = scroller.current;
    if (el) el.scrollLeft = el.scrollWidth;
  }, [cols]);

  return (
    <section className={s.section} aria-labelledby="heat-h">
      <h2 id="heat-h" className={s.h}>The last year</h2>
      <Card variant="surface">
        <p className={s.muted} data-testid="heat-summary">
          {heatmap.totalMinutes.toLocaleString('en-US')} minutes across {heatmap.activeDays} {heatmap.activeDays === 1 ? 'day' : 'days'}
        </p>
        <div className={s.heatScroll} ref={scroller} tabIndex={0} role="group" aria-label="Daily activity, last year (scrolls sideways)">
          <div className={s.heat} style={{ gridTemplateColumns: `repeat(${cols}, var(--cell))` }}>
            {labels.map((l) => (
              <span key={l.week} className={s.heatMonth} style={{ gridColumn: l.week + 1, gridRow: 1 }} aria-hidden="true">
                {monthName(l.month)}
              </span>
            ))}
            {heatmap.weeks.map((col, w) =>
              col.map((c, r) =>
                c ? (
                  <span
                    key={c.date}
                    className={s.heatCell}
                    role="img"
                    aria-label={heatCellLabel(c.date, c.minutes)}
                    title={`${formatDate(c.date)}: ${c.minutes} min`}
                    data-level={c.level}
                    data-testid={`heat-${c.date}`}
                    style={{ gridColumn: w + 1, gridRow: r + 2 }}
                  />
                ) : null,
              ),
            )}
          </div>
        </div>
        <div className={s.legend} aria-hidden="true">
          <span>Less</span>
          {[0, 1, 2, 3, 4].map((l) => (
            <span key={l} className={s.heatCell} data-level={l} />
          ))}
          <span>More</span>
        </div>
      </Card>
    </section>
  );
}
