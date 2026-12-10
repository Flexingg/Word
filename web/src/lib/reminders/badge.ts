/** App badge (Badging API). Feature-detected: browsers without it simply do nothing. */
type BadgeNav = Navigator & { setAppBadge?: (n?: number) => Promise<void>; clearAppBadge?: () => Promise<void> };

let last = -1;

/** Sets the badge to `count`, or clears it at zero. Skips repeats. Returns whether the browser supports badges. */
export function applyBadge(count: number, nav: BadgeNav | undefined = typeof navigator === 'undefined' ? undefined : navigator): boolean {
  if (!nav || typeof nav.setAppBadge !== 'function') return false;
  const n = Math.max(0, Math.trunc(count));
  if (n === last) return true;
  last = n;
  const done = n === 0 ? (nav.clearAppBadge ? nav.clearAppBadge() : nav.setAppBadge(0)) : nav.setAppBadge(n);
  void Promise.resolve(done).catch(() => undefined);
  return true;
}

/** Forget the last value (sign-out, tests). */
export function resetBadge(nav: BadgeNav | undefined = typeof navigator === 'undefined' ? undefined : navigator): void {
  last = -1;
  if (nav?.clearAppBadge) void Promise.resolve(nav.clearAppBadge()).catch(() => undefined);
}
