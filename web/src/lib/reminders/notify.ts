/** System notifications for reminders, through the service worker (the only way installed PWAs can show them). */
import type { DueReminder } from './due';

export const notificationsSupported = (): boolean => typeof Notification !== 'undefined';

/**
 * Shows a system notification for a reminder when permission is granted. Returns true when one was shown. Never throws:
 * the in-app banner is the primary surface, this is the extra one while Word is open in a background tab or window.
 */
export async function showSystemNotification(r: DueReminder): Promise<boolean> {
  try {
    if (!notificationsSupported() || Notification.permission !== 'granted') return false;
    const options: NotificationOptions = {
      body: r.body,
      tag: r.key,
      icon: '/icon-192.png',
      badge: '/icon-192.png',
      data: { url: r.url, key: r.key },
    };
    const reg = 'serviceWorker' in navigator ? await navigator.serviceWorker.getRegistration() : undefined;
    if (reg) {
      await reg.showNotification(r.title, options);
      return true;
    }
    const n = new Notification(r.title, options);
    n.onclick = () => {
      window.focus();
      n.close();
    };
    return true;
  } catch {
    return false;
  }
}
