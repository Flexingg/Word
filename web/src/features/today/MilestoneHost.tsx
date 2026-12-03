import { useEffect, useRef } from 'react';
import { Button, Icon } from '../../ui';
import { useMilestones } from '../../lib/habit/hooks';
import { closeSheet, openSheet } from '../../lib/stores';
import s from './today.module.css';

const SHEET = 'milestone-celebration';

/** Shows unseen milestones one at a time as a celebration sheet and marks each seen when it is dismissed. */
export function MilestoneHost() {
  const { list, markSeen, loading } = useMilestones();
  const showing = useRef<string | null>(null);
  const unseen = list.filter((m) => !m.seen);
  const first = unseen[unseen.length - 1]; // oldest first

  useEffect(() => {
    if (loading || !first || showing.current === first.milestone.id) return;
    const id = first.milestone.id;
    showing.current = id;
    openSheet({
      id: SHEET,
      title: 'A moment to celebrate',
      size: 'auto',
      onClose: () => {
        showing.current = null;
        markSeen(id).catch(() => undefined);
      },
      content: (
        <div className={s.celebrateBody} data-testid="milestone-sheet">
          <span className={s.celebrateIcon}>
            <Icon name="star" size={44} />
          </span>
          <h3>{first.milestone.title}</h3>
          <p>{first.milestone.message}</p>
          <Button onClick={() => closeSheet(SHEET)}>Thanks be to God</Button>
        </div>
      ),
    });
  }, [first, loading, markSeen]);
  return null;
}
