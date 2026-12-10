/**
 * Responsive breakpoints, in CSS pixels. Android's `WIDE_MIN_DP` (600) is the tablet line, so a 7"+ tablet or a phone in
 * landscape gets the side rail and the wide layouts, exactly like the native app.
 *
 * CSS cannot read these constants (no custom media without a plugin), so every stylesheet repeats the number in its
 * `@media (min-width: …)`. `src/lib/layout.test.ts` scans all `*.css` files and fails when an `@media (min-width)` uses a
 * value that is not listed here, so the two never drift apart. JS that needs to know (two-pane routes) uses the hooks below.
 *
 *  - WIDE_MIN_PX   600   side rail instead of the bottom bar, content beside the rail, two-column reader margin
 *  - LARGE_MIN_PX  1100  list/detail two-pane (Notes, Prayer), the widest page grids
 */
import { useSyncExternalStore } from 'react';

export const WIDE_MIN_PX = 600;
export const LARGE_MIN_PX = 1100;

/** The only `@media (min-width)` values stylesheets may use (checked by layout.test.ts). */
export const CSS_BREAKPOINTS: readonly number[] = [WIDE_MIN_PX, LARGE_MIN_PX];

function subscribeTo(query: string) {
  return (onChange: () => void) => {
    if (typeof matchMedia !== 'function') return () => {};
    const mq = matchMedia(query);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  };
}

/** Live `(min-width: px)` match; false where matchMedia does not exist (tests, SSR). */
export function useMinWidth(px: number): boolean {
  const query = `(min-width: ${px}px)`;
  return useSyncExternalStore(
    subscribeTo(query),
    () => typeof matchMedia === 'function' && matchMedia(query).matches,
    () => false,
  );
}

/** Tablet or wider (>= 600px): the side-rail layout. */
export const useIsWide = () => useMinWidth(WIDE_MIN_PX);
/** Large (>= 1100px): list/detail two-pane layouts. */
export const useIsLarge = () => useMinWidth(LARGE_MIN_PX);
