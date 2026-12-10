import { lazy } from 'react';
import { Navigate, Route, Routes } from 'react-router';
import { Shell, type MenuItem, type NavTab } from './Shell';

/*
 * THE ONE WIRING FILE. Feature agents never edit this: each feature owns `src/features/<name>/index.tsx` (default export =
 * its route component, mounted at `/<name>/*` so it can declare its own nested <Routes>) and, for audio only,
 * `src/features/audio/slots.tsx` (mini player + engine registration; see app/slots.tsx).
 *
 * Feature modules are lazy-loaded: each becomes its own chunk. A crash inside one is contained by <FeatureBoundary>.
 */
const Today = lazy(() => import('../features/today'));
const Reader = lazy(() => import('../features/reader'));
const Audio = lazy(() => import('../features/audio'));
const Notes = lazy(() => import('../features/notes'));
const Plans = lazy(() => import('../features/plans'));
const Prayer = lazy(() => import('../features/prayer'));
const Progress = lazy(() => import('../features/progress'));
const Search = lazy(() => import('../features/search'));
const Settings = lazy(() => import('../features/settings'));
const Circles = lazy(() => import('../features/circles'));
const Memory = lazy(() => import('../features/memory'));
const Catechism = lazy(() => import('../features/catechism'));
const JoinCircle = lazy(() => import('../features/circles/JoinPage'));
const Books = lazy(() => import('../features/books'));
const Library = lazy(() => import('../features/library'));
const Share = lazy(() => import('../features/share'));
const TodayNote = lazy(() => import('../features/share/TodayNote'));

/** The five tabs of the nav island, in order. */
export const TABS: readonly NavTab[] = [
  { to: '/', label: 'Today', icon: 'today', end: true },
  { to: '/read', label: 'Read', icon: 'read' },
  { to: '/listen', label: 'Listen', icon: 'listen' },
  { to: '/notes', label: 'Notes', icon: 'notes' },
  { to: '/plans', label: 'Plans', icon: 'plans' },
];

/** Entries of the account menu in the header (Search also has its own header button). */
export const MENU: readonly MenuItem[] = [
  { to: '/books', label: 'Books', icon: 'read' },
  { to: '/library', label: 'Bibles & commentaries', icon: 'list' },
  { to: '/circles', label: 'Circles', icon: 'user' },
  { to: '/memory', label: 'Memory verses', icon: 'sparkle' },
  { to: '/catechism', label: 'Catechisms', icon: 'read' },
  { to: '/prayer', label: 'Prayer', icon: 'prayer' },
  { to: '/progress', label: 'Progress', icon: 'progress' },
  { to: '/search', label: 'Search', icon: 'search' },
  { to: '/settings', label: 'Settings', icon: 'settings' },
];

export function AppRoutes() {
  return (
    <Routes>
      <Route element={<Shell tabs={TABS} menu={MENU} />}>
        <Route index element={<Today />} />
        <Route path="read/*" element={<Reader />} />
        <Route path="listen/*" element={<Audio />} />
        <Route path="notes/*" element={<Notes />} />
        <Route path="plans/*" element={<Plans />} />
        <Route path="prayer/*" element={<Prayer />} />
        <Route path="progress/*" element={<Progress />} />
        <Route path="search/*" element={<Search />} />
        <Route path="settings/*" element={<Settings />} />
        <Route path="memory/*" element={<Memory />} />
        <Route path="catechism/*" element={<Catechism />} />
        <Route path="circles/*" element={<Circles />} />
        <Route path="books/*" element={<Books />} />
        <Route path="library/*" element={<Library />} />
        <Route path="j/:cid/:token" element={<JoinCircle />} />
        <Route path="share" element={<Share />} />
        <Route path="today-note" element={<TodayNote />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Route>
    </Routes>
  );
}
