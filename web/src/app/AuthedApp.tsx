import { lazy, Suspense, useEffect } from 'react';
import { startSettingsSync } from '../data/settings';
import { startPositionSync } from '../lib/stores/position';
import { AppRoutes } from './routes';

const HabitEngines = lazy(() => import('./HabitEngines'));

/** Everything that exists only while signed in: settings + reading-position sync, then the routed shell. */
export function AuthedApp({ uid }: { uid: string }) {
  useEffect(() => startSettingsSync(uid, (e) => console.error('settings listener failed', e)), [uid]);
  useEffect(() => startPositionSync(), []);
  return (
    <>
      <AppRoutes />
      <Suspense fallback={null}>
        <HabitEngines />
      </Suspense>
    </>
  );
}
