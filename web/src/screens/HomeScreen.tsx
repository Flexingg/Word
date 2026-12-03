import type { User } from 'firebase/auth';
import { Header } from '../components/Header';
import { NotesPanel } from '../components/NotesPanel';

export function HomeScreen({ user }: { user: User }) {
  return (
    <div className="home">
      <Header user={user} />
      <main className="home__main">
        <NotesPanel uid={user.uid} />
      </main>
    </div>
  );
}
