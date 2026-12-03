import { toast } from '../stores';

/**
 * Registers the service worker (production builds only: dev never gets one, so e2e runs are unaffected) and shows an
 * "Update available" toast when a new version has installed and is waiting. Reload activates it.
 */
export function registerServiceWorker(): void {
  if (!import.meta.env.PROD || typeof navigator === 'undefined' || !('serviceWorker' in navigator)) return;
  let reloadRequested = false;
  navigator.serviceWorker.addEventListener('controllerchange', () => {
    // The first install also "changes" the controller (clients.claim): only reload when the user asked for an update.
    if (reloadRequested) window.location.reload();
  });
  const offer = (worker: ServiceWorker) =>
    toast('Update available', {
      kind: 'info',
      duration: 0,
      action: {
        label: 'Reload',
        onClick: () => {
          reloadRequested = true;
          worker.postMessage({ type: 'SKIP_WAITING' });
        },
      },
    });
  const start = async () => {
    try {
      const reg = await navigator.serviceWorker.register('/sw.js');
      if (reg.waiting && navigator.serviceWorker.controller) offer(reg.waiting);
      reg.addEventListener('updatefound', () => {
        const w = reg.installing;
        w?.addEventListener('statechange', () => {
          if (w.state === 'installed' && navigator.serviceWorker.controller) offer(w);
        });
      });
      // Long-lived tabs (installed PWA) check for a new build now and then.
      setInterval(() => void reg.update().catch(() => undefined), 60 * 60 * 1000);
    } catch {
      /* unsupported context (private mode, http): the app works without it */
    }
  };
  if (document.readyState === 'complete') void start();
  else window.addEventListener('load', () => void start(), { once: true });
}
