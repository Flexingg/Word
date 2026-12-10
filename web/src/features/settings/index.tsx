import { PageHeader } from '../../ui';
import { AboutSection, AccountSection, AppearanceSection, AudioSection, HabitSection } from './OtherSections';
import { BackupSection } from './BackupSection';
import { OfflineSection } from './OfflineSection';
import { VaultSection } from '../vault/VaultSection';
import { ReaderSection } from './ReaderSection';
import s from './settings.module.css';

/**
 * Settings, mounted at `/settings`. Grouped like Android `feature/settings`: appearance, reader (with a live preview),
 * listening, daily habit, account (sign out, delete account, export my data) and about. Every control writes through
 * `useSettings().update`, so changes are optimistic, synced to Firestore and shared with the Android app.
 */
export default function SettingsPage() {
  return (
    <>
      <PageHeader title="Settings" subtitle="Make Word yours" />
      <div className={s.stack}>
        <AppearanceSection />
        <ReaderSection />
        <AudioSection />
        <HabitSection />
        <OfflineSection />
        <VaultSection />
        <BackupSection />
        <AccountSection />
        <AboutSection />
      </div>
    </>
  );
}
