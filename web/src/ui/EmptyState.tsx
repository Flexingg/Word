import type { ReactNode } from 'react';
import { Icon, type IconName } from './Icon';
import s from './EmptyState.module.css';

export interface EmptyStateProps {
  icon?: IconName;
  title: string;
  description?: ReactNode;
  /** Usually a `<Button>`. */
  action?: ReactNode;
  /** Gold sparkle glow: used by "coming soon" placeholders. */
  glow?: boolean;
}

export function EmptyState({ icon = 'sparkle', title, description, action, glow }: EmptyStateProps) {
  return (
    <div className={s.empty}>
      <span className={glow ? `${s.badge} ${s.glow}` : s.badge}>
        <Icon name={icon} size={28} />
      </span>
      <h2 className={s.title}>{title}</h2>
      {description && <p className={s.desc}>{description}</p>}
      {action && <div className={s.action}>{action}</div>}
    </div>
  );
}
