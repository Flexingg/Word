import type { ReactNode } from 'react';
import { Icon, type IconName } from './Icon';
import s from './Segmented.module.css';

export interface SegmentOption<T extends string> {
  value: T;
  label: ReactNode;
  icon?: IconName;
}

interface Props<T extends string> {
  options: readonly SegmentOption<T>[];
  value: T;
  onChange: (value: T) => void;
  /** Accessible name of the group. */
  label: string;
  size?: 'sm' | 'md';
  fullWidth?: boolean;
}

/** Pill-shaped single choice control (radio group semantics). */
export function Segmented<T extends string>({ options, value, onChange, label, size = 'md', fullWidth }: Props<T>) {
  return (
    <div className={[s.seg, s[size], fullWidth ? s.full : ''].join(' ')} role="radiogroup" aria-label={label}>
      {options.map((o) => (
        <button
          key={o.value}
          type="button"
          role="radio"
          aria-checked={o.value === value}
          className={o.value === value ? `${s.opt} ${s.on}` : s.opt}
          onClick={() => onChange(o.value)}
        >
          {o.icon && <Icon name={o.icon} size={16} />}
          {o.label}
        </button>
      ))}
    </div>
  );
}

interface TabsProps<T extends string> {
  tabs: readonly SegmentOption<T>[];
  value: T;
  onChange: (value: T) => void;
  label: string;
}

/** Underlined tab strip (tablist semantics). Render the panel yourself with `role="tabpanel"`. */
export function Tabs<T extends string>({ tabs, value, onChange, label }: TabsProps<T>) {
  return (
    <div className={s.tabs} role="tablist" aria-label={label}>
      {tabs.map((t) => (
        <button
          key={t.value}
          type="button"
          role="tab"
          aria-selected={t.value === value}
          className={t.value === value ? `${s.tab} ${s.tabOn}` : s.tab}
          onClick={() => onChange(t.value)}
        >
          {t.icon && <Icon name={t.icon} size={16} />}
          {t.label}
        </button>
      ))}
    </div>
  );
}
