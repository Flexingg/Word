import { useAuth } from './auth/AuthContext';
import { AuthedApp } from './app/AuthedApp';
import { ThemeSync } from './app/theme';
import { LaunchOverlay } from './launch/LaunchOverlay';
import { SignInScreen } from './screens/SignInScreen';
import { Spinner } from './ui';

/** Auth gate: splash while the auth state is unknown, sign-in screen when signed out, the shell when signed in. */
export function App() {
  const { user, loading } = useAuth();
  return (
    <>
      <ThemeSync />
      <LaunchOverlay />
      {loading ? (
        <div style={{ display: 'grid', placeItems: 'center', minHeight: '100dvh' }} role="status" aria-label="Loading">
          <Spinner size={36} />
        </div>
      ) : user ? (
        <AuthedApp uid={user.uid} />
      ) : (
        <SignInScreen />
      )}
    </>
  );
}
