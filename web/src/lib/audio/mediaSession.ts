/** Media Session API glue: lock-screen / notification metadata and controls. All calls are no-ops where unsupported. */
export interface MediaSessionHandlers {
  play(): void;
  pause(): void;
  stop(): void;
  previous(): void;
  next(): void;
  seekBy(deltaMs: number): void;
  seekTo(ms: number): void;
}

export const SEEK_STEP_MS = 15_000;
const ACTIONS = ['play', 'pause', 'stop', 'previoustrack', 'nexttrack', 'seekbackward', 'seekforward', 'seekto'] as const;

const ms = (): MediaSession | null => (typeof navigator !== 'undefined' && 'mediaSession' in navigator ? navigator.mediaSession : null);

export function setMetadata(title: string): void {
  const m = ms();
  if (!m || typeof MediaMetadata === 'undefined') return;
  try {
    m.metadata = new MediaMetadata({
      title,
      artist: 'Word · BSB',
      album: 'Word',
      artwork: [
        { src: '/icon-192.png', sizes: '192x192', type: 'image/png' },
        { src: '/icon-512.png', sizes: '512x512', type: 'image/png' },
      ],
    });
  } catch {
    /* ignore */
  }
}

export function setPlaybackState(state: MediaSessionPlaybackState): void {
  const m = ms();
  if (m) m.playbackState = state;
}

export function setPositionState(durationMs: number, positionMs: number, rate: number): void {
  const m = ms();
  if (!m || !m.setPositionState || !Number.isFinite(durationMs) || durationMs <= 0) return;
  try {
    m.setPositionState({ duration: durationMs / 1000, position: Math.min(durationMs, Math.max(0, positionMs)) / 1000, playbackRate: rate });
  } catch {
    /* invalid state while loading */
  }
}

export function clearSession(): void {
  const m = ms();
  if (!m) return;
  m.metadata = null;
  m.playbackState = 'none';
  try {
    m.setPositionState?.();
  } catch {
    /* ignore */
  }
}

export function installHandlers(h: MediaSessionHandlers): () => void {
  const m = ms();
  if (!m) return () => undefined;
  const set = (a: MediaSessionAction, fn: MediaSessionActionHandler | null) => {
    try {
      m.setActionHandler(a, fn);
    } catch {
      /* action not supported by this browser */
    }
  };
  set('play', () => h.play());
  set('pause', () => h.pause());
  set('stop', () => h.stop());
  set('previoustrack', () => h.previous());
  set('nexttrack', () => h.next());
  set('seekbackward', (d) => h.seekBy(-(d.seekOffset ? d.seekOffset * 1000 : SEEK_STEP_MS)));
  set('seekforward', (d) => h.seekBy(d.seekOffset ? d.seekOffset * 1000 : SEEK_STEP_MS));
  set('seekto', (d) => {
    if (typeof d.seekTime === 'number') h.seekTo(d.seekTime * 1000);
  });
  return () => {
    for (const a of ACTIONS) set(a, null);
  };
}
