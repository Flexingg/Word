import { useSettings, type ThemeMode } from '../../data';
import { Card, PageHeader, Segmented } from '../../ui';
import s from './settings.module.css';

const THEMES: { value: ThemeMode; label: string }[] = [
  { value: 'system', label: 'System' },
  { value: 'light', label: 'Light' },
  { value: 'dark', label: 'Dark' },
  { value: 'amoled', label: 'AMOLED' },
];

/**
 * Settings: appearance, reader, audio, habit, account. Owned by the settings feature agent. Only the theme switch is
 * wired so far, which also exercises `useSettings()` end to end.
 */
export default function SettingsPage() {
  const { settings, update } = useSettings();
  const a = settings.appearance;
  return (
    <>
      <PageHeader title="Settings" subtitle="Make Word yours" />
      <Card variant="surface" className={s.group}>
        <h2 className={s.h}>Appearance</h2>
        <Segmented label="Theme" options={THEMES} value={a.theme} onChange={(theme) => void update({ appearance: { theme } })} fullWidth />
        <label className={s.toggle}>
          <input type="checkbox" checked={a.reduceTransparency} onChange={(e) => void update({ appearance: { reduceTransparency: e.target.checked } })} />
          <span>Reduce transparency</span>
        </label>
        <label className={s.toggle}>
          <input type="checkbox" checked={a.reduceMotion} onChange={(e) => void update({ appearance: { reduceMotion: e.target.checked } })} />
          <span>Reduce motion</span>
        </label>
      </Card>
      <p className={s.note}>More settings are on the way: reader typography, audio, goals and reminders.</p>
    </>
  );
}
