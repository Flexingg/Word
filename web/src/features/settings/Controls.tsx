import { useEffect, useId, useRef, useState, type ReactNode } from 'react';
import s from './settings.module.css';

/** A labelled on/off switch (native checkbox with switch semantics; the whole row is the hit target). */
export function Toggle({ label, hint, checked, onChange, disabled }: { label: string; hint?: string; checked: boolean; onChange: (v: boolean) => void; disabled?: boolean }) {
  const hintId = useId();
  return (
    <label className={s.toggle}>
      <span className={s.toggleText}>
        <span>{label}</span>
        {hint && (
          <span id={hintId} className={s.hint}>
            {hint}
          </span>
        )}
      </span>
      <input type="checkbox" role="switch" checked={checked} disabled={disabled} aria-describedby={hint ? hintId : undefined} onChange={(e) => onChange(e.target.checked)} />
    </label>
  );
}

interface RangeProps {
  label: string;
  value: number;
  min: number;
  max: number;
  step: number;
  format: (v: number) => string;
  onCommit: (v: number) => void;
}

/**
 * Slider with a live value. It follows the stored value, moves instantly while dragging, and saves to Firestore after
 * a short pause (or on release) so a drag does not write on every tick.
 */
export function RangeField({ label, value, min, max, step, format, onCommit }: RangeProps) {
  const [local, setLocal] = useState(value);
  const dirty = useRef(false);
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  const latest = useRef(value);
  const id = useId();
  useEffect(() => {
    if (!dirty.current) setLocal(value);
  }, [value]);
  useEffect(() => () => clearTimeout(timer.current), []);

  const commit = (v: number) => {
    clearTimeout(timer.current);
    dirty.current = false;
    if (v !== value) onCommit(v);
  };
  return (
    <div className={s.range}>
      <div className={s.rangeHead}>
        <label htmlFor={id}>{label}</label>
        <output htmlFor={id} className={s.value}>
          {format(local)}
        </output>
      </div>
      <input
        id={id}
        type="range"
        min={min}
        max={max}
        step={step}
        value={local}
        aria-valuetext={format(local)}
        onChange={(e) => {
          const v = Number(e.target.value);
          dirty.current = true;
          latest.current = v;
          setLocal(v);
          clearTimeout(timer.current);
          timer.current = setTimeout(() => commit(latest.current), 350);
        }}
        onPointerUp={() => dirty.current && commit(latest.current)}
        onBlur={() => dirty.current && commit(latest.current)}
        onKeyUp={() => dirty.current && commit(latest.current)}
      />
    </div>
  );
}

export function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className={s.field}>
      <span className={s.fieldLabel} aria-hidden="true">
        {label}
      </span>
      {children}
    </div>
  );
}
