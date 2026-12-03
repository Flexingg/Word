import type { ElementType, HTMLAttributes, ReactNode } from 'react';
import { Link } from 'react-router';
import s from './Card.module.css';

export interface CardProps extends HTMLAttributes<HTMLElement> {
  /** surface = calm content card, tonal = teal wash, gold = warm accent, glass = frosted, outline = bordered only. */
  variant?: 'surface' | 'tonal' | 'gold' | 'glass' | 'outline';
  padding?: 'none' | 'sm' | 'md' | 'lg';
  /** Element to render (default div; `button` or `article` are common). */
  as?: ElementType;
  /** Makes the whole card a router link. */
  to?: string;
  children?: ReactNode;
}

export function Card({ variant = 'surface', padding = 'md', as, to, className, children, ...rest }: CardProps) {
  const interactive = Boolean(to || rest.onClick);
  const cls = [s.card, s[variant], s[`p-${padding}`], interactive ? s.interactive : '', variant === 'glass' ? 'glass' : '', className ?? '']
    .filter(Boolean)
    .join(' ');
  if (to) {
    return (
      <Link to={to} className={cls} {...(rest as HTMLAttributes<HTMLAnchorElement>)}>
        {children}
      </Link>
    );
  }
  const Tag: ElementType = as ?? 'div';
  return (
    <Tag className={cls} {...rest}>
      {children}
    </Tag>
  );
}
