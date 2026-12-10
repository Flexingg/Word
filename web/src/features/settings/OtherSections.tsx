import { useEffect, useState } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { useSettings, type GoalType, type StreakRule, type ThemeMode } from '../../data';
import { getMeta } from '../../lib/content';
import type { ContentMeta } from '../../lib/contentTypes';
import { APP_VERSION, exportMyData } from '../../lib/settings/export';
import { GOAL_CHAPTERS, GOAL_MINUTES, SPEED, SPEED_PRESETS, formatMinute, formatSpeed, minuteToTime, timeToMinute } from '../../lib/settings/model';
import { toast } from '../../lib/stores';
import { Button, Card, Chip, Icon, Segmented } from '../../ui';
import { Field, RangeField, Toggle } from './Controls';
import s from './settings.module.css';

const THEMES: { value: ThemeMode; label: string }[] = [
  { value: 'system', label: 'System' },
  { value: 'light', label: 'Light' },
  { value: 'dark', label: 'Dark' },
  { value: 'amoled', label: 'AMOLED' },
];

export function AppearanceSection() {
  const { settings, update } = useSettings();
  const a = settings.appearance;
  return (
    <Card variant="surface" className={s.group} as="section" aria-labelledby="h-appearance">
      <h2 className={s.h} id="h-appearance">
        Appearance
      </h2>
      <Field label="Theme">
        <Segmented label="Theme" options={THEMES} value={a.theme} onChange={(theme) => void update({ appearance: { theme } })} fullWidth />
      </Field>
      <Toggle label="Reduce transparency" hint="Solid bars instead of frosted glass" checked={a.reduceTransparency} onChange={(reduceTransparency) => void update({ appearance: { reduceTransparency } })} />
      <Toggle label="Reduce motion" hint="Turns off springs and drifting glows" checked={a.reduceMotion} onChange={(reduceMotion) => void update({ appearance: { reduceMotion } })} />
    </Card>
  );
}

export function AudioSection() {
  const { settings, update } = useSettings();
  const au = settings.audio;
  return (
    <Card variant="surface" className={s.group} as="section" aria-labelledby="h-audio">
      <h2 className={s.h} id="h-audio">
        Listening
      </h2>
      <RangeField label="Default speed" value={au.speed} {...SPEED} format={formatSpeed} onCommit={(speed) => void update({ audio: { speed } })} />
      <div className={s.chips} role="group" aria-label="Speed presets">
        {SPEED_PRESETS.map((p) => (
          <Chip key={p} selected={Math.abs(au.speed - p) < 0.001} onClick={() => void update({ audio: { speed: p } })}>
            {formatSpeed(p)}
          </Chip>
        ))}
      </div>
      <Toggle label="Continuous play" hint="Keep going into the next chapter" checked={au.continuous} onChange={(continuous) => void update({ audio: { continuous } })} />
    </Card>
  );
}

const GOALS: { value: GoalType; label: string }[] = [
  { value: 'minutes', label: 'Minutes' },
  { value: 'chapters', label: 'Chapters' },
  { value: 'plan', label: 'Plan' },
];
const STREAKS: { value: StreakRule; label: string }[] = [
  { value: 'any_activity', label: 'Any reading' },
  { value: 'goal_met', label: 'Goal met' },
];

type Perm = NotificationPermission | 'unsupported';
const permission = (): Perm => (typeof Notification === 'undefined' ? 'unsupported' : Notification.permission);

export function HabitSection() {
  const { settings, update } = useSettings();
  const h = settings.habit;
  const [perm, setPerm] = useState<Perm>(permission);
  const set = (patch: Partial<typeof h>) => void update({ habit: patch });
  const choices = h.goalType === 'minutes' ? GOAL_MINUTES : GOAL_CHAPTERS;
  const unit = h.goalType === 'minutes' ? 'min' : h.goalValue === 1 ? 'chapter' : 'chapters';

  async function ask() {
    if (typeof Notification === 'undefined') return;
    setPerm(await Notification.requestPermission());
  }
  return (
    <Card variant="surface" className={s.group} as="section" aria-labelledby="h-habit">
      <h2 className={s.h} id="h-habit">
        Daily habit
      </h2>
      <Field label="Daily goal">
        <Segmented label="Daily goal" options={GOALS} value={h.goalType} onChange={(goalType) => set({ goalType })} fullWidth />
      </Field>
      {h.goalType === 'plan' ? (
        <p className={s.hint}>Your goal is finishing today’s plan reading.</p>
      ) : (
        <div className={s.chips} role="group" aria-label={`Goal in ${h.goalType}`}>
          {choices.map((v) => (
            <Chip key={v} selected={h.goalValue === v} onClick={() => set({ goalValue: v })}>
              {v} {unit}
            </Chip>
          ))}
          {!(choices as readonly number[]).includes(h.goalValue) && <Chip selected>{h.goalValue} {unit}</Chip>}
        </div>
      )}
      <Field label="Streak counts when">
        <Segmented label="Streak counts when" options={STREAKS} value={h.streakRule} onChange={(streakRule) => set({ streakRule })} fullWidth />
      </Field>

      <Toggle label="Reminders" hint="Saved to your account. Shown in Word while it is open; the Android app delivers them any time" checked={h.remindersEnabled} onChange={(remindersEnabled) => set({ remindersEnabled })} />
      {h.remindersEnabled && (
        <>
          <Field label="Reminder time">
            <Segmented
              label="Reminder time"
              options={[
                { value: 'auto', label: 'Learn from my habits' },
                { value: 'fixed', label: 'Fixed time' },
              ]}
              value={h.reminderMode}
              onChange={(reminderMode) => set({ reminderMode })}
              fullWidth
            />
          </Field>
          {h.reminderMode === 'fixed' && (
            <label className={s.timeRow}>
              <span>Remind me at</span>
              <input
                type="time"
                className={s.time}
                value={minuteToTime(h.fixedReminderMinute)}
                aria-label={`Reminder time, currently ${formatMinute(h.fixedReminderMinute)}`}
                onChange={(e) => {
                  const m = timeToMinute(e.target.value);
                  if (m !== undefined) set({ fixedReminderMinute: m });
                }}
              />
            </label>
          )}
          <div className={s.notice} role="note">
            <Icon name="info" size={18} />
            <div>
              <p>
                <b>Web reminders are best effort.</b> They only appear while Word is open, or the next time you open it (up to a few hours late): as a banner in the app and, if you allow notifications, as a system notification while Word is open in the background. Nothing is sent while Word is closed. For reliable reminders, use the Android app: it reads the same settings.
              </p>
              {perm === 'unsupported' && <p className={s.hint}>This browser does not support notifications.</p>}
              {perm === 'granted' && <p className={s.hint}>Notifications are allowed for Word on this device.</p>}
              {perm === 'denied' && <p className={s.hint}>Notifications are blocked for this site. Allow them in your browser’s site settings if you want them.</p>}
              {perm === 'default' && (
                <Button variant="tonal" size="sm" onClick={() => void ask()}>
                  Allow notifications
                </Button>
              )}
            </div>
          </div>
        </>
      )}
      <Toggle label="Weekly summary" hint="A short recap of your week" checked={h.weeklySummary} onChange={(weeklySummary) => set({ weeklySummary })} />
    </Card>
  );
}

