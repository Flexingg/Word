import { useCallback, useEffect, useId, useRef, useState, type PointerEvent as ReactPointerEvent, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { IconButton } from './IconButton';
import s from './Sheet.module.css';

export interface SheetProps {
  open: boolean;
  onClose: () => void;
  title?: ReactNode;
  children: ReactNode;
  /** `auto` fits the content (max 85dvh), `full` is nearly full height. */
  size?: 'auto' | 'full';
  /** Accessible name when there is no visible title. */
  label?: string;
}

const EXIT_MS = 240;
const CLOSE_DISTANCE = 110;
const CLOSE_VELOCITY = 0.6; // px per ms

let lockCount = 0;
function lockScroll(lock: boolean) {
  lockCount += lock ? 1 : -1;
  document.documentElement.style.overflow = lockCount > 0 ? 'hidden' : '';
}

const FOCUSABLE = 'a[href],button:not([disabled]),input:not([disabled]),select:not([disabled]),textarea:not([disabled]),[tabindex]:not([tabindex="-1"])';

/**
 * Bottom sheet: slides up, swipe the handle/title down (or press Escape, or tap the backdrop) to close.
 * Focus moves into the sheet, is trapped while open and returns to the opener on close.
 * To open one from anywhere without rendering it yourself use `openSheet()` from `lib/stores`.
 */
export function Sheet({ open, onClose, title, children, size = 'auto', label }: SheetProps) {
  const [mounted, setMounted] = useState(open);
  const [shown, setShown] = useState(false);
  const panel = useRef<HTMLDivElement>(null);
  const drag = useRef<{ startY: number; startT: number; y: number } | null>(null);
  const titleId = useId();

  useEffect(() => {
    if (open) {
      setMounted(true);
      const id = requestAnimationFrame(() => requestAnimationFrame(() => setShown(true)));
      return () => cancelAnimationFrame(id);
    }
    setShown(false);
    const t = setTimeout(() => setMounted(false), EXIT_MS);
    return () => clearTimeout(t);
  }, [open]);

  useEffect(() => {
    if (!mounted) return;
    lockScroll(true);
    return () => lockScroll(false);
  }, [mounted]);

  // Focus moves into the sheet as soon as it mounts (so Escape works at once) and returns to the opener afterwards.
  useEffect(() => {
    if (!mounted) return;
    const prev = document.activeElement;
    panel.current?.focus({ preventScroll: true });
    return () => {
      if (prev instanceof HTMLElement && prev !== document.body) prev.focus({ preventScroll: true });
    };
  }, [mounted]);

  const onKeyDown = useCallback(
    (e: React.KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.stopPropagation();
        onClose();
      } else if (e.key === 'Tab' && panel.current) {
        const items = [...panel.current.querySelectorAll<HTMLElement>(FOCUSABLE)];
        if (items.length === 0) return e.preventDefault();
        const first = items[0]!;
        const last = items[items.length - 1]!;
        if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    },
    [onClose],
  );

  function down(e: ReactPointerEvent) {
    if ((e.target as HTMLElement).closest('button')) return;
    drag.current = { startY: e.clientY, startT: e.timeStamp, y: 0 };
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    if (panel.current) panel.current.style.transition = 'none';
  }
  function move(e: ReactPointerEvent) {
    const d = drag.current;
    if (!d || !panel.current) return;
    d.y = Math.max(0, e.clientY - d.startY);
    panel.current.style.transform = `translateY(${d.y}px)`;
  }
  function up(e: ReactPointerEvent) {
    const d = drag.current;
    drag.current = null;
    if (!d || !panel.current) return;
    panel.current.style.transition = '';
    const v = d.y / Math.max(1, e.timeStamp - d.startT);
    if (d.y > CLOSE_DISTANCE || (d.y > 30 && v > CLOSE_VELOCITY)) {
      panel.current.style.transform = '';
      onClose();
    } else {
      panel.current.style.transform = '';
    }
  }

  if (!mounted) return null;
  return createPortal(
    <div className={shown ? `${s.root} ${s.shown}` : s.root} onKeyDown={onKeyDown}>
      <div className={s.backdrop} onClick={onClose} aria-hidden="true" />
      <div
        ref={panel}
        className={`${s.panel} ${size === 'full' ? s.full : ''} glass`}
        role="dialog"
        aria-modal="true"
        aria-labelledby={title ? titleId : undefined}
        aria-label={title ? undefined : label}
        tabIndex={-1}
      >
        <div className={s.handle} onPointerDown={down} onPointerMove={move} onPointerUp={up} onPointerCancel={up}>
          <span className={s.grabber} />
          {title && (
            <div className={s.titlebar}>
              <h2 id={titleId} className={s.title}>
                {title}
              </h2>
              <IconButton icon="close" label="Close" size="sm" onClick={onClose} />
            </div>
          )}
        </div>
        <div className={s.body}>{children}</div>
      </div>
    </div>,
    document.body,
  );
}
