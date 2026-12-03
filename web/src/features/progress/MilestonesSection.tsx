import { Card, Icon } from '../../ui';
import { ALL_MILESTONES } from '../../lib/habit/milestones';
import { formatDate, localDateOf, browserZone } from '../../lib/habit/dates';
import { useMilestones } from '../../lib/habit/hooks';
import s from './progress.module.css';

export function MilestonesSection() {
  const { list } = useMilestones();
  const achieved = new Map(list.map((a) => [a.milestone.id, a.achievedAt]));
  const zone = browserZone();
  const ordered = [...ALL_MILESTONES].sort((a, b) => Number(achieved.has(b.id)) - Number(achieved.has(a.id)));
  return (
    <section className={s.section} aria-labelledby="ms-h">
      <h2 id="ms-h" className={s.h}>Milestones</h2>
      <ul className={s.milestones}>
        {ordered.map((m) => {
          const at = achieved.get(m.id);
          return (
            <li key={m.id} data-testid={`milestone-${m.id}`} data-achieved={at !== undefined}>
              <Card variant={at !== undefined ? 'gold' : 'outline'} className={s.milestone}>
                <Icon name={at !== undefined ? 'star' : 'clock'} size={22} />
                <div>
                  <div className={s.msTitle}>{m.title}</div>
                  <div className={s.tileDetail}>
                    {at !== undefined ? `${m.message} Reached ${formatDate(localDateOf(at, zone))}.` : m.message}
                  </div>
                </div>
              </Card>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
