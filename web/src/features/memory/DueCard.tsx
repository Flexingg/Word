import { Card, Icon } from '../../ui';
import { useMemoryDue } from './hooks';
import s from './memory.module.css';

/** "N cards to review" on Today (Android MemoryDueCard): verses and catechism questions; hidden when nothing is waiting. */
export default function MemoryDueCard() {
  const due = useMemoryDue();
  if (due === 0) return null;
  return (
    <Card variant="tonal" to="/memory/review" data-testid="memory-due-card" aria-label="Memory review">
      <span className={s.row}>
        <Icon name="sparkle" size={26} />
        <span className={s.grow} style={{ alignSelf: 'center' }}>
          <span className={s.ref}>{due === 1 ? '1 card to review' : `${due} cards to review`}</span>
        </span>
        <Icon name="chevron-right" size={20} />
      </span>
    </Card>
  );
}
