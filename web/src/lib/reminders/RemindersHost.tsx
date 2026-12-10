import { useEffect } from 'react';
import { useNavigate } from 'react-router';
import { useCollection, useWriter } from '../../data';
import { Button, Icon } from '../../ui';
import { dismissBanner, useBanners } from './banner';
import s from './reminders.module.css';

/** In-app reminder banners, stacked at the top of the screen (the primary reminder surface on the web). */
export function RemindersHost() {
  const items = useBanners();
  const navigate = useNavigate();
  const prayers = useCollection('prayers');
  const writer = useWriter('prayers');
  // A tapped system notification asks this window (through the service worker) to open its page.
  useEffect(() => {
    if (!('serviceWorker' in navigator)) return;
    const onMessage = (e: MessageEvent) => {
      const d = e.data as { type?: string; url?: unknown } | null;
      if (d?.type === 'WORD_OPEN' && typeof d.url === 'string' && d.url.startsWith('/')) navigate(d.url);
    };
    navigator.serviceWorker.addEventListener('message', onMessage);
    return () => navigator.serviceWorker.removeEventListener('message', onMessage);
  }, [navigate]);
  if (items.length === 0) return null;
  return (
    <div className={s.host} role="region" aria-label="Reminders">
      {items.map((r) => {
        const prayer = r.prayerId ? prayers.docs.find((p) => p.id === r.prayerId) : undefined;
        return (
          <div key={r.key} className={s.banner} role="status" data-testid="reminder-banner" data-kind={r.kind}>
            <Icon name={r.kind === 'prayer' ? 'prayer' : r.kind === 'weekly' ? 'progress' : 'today'} size={22} />
            <div className={s.text}>
              <strong>{r.title}</strong>
              <span>{r.body}</span>
            </div>
            <div className={s.actions}>
              {prayer && (
                <Button
                  size="sm"
                  variant="tonal"
                  onClick={() => {
                    void writer.patch(prayer.id, { prayedCount: prayer.prayedCount + 1, lastPrayed: Date.now() });
                    dismissBanner(r.key);
                  }}
                >
                  Prayed
                </Button>
              )}
              <Button
                size="sm"
                onClick={() => {
                  dismissBanner(r.key);
                  navigate(r.url);
                }}
              >
                Open
              </Button>
              <button type="button" className={s.close} aria-label="Dismiss reminder" onClick={() => dismissBanner(r.key)}>
                <Icon name="close" size={18} />
              </button>
            </div>
          </div>
        );
      })}
    </div>
  );
}
