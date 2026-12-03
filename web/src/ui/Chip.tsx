import type { ReactNode } from 'react';
import { Icon, type IconName } from './Icon';
import s from './Chip.module.css';

export interface ChipProps {
  children: ReactNode;
  icon?: IconName;
  selected?: boolean;
  /** Makes the chip a toggle button. */
  onClick?: () => void;
  /** Shows a remove (x) button. */
  onRemove?: () => void;
  /** Colour dot, e.g. a highlight colour token: `var(--hl-yellow)`. */
  dot?: string;
  className?: string;
}

export function Chip({ children, icon, selected, onClick, onRemove, dot, className }: ChipProps) {
  const cls = [s.chip, selected ? s.selected : '', onClick ? s.clickable : '', className ?? ''].filter(Boolean).join(' ');
  const body = (
    <>
      {dot && <span className={s.dot} style={{ background: dot }} />}
      {icon && <Icon name={icon} size={16} />}
      <span>{children}</span>
    </>
  );
  return (
    <span className={cls}>
      {onClick ? (
        <button type="button" className={s.main} onClick={onClick} aria-pressed={selected}>
          {body}
        </button>
      ) : (
        <span className={s.main}>{body}</span>
      )}
      {onRemove && (
        <button type="button" className={s.remove} onClick={onRemove} aria-label="Remove">
          <Icon name="close" size={14} />
        </button>
      )}
    </span>
  );
}
