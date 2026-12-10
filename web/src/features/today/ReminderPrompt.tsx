import { useState } from 'react';
import { useSettings } from '../../data';
import { toast } from '../../lib/stores';
import { Button, Card, Icon } from '../../ui';
import s from './today.module.css';

const DISMISSED = 'word.today.reminderPrompt.dismissed';
const read = (): boolean => {
  try {
    return localStorage.getItem(DISMISSED) === '1';
  } catch {
    return false;
  }
};
const write = () => {
  try {
    localStorage.setItem(DISMISSED, '1');
  } catch {
    /* private mode: the card just comes back next visit */
  }
};

/**
 * "Want a gentle daily reminder?" (Android `NotificationPromptCard`). "Turn on" switches the habit reminder on in the same
 * settings the Android app reads and asks the browser for notification permission; in-app reminders then appear while
 * Word is open. Hidden once permission is granted or blocked, when the user said "Not now", when reminders were switched
 * off in Settings, and in browsers without notifications.
 */
export function ReminderPrompt() {
  const { settings, loaded, update } = useSettings();
  const [dismissed, setDismissed] = useState(read);
  const [perm, setPerm] = useState<NotificationPermission | 'unsupported'>(() => (typeof Notification === 'undefined' ? 'unsupported' : Notification.permission));
  if (!loaded || dismissed || perm !== 'default' || !settings.habit.remindersEnabled) return null;

  const dismiss = () => {
    write();
    setDismissed(true);
  };
  const turnOn = async () => {
    void update({ habit: { remindersEnabled: true } });
    try {
      const result = await Notification.requestPermission();
      setPerm(result);
      if (result === 'granted') toast('Reminders are on while Word is open', { kind: 'success' });
      else dismiss();
    } catch {
      dismiss();
    }
  };

  return (
    <Card variant="surface" className={s.block} aria-label="Daily reminder" data-testid="reminder-prompt">
      <div className={s.promptHead}>
        <Icon name="clock" size={24} className={s.noteIcon} />
        <h3 className={s.tileTitle}>Want a gentle daily reminder?</h3>
      </div>
      <p className={s.muted}>A quiet nudge at a time that suits you, shown while Word is open. You can change or turn it off any time in Settings.</p>
      <div className={s.row}>
        <Button size="sm" onClick={() => void turnOn()}>
          Turn on
        </Button>
        <Button size="sm" variant="ghost" onClick={dismiss}>
          Not now
        </Button>
      </div>
    </Card>
  );
}
