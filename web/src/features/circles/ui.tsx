import { useMemo } from 'react';
import type { Member } from '../../lib/circles/model';
import s from './circles.module.css';

export function Avatar({ name, photoUrl }: { name: string; photoUrl?: string | null }) {
  return (
    <span className={s.avatar} aria-hidden="true">
      {photoUrl ? <img src={photoUrl} alt="" referrerPolicy="no-referrer" /> : (name.trim().charAt(0) || '?').toUpperCase()}
    </span>
  );
}

/** uid -> display name for a circle's members. */
export function useNames(members: readonly Member[]): Map<string, string> {
  return useMemo(() => new Map(members.map((m) => [m.uid, m.displayName])), [members]);
}

export function Switch({ label, hint, checked, onChange, disabled }: { label: string; hint?: string; checked: boolean; onChange: (v: boolean) => void; disabled?: boolean }) {
  return (
    <label className={s.switchRow}>
      <span>
        {label}
        {hint && <span className={s.hint} style={{ display: 'block' }}>{hint}</span>}
      </span>
      <input type="checkbox" role="switch" checked={checked} disabled={disabled} onChange={(e) => onChange(e.target.checked)} />
    </label>
  );
}
