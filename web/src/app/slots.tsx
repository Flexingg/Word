import { lazy, Suspense, useEffect, useRef, useState } from 'react';
import { closeSheet, useSheets, type OpenSheet } from '../lib/stores/sheets';
import { Sheet } from '../ui';
import s from './shell.module.css';

/*
 * Global slots owned by features but rendered by the shell, so features never edit shared files.
 *
 *  - MiniPlayerSlot: renders `features/audio/slots.tsx` (default export = the mini player component). That module is also
 *    where the audio feature calls `registerPlayerEngine(...)`; it is loaded as soon as the shell mounts.
 *  - SheetHost: renders whatever `openSheet({...})` (lib/stores/sheets) put on the stack.
 */
const MiniPlayer = lazy(() => import('../features/audio/slots'));

export function MiniPlayerSlot() {
  const ref = useRef<HTMLDivElement>(null);
  // Publish the slot's height so page content (and toasts) keep clear of it: var(--mini-h).
  useEffect(() => {
    const el = ref.current;
    if (!el || typeof ResizeObserver === 'undefined') return;
    const ro = new ResizeObserver(() => {
      const h = el.firstElementChild ? el.getBoundingClientRect().height : 0;
      document.documentElement.style.setProperty('--mini-h', h > 0 ? `${Math.ceil(h) + 10}px` : '0px');
    });
    ro.observe(el);
    return () => {
      ro.disconnect();
      document.documentElement.style.removeProperty('--mini-h');
    };
  }, []);
  return (
    <div ref={ref} className={s.miniSlot} data-testid="mini-player-slot">
      <Suspense fallback={null}>
        <MiniPlayer />
      </Suspense>
    </div>
  );
}

export function SheetHost() {
  const sheets = useSheets();
  const [closing, setClosing] = useState<OpenSheet[]>([]);
  const prev = useRef<OpenSheet[]>([]);

  // Keep a just-closed sheet mounted (open=false) long enough to play its exit animation.
  useEffect(() => {
    const gone = prev.current.filter((p) => !sheets.some((x) => x.id === p.id));
    prev.current = sheets;
    if (gone.length === 0) return;
    setClosing((c) => [...c, ...gone]);
    const t = setTimeout(() => setClosing((c) => c.filter((x) => !gone.includes(x))), 400);
    return () => clearTimeout(t);
  }, [sheets]);

  const live = new Set(sheets.map((x) => x.id));
  const all = [...closing.filter((c) => !live.has(c.id)), ...sheets];
  return (
    <>
      {all.map((sh) => (
        <Sheet
          key={sh.id}
          open={live.has(sh.id)}
          title={sh.title}
          size={sh.size ?? 'auto'}
          label={typeof sh.title === 'string' ? sh.title : 'Sheet'}
          onClose={() => closeSheet(sh.id)}
        >
          {sh.content}
        </Sheet>
      ))}
    </>
  );
}
