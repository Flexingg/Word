import type { ReactNode } from 'react';
import { Card } from './Card';
import { EmptyState } from './EmptyState';
import { Icon, type IconName } from './Icon';
import { PageHeader } from './PageHeader';
import s from './ComingSoon.module.css';

export interface ComingSoonProps {
  title: string;
  subtitle?: ReactNode;
  icon?: IconName;
  /** What this screen will offer; shown as quiet preview cards. */
  items?: { icon: IconName; title: string; text: string }[];
}

/** The placeholder every feature starts with: header + "Coming soon" + a preview of what will live here. */
export function ComingSoon({ title, subtitle, icon = 'sparkle', items = [] }: ComingSoonProps) {
  return (
    <>
      <PageHeader title={title} subtitle={subtitle} />
      <Card variant="surface" padding="sm">
        <EmptyState icon={icon} glow title="Coming soon" description="This part of Word is being built. Everything else already works." />
      </Card>
      {items.length > 0 && (
        <ul className={s.list}>
          {items.map((it) => (
            <li key={it.title}>
              <Card variant="outline" padding="md" className={s.item}>
                <span className={s.icon}>
                  <Icon name={it.icon} size={22} />
                </span>
                <div>
                  <h3 className={s.itemTitle}>{it.title}</h3>
                  <p className={s.itemText}>{it.text}</p>
                </div>
              </Card>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}
