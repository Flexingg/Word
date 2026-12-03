/**
 * Global audio slot (loaded by the shell at start-up): installs the playback engine and renders the mini player above the
 * nav island. Idle -> renders nothing.
 */
import { useLocation, useNavigate } from 'react-router';
import { books } from '../../lib/bible';
import { createEngine } from '../../lib/audio/engine';
import { registerPlayerEngine, usePlayer, player } from '../../lib/stores';
import { IconButton } from '../../ui';
import s from './mini.module.css';

const unregister = registerPlayerEngine((api) => createEngine(api));
if (import.meta.hot) import.meta.hot.dispose(() => unregister());

export default function MiniPlayer() {
  const chapter = usePlayer((p) => p.chapter);
  const status = usePlayer((p) => p.status);
  const verse = usePlayer((p) => p.verse);
  const positionMs = usePlayer((p) => p.positionMs);
  const durationMs = usePlayer((p) => p.durationMs);
  const navigate = useNavigate();
  const { pathname } = useLocation();

  // The full player is on screen: no need for the mini one.
  if (!chapter || pathname.startsWith('/listen')) return null;

  const title = `${books.name(chapter.book)} ${chapter.chapter}`;
  const playing = status === 'playing';
  const subtitle =
    status === 'error' ? 'Playback problem. Tap play to retry' : status === 'loading' ? 'Loading…' : verse ? `Verse ${verse}` : status === 'paused' ? 'Paused' : status === 'ended' ? 'Finished' : 'Listening';
  const progress = durationMs > 0 ? Math.min(1, positionMs / durationMs) : 0;

  return (
    <div className={`${s.mini} glass`} role="region" aria-label="Mini player" data-testid="mini-player">
      <button type="button" className={s.open} onClick={() => navigate('/listen')} aria-label={`Open player, ${title}`}>
        <span className={s.title}>{title}</span>
        <span className={s.sub}>{subtitle}</span>
      </button>
      <IconButton
        icon={playing ? 'pause' : 'play'}
        label={playing ? 'Pause' : 'Play'}
        variant="filled"
        onClick={() => player.toggle()}
      />
      <IconButton icon="close" label="Stop and close player" size="sm" onClick={() => player.stop()} />
      <div className={s.track} aria-hidden>
        <div className={s.fill} style={{ transform: `scaleX(${progress})` }} />
      </div>
    </div>
  );
}
