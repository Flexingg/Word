import type { ButtonHTMLAttributes, ReactNode } from 'react';
import { Link } from 'react-router';
import { Icon, type IconName } from './Icon';
import { Spinner } from './Spinner';
import s from './Button.module.css';

export interface ButtonProps extends Omit<ButtonHTMLAttributes<HTMLButtonElement>, 'children'> {
  /** filled = primary action, tonal = secondary, ghost = text, danger = destructive. */
  variant?: 'filled' | 'tonal' | 'ghost' | 'danger';
  size?: 'sm' | 'md' | 'lg';
  icon?: IconName;
  loading?: boolean;
  fullWidth?: boolean;
  /** Render as a router link instead of a button. */
  to?: string;
  children?: ReactNode;
}

export function Button({ variant = 'filled', size = 'md', icon, loading, fullWidth, to, className, children, disabled, type = 'button', ...rest }: ButtonProps) {
  const cls = [s.btn, s[variant], s[size], fullWidth ? s.full : '', className ?? ''].filter(Boolean).join(' ');
  const inner = (
    <>
      {loading ? <Spinner size={18} /> : icon ? <Icon name={icon} size={size === 'sm' ? 18 : 20} /> : null}
      {children != null && <span>{children}</span>}
    </>
  );
  if (to && !disabled) {
    return (
      <Link to={to} className={cls}>
        {inner}
      </Link>
    );
  }
  return (
    <button type={type} className={cls} disabled={disabled || loading} aria-busy={loading || undefined} {...rest}>
      {inner}
    </button>
  );
}
