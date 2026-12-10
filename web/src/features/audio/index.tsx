import { lazy, Suspense, useState } from 'react';
import { Navigate, Route, Routes } from 'react-router';
import { usePlayer } from '../../lib/stores';
import { PageHeader, Button } from '../../ui';
import { Chooser } from './Chooser';
import { FlagList } from './FlagList';
import { FullPlayer } from './FullPlayer';
import s from './audio.module.css';

const CarMode = lazy(() => import('./CarMode'));

function ListenPage() {
  const loaded = usePlayer((p) => p.chapter !== null);
  const [browse, setBrowse] = useState(false);
  const showPlayer = loaded && !browse;
  return (
    <>
      {showPlayer ? (
        <FullPlayer onBrowse={() => setBrowse(true)} />
      ) : (
        <>
          <PageHeader
            title="Listen"
            subtitle="Hear the Bible read aloud"
            actions={
              loaded ? (
                <Button variant="tonal" size="sm" icon="play" onClick={() => setBrowse(false)}>
                  Now playing
                </Button>
              ) : undefined
            }
          />
          <Chooser onStarted={() => setBrowse(false)} />
        </>
      )}
      <div className={s.below}>
        {loaded && (
          <Button to="/listen/car" variant="tonal" size="sm" icon="listen" data-testid="car-mode-link">
            Car mode
          </Button>
        )}
        <FlagList />
      </div>
    </>
  );
}

/** Listen, mounted at `/listen/*`: chooser when idle, full player when something is loaded. */
export default function AudioRoutes() {
  return (
    <Routes>
      <Route index element={<ListenPage />} />
      <Route
        path="car"
        element={
          <Suspense fallback={null}>
            <CarMode />
          </Suspense>
        }
      />
      <Route path="*" element={<Navigate to="/listen" replace />} />
    </Routes>
  );
}
