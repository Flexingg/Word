import type { ButtonHTMLAttributes } from 'react';
import { Link } from 'react-router';
import { Icon, type IconName } from './Icon';
import s from './IconButton.module.css';

export interface IconButtonProps extends Omit<ButtonHTMLAttributes<HTMLButtonElement>, 'children' | 'aria-label'> {
  icon: IconName;
  /** Required: becomes the accessible name. */
  label: string;
  variant?: 'ghost' | 'tonal' | 'filled' | 'glass';
  size?: 'sm' | 'md' | 'lg';
  /** Render as a router link. */
  to?: string;
  active?: boolean;
}

export function IconButton({ icon, label, variant = 'ghost', size = 'md', to, active, className, type = 'button', ...rest }: IconButtonProps) {
  const cls = [s.btn, s[variant], s[size], variant === 'glass' ? 'glass' : '', active ? s.active : '', className ?? ''].filter(Boolean).join(' ');
  const glyph = <Icon name={icon} size={size === 'sm' ? 18 : size === 'lg' ? 26 : 22} />;
  if (to) {
    return (
      <Link to={to} className={cls} aria-label={label} title={label}>
        {glyph}
      </Link>
    );
  }
  return (
    <button type={type} className={cls} aria-label={label} title={label} aria-pressed={active} {...rest}>
      {glyph}
    </button>
  );
}