export function AccountSection() {
  const { user, signOut } = useAuth();
  const { settings } = useSettings();
  const [busy, setBusy] = useState(false);
  if (!user) return null;
  async function doExport() {
    if (!user) return;
    setBusy(true);
    try {
      const { filename, counts } = await exportMyData({ uid: user.uid, email: user.email }, settings);
      const total = Object.values(counts).reduce((a, b) => a + b, 0);
      toast(`Saved ${filename} (${total} items)`, { kind: 'success' });
    } catch (e) {
      toast(`Export failed: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  }
  return (
    <Card variant="surface" className={s.group} as="section" aria-labelledby="h-account">
      <h2 className={s.h} id="h-account">
        Account
      </h2>
      <div className={s.who}>
        {user.photoURL ? <img src={user.photoURL} alt="" className={s.avatar} referrerPolicy="no-referrer" /> : <span className={s.avatar} aria-hidden="true" />}
        <div>
          <p className={s.name} data-testid="account-name">
            {user.displayName ?? 'Signed in'}
          </p>
          {user.email && <p className={s.hint}>{user.email}</p>}
        </div>
      </div>
      <div className={s.actions}>
        <Button variant="tonal" onClick={() => void signOut()}>
          Sign out
        </Button>
        <Button variant="tonal" icon="share" loading={busy} onClick={() => void doExport()}>
          Export my data
        </Button>
      </div>
      <p className={s.hint}>Export downloads a JSON file with your notes, highlights, bookmarks, reading history, plans, prayers and settings.</p>
      <p className={s.hint}>
        <a href="https://cor925.com/delete-account" target="_blank" rel="noopener noreferrer" className={s.danger}>
          Delete account
        </a>{' '}
        opens cor925.com, where you can ask for your account and all of its data to be deleted.
      </p>
    </Card>
  );
}

export function AboutSection() {
  const [meta, setMeta] = useState<ContentMeta | null>(null);
  useEffect(() => {
    getMeta().then(setMeta).catch(() => undefined);
  }, []);
  return (
    <Card variant="surface" className={s.group} as="section" aria-labelledby="h-about">
      <h2 className={s.h} id="h-about">
        About
      </h2>
      <dl className={s.facts}>
        <dt>Word for the web</dt>
        <dd>Version {APP_VERSION}</dd>
        <dt>Bible content</dt>
        <dd>{meta ? `Version ${meta.version} · ${meta.counts.verses.toLocaleString()} verses` : 'Loading…'}</dd>
      </dl>
      <h3 className={s.h3}>Credits and licences</h3>
      <ul className={s.credits}>
        <li>{meta?.bible ?? 'Berean Bible (BSB), public domain'}.</li>
        <li>{meta?.strongs ?? 'Strong’s Hebrew and Greek lexicon data is in the public domain.'}</li>
        <li>
          {meta?.crossRefs ?? 'Cross-reference data from OpenBible.info, licensed CC-BY 4.0 (https://www.openbible.info/labs/cross-references/).'}
        </li>
      </ul>
      <p className={s.links}>
        <a href="https://cor925.com" target="_blank" rel="noopener noreferrer">
          cor925.com
        </a>
        <a href="https://cor925.com/privacy" target="_blank" rel="noopener noreferrer">
          Privacy policy
        </a>
        <a href="https://www.openbible.info/labs/cross-references/" target="_blank" rel="noopener noreferrer">
          OpenBible.info
        </a>
      </p>
      <p className={s.hint}>Word is made by Cor925.</p>
    </Card>
  );
}
