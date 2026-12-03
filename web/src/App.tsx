import { Navigate, Route, Routes } from 'react-router';
import { useAuth } from './auth/AuthContext';
import { HomeScreen } from './screens/HomeScreen';
import { SignInScreen } from './screens/SignInScreen';

export function App() {
  const { user, loading } = useAuth();
  if (loading) return <div className="splash" role="status" aria-label="Loading" />;
  return (
    <Routes>
      <Route path="/" element={user ? <HomeScreen user={user} /> : <SignInScreen />} />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
