import { dismissToast, useToasts } from '../lib/stores/toast';
import { Icon } from './Icon';
import s from './Toast.module.css';

/** Renders the toast stack. Mounted once by the app shell: call `toast('Saved')` from `lib/stores` anywhere. */
export function ToastHost() {
  const toasts = useToasts();
  return (
    <div className={s.host} role="region" aria-label="Notifications" aria-live="polite">
      {toasts.map((t) => (
        <div key={t.id} className={`${s.toast} ${s[t.kind]} glass`} role={t.kind === 'error' ? 'alert' : 'status'}>
          <Icon name={t.kind === 'error' ? 'info' : t.kind === 'success' ? 'check' : 'sparkle'} size={18} />
          <span className={s.msg}>{t.message}</span>
          {t.action && (
            <button
              type="button"
              className={s.action}
              onClick={() => {
                t.action?.onClick();
                dismissToast(t.id);
              }}
            >
              {t.action.label}
            </button>
          )}
        </div>
      ))}
    </div>
  );
}
