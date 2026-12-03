import type { User } from 'firebase/auth';
import { useAuth } from '../auth/AuthContext';

export function Header({ user }: { user: User }) {
  const { signOut } = useAuth();
  const name = user.displayName || user.email || 'Signed in';
  const initial = name.trim().charAt(0).toUpperCase();
  return (
    <header className="header">
      <div className="header__who">
        {user.photoURL ? (
          <img className="avatar" src={user.photoURL} alt="" referrerPolicy="no-referrer" />
        ) : (
          <span className="avatar avatar--fallback" aria-hidden="true">
            {initial}
          </span>
        )}
        <span className="header__name" data-testid="user-name">
          {name}
        </span>
      </div>
      <button type="button" className="btn btn--ghost" onClick={() => void signOut()}>
        Sign out
      </button>
    </header>
  );
}
