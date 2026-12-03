import { useEffect } from 'react';
import { startSettingsSync } from '../data/settings';
import { startPositionSync } from '../lib/stores/position';
import { AppRoutes } from './routes';

/** Everything that exists only while signed in: settings + reading-position sync, then the routed shell. */
export function AuthedApp({ uid }: { uid: string }) {
  useEffect(() => startSettingsSync(uid, (e) => console.error('settings listener failed', e)), [uid]);
  useEffect(() => startPositionSync(), []);
  return <AppRoutes />;
}
