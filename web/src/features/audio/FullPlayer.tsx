import { useState } from 'react';
import { audioControls, useAudioExtras } from '../../lib/audio/extras';
import { formatSpeed } from '../../lib/audio/format';
import { sleepLabel } from '../../lib/audio/sleepTimer';
import { loopLabel } from '../../lib/audio/verseLoop';
import { books, chapterId, verseId } from '../../lib/bible';
import { player, usePlayer, toast } from '../../lib/stores';
import { useCollection, useWriter } from '../../data';
import { Chip, Icon, IconButton, Spinner } from '../../ui';
import { FlagGlyph, SkipGlyph } from './Glyphs';
import { FollowAlong } from './FollowAlong';
import { Scrubber } from './Scrubber';
import { LoopSheet, QueueSheet, SleepSheet, SpeedSheet } from './Sheets';
import s from './audio.module.css';

type Panel = 'speed' | 'sleep' | 'loop' | 'queue' | null;

export function FullPlayer({ onBrowse }: { onBrowse: () => void }) {
  const chapter = usePlayer((p) => p.chapter);
  const status = usePlayer((p) => p.status);
  const verse = usePlayer((p) => p.verse);
  const positionMs = usePlayer((p) => p.positionMs);
  const durationMs = usePlayer((p) => p.durationMs);
  const speed = usePlayer((p) => p.speed);
  const queueLen = usePlayer((p) => p.queue.length);
  const error = usePlayer((p) => p.error);
  const sleep = useAudioExtras((x) => x.sleep);
  const loop = useAudioExtras((x) => x.loop);
  const notice = useAudioExtras((x) => x.notice);
  const [panel, setPanel] = useState<Panel>(null);
  const { docs: flags } = useCollection('verseFlags');
  const flagWriter = useWriter('verseFlags');
  if (!chapter) return null;

  const title = `${books.name(chapter.book)} ${chapter.chapter}`;
  const total = books.verseCount(chapter.book, chapter.chapter);
  const playing = status === 'playing';
  const loading = status === 'loading';
  const flagId = String(verseId(chapter.book, chapter.chapter, verse ?? 0));
  const flagged = flags.some((f) => f.id === flagId);

  const toggleFlag = () => {
    if (flagged) {
      void flagWriter.remove(flagId).catch(() => undefined);
      toast(`Unflagged ${verse ? `${title}:${verse}` : title}`);
    } else {
      void flagWriter.put({ positionMs }, flagId).done.catch(() => toast('Could not save the flag', { kind: 'error' }));
      toast(`Flagged ${verse ? `${title}:${verse}` : title} for study`, { kind: 'success' });
    }
  };

  return (
    <div className={s.player} data-testid="full-player">
      <header className={s.playerHead}>
        <div className={s.playerTitle}>
          <h1 className={s.h1} data-testid="player-title">
            {title}
          </h1>
          <p className={s.muted} aria-live="polite">
            {status === 'error' ? 'Playback problem' : loading ? 'Loading…' : verse ? `Verse ${verse} of ${total}` : `Word · BSB`}
          </p>
        </div>
        <IconButton icon="search" label="Choose another chapter" onClick={onBrowse} />
        <IconButton icon="close" label="Stop and close player" onClick={() => player.stop()} />
      </header>

      {(error || notice) && (
        <p className={error ? s.error : s.notice} role={error ? 'alert' : 'status'}>
          {error ?? notice}
        </p>
      )}

      <FollowAlong chapter={chapter} />

      <Scrubber positionMs={positionMs} durationMs={durationMs} seed={chapterId(chapter.book, chapter.chapter)} onSeek={(ms) => player.seekToMs(ms)} />

      <div className={s.transport} role="group" aria-label="Playback controls">
        <IconButton icon="skip-prev" label="Previous chapter" size="lg" onClick={() => player.previous()} />
        <IconButton icon="arrow-left" label="Previous verse" size="md" onClick={() => player.seekToVerse(Math.max(1, (verse ?? 1) - 1))} disabled={!verse} />
        <button type="button" className={s.skip} aria-label="Back 15 seconds" onClick={() => audioControls.skipBy(-15_000)}>
          <SkipGlyph back />
        </button>
        <button type="button" className={s.playBtn} aria-label={playing ? 'Pause' : 'Play'} onClick={() => player.toggle()}>
          {loading ? <Spinner size={28} /> : <Icon name={playing ? 'pause' : 'play'} size={32} />}
        </button>
        <button type="button" className={s.skip} aria-label="Forward 15 seconds" onClick={() => audioControls.skipBy(15_000)}>
          <SkipGlyph />
        </button>
        <IconButton icon="arrow-right" label="Next verse" size="md" onClick={() => player.seekToVerse(Math.min(total, (verse ?? 0) + 1))} disabled={!verse || verse >= total} />
        <IconButton icon="skip-next" label="Next chapter" size="lg" onClick={() => player.next()} />
      </div>

      <div className={s.chips}>
        <Chip onClick={() => setPanel('speed')}>{`Speed ${formatSpeed(speed)}`}</Chip>
        <Chip icon="moon" selected={sleep.kind !== 'off'} onClick={() => setPanel('sleep')}>
          {sleep.kind === 'off' ? 'Sleep timer' : `Sleep: ${sleepLabel(sleep)}`}
        </Chip>
        <Chip icon="refresh" selected={!!loop} onClick={() => setPanel('loop')}>
          {loop ? `Loop ${loopLabel(loop)}` : 'Repeat verses'}
        </Chip>
        <Chip icon="list" onClick={() => setPanel('queue')}>
          {queueLen > 0 ? `Up next (${queueLen})` : 'Up next'}
        </Chip>
        <button type="button" className={flagged ? `${s.flagBtn} ${s.flagOn}` : s.flagBtn} aria-pressed={flagged} onClick={toggleFlag} aria-label={flagged ? 'Remove flag from this verse' : 'Flag this verse for study'}>
          <FlagGlyph filled={flagged} size={18} />
          <span>{flagged ? 'Flagged' : 'Flag verse'}</span>
        </button>
      </div>

      <SpeedSheet open={panel === 'speed'} onClose={() => setPanel(null)} />
      <SleepSheet open={panel === 'sleep'} onClose={() => setPanel(null)} />
      <LoopSheet open={panel === 'loop'} onClose={() => setPanel(null)} />
      <QueueSheet open={panel === 'queue'} onClose={() => setPanel(null)} />
    </div>
  );
}
