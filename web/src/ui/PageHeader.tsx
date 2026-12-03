import type { ReactNode } from 'react';
import s from './PageHeader.module.css';

export interface PageHeaderProps {
  title: ReactNode;
  subtitle?: ReactNode;
  /** Right-aligned actions (IconButtons, a Segmented...). */
  actions?: ReactNode;
}

/** Title block for the top of a feature page. */
export function PageHeader({ title, subtitle, actions }: PageHeaderProps) {
  return (
    <header className={s.head}>
      <div className={s.text}>
        <h1 className={s.title}>{title}</h1>
        {subtitle && <p className={s.sub}>{subtitle}</p>}
      </div>
      {actions && <div className={s.actions}>{actions}</div>}
    </header>
  );
}
