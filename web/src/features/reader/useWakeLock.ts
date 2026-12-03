import { useEffect } from 'react';

interface WakeLockSentinelLike {
  release(): Promise<void>;
}

/** Keeps the screen on while `enabled` and the page is visible (Wake Lock API; silently a no-op where unsupported). */
export function useWakeLock(enabled: boolean): void {
  useEffect(() => {
    const wl = (navigator as Navigator & { wakeLock?: { request(type: 'screen'): Promise<WakeLockSentinelLike> } }).wakeLock;
    if (!enabled || !wl) return;
    let sentinel: WakeLockSentinelLike | null = null;
    let cancelled = false;
    const acquire = () => {
      if (cancelled || document.visibilityState !== 'visible' || sentinel) return;
      wl.request('screen').then(
        (s) => {
          if (cancelled) void s.release().catch(() => undefined);
          else sentinel = s;
          (s as unknown as EventTarget).addEventListener?.('release', () => {
            if (sentinel === s) sentinel = null;
          });
        },
        () => undefined,
      );
    };
    acquire();
    document.addEventListener('visibilitychange', acquire);
    return () => {
      cancelled = true;
      document.removeEventListener('visibilitychange', acquire);
      void sentinel?.release().catch(() => undefined);
      sentinel = null;
    };
  }, [enabled]);
}
