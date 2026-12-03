import { useState } from 'react';
import { audioControls, useAudioExtras } from '../../lib/audio/extras';
import { SPEEDS, formatSpeed } from '../../lib/audio/format';
import { describeChapters, restOfBook } from '../../lib/audio/queue';
import { SLEEP_PRESET_MINUTES, sleepLabel } from '../../lib/audio/sleepTimer';
import { LOOP_REPEAT_CHOICES, isInfinite, loopLabel, loopPass } from '../../lib/audio/verseLoop';
import { books } from '../../lib/bible';
import { player, usePlayer } from '../../lib/stores';
import { useSetting, useSettings } from '../../data';
import { Button, Chip, IconButton, Segmented, Sheet } from '../../ui';
import { useHasAudio } from './hooks';
import s from './audio.module.css';

interface SheetProps {
  open: boolean;
  onClose: () => void;
}

export function SpeedSheet({ open, onClose }: SheetProps) {
  const speed = usePlayer((p) => p.speed);
  return (
    <Sheet open={open} onClose={onClose} title="Playback speed">
      <div className={s.chipGrid}>
        {SPEEDS.map((v) => (
          <Chip key={v} selected={Math.abs(v - speed) < 0.001} onClick={() => player.setSpeed(v)}>
            {formatSpeed(v)}
          </Chip>
        ))}
      </div>
      <p className={s.muted}>Pitch stays natural at every speed.</p>
    </Sheet>
  );
}

export function SleepSheet({ open, onClose }: SheetProps) {
  const sleep = useAudioExtras((x) => x.sleep);
  const [custom, setCustom] = useState('20');
  const set = (fn: () => void) => () => {
    fn();
    onClose();
  };
  return (
    <Sheet open={open} onClose={onClose} title="Sleep timer">
      <p className={s.muted} aria-live="polite">
        {sleep.kind === 'off' ? 'Playback fades out and pauses when the timer ends.' : `Timer: ${sleepLabel(sleep)}`}
      </p>
      <div className={s.chipGrid}>
        {SLEEP_PRESET_MINUTES.map((m) => (
          <Chip key={m} onClick={set(() => audioControls.sleepMinutes(m))}>
            {m} min
          </Chip>
        ))}
        <Chip icon="check" selected={sleep.kind === 'chapter'} onClick={set(() => audioControls.sleepEndOfChapter())}>
          End of chapter
        </Chip>
      </div>
      <div className={s.customRow}>
        <label className={s.field}>
          <span>Custom (minutes)</span>
          <input type="number" inputMode="numeric" min={1} max={600} value={custom} onChange={(e) => setCustom(e.target.value)} />
        </label>
        <Button variant="tonal" onClick={set(() => audioControls.sleepMinutes(Number(custom) || 20))}>
          Start
        </Button>
      </div>
      {sleep.kind !== 'off' && (
        <Button variant="ghost" icon="close" onClick={set(() => audioControls.sleepCancel())}>
          Turn timer off
        </Button>
      )}
    </Sheet>
  );
}

export function LoopSheet({ open, onClose }: SheetProps) {
  const chapter = usePlayer((p) => p.chapter);
  const verse = usePlayer((p) => p.verse);
  const loop = useAudioExtras((x) => x.loop);
  const count = chapter ? books.verseCount(chapter.book, chapter.chapter) : 0;
  const [first, setFirst] = useState<number | null>(null);
  const [last, setLast] = useState<number | null>(null);
  const [repeats, setRepeats] = useState(0);
  const [failed, setFailed] = useState(false);
  const a = first ?? verse ?? 1;
  const b = Math.max(a, last ?? a);
  const verses = Array.from({ length: count }, (_, i) => i + 1);
  return (
    <Sheet open={open} onClose={onClose} title="Repeat verses">
      {loop && (
        <p className={s.loopNow} role="status">
          Looping {loopLabel(loop)} {isInfinite(loop) ? '(until stopped)' : `(pass ${loopPass(loop)} of ${loop.repeats})`}
        </p>
      )}
      <div className={s.customRow}>
        <label className={s.field}>
          <span>From verse</span>
          <select value={a} onChange={(e) => setFirst(Number(e.target.value))}>
            {verses.map((v) => (
              <option key={v} value={v}>
                {v}
              </option>
            ))}
          </select>
        </label>
        <label className={s.field}>
          <span>To verse</span>
          <select value={b} onChange={(e) => setLast(Number(e.target.value))}>
            {verses.filter((v) => v >= a).map((v) => (
              <option key={v} value={v}>
                {v}
              </option>
            ))}
          </select>
        </label>
      </div>
      <Segmented
        label="Repeats"
        value={String(repeats)}
        onChange={(v) => setRepeats(Number(v))}
        options={LOOP_REPEAT_CHOICES.map((r) => ({ value: String(r), label: r === 0 ? '∞' : `${r}×` }))}
        fullWidth
      />
      {failed && <p className={s.error}>This chapter has no verse timings, so it can&apos;t be looped.</p>}
      <div className={s.sheetActions}>
        <Button
          icon="refresh"
          onClick={async () => {
            const ok = await audioControls.startLoop(a, b, repeats);
            setFailed(!ok);
            if (ok) onClose();
          }}
        >
          Start loop
        </Button>
        {loop && (
          <Button variant="ghost" onClick={() => audioControls.stopLoop()}>
            Stop loop
          </Button>
        )}
      </div>
    </Sheet>
  );
}

export function QueueSheet({ open, onClose }: SheetProps) {
  const queue = usePlayer((p) => p.queue);
  const chapter = usePlayer((p) => p.chapter);
  const hasAudio = useHasAudio();
  const { update } = useSettings();
  const continuous = useSetting((x) => x.audio.continuous);
  const tail = queue.length > 0 ? queue[queue.length - 1] : chapter;
  const restCount = tail ? restOfBook(tail, books.books.map((b) => b.chapters), hasAudio).length : 0;
  return (
    <Sheet open={open} onClose={onClose} title="Up next">
      <Chip icon="check" selected={continuous} onClick={() => void update({ audio: { continuous: !continuous } })}>
        Continue into the next chapter
      </Chip>
      {queue.length === 0 ? (
        <p className={s.muted}>{continuous ? 'Nothing queued: playback continues with the next chapter.' : 'Nothing queued: playback stops at the end of the chapter.'}</p>
      ) : (
        <ol className={s.queueList} data-testid="queue-list">
          {queue.map((q, i) => (
            <li key={`${q.book}:${q.chapter}:${i}`} className={s.queueItem}>
              <span>
                {books.name(q.book)} {q.chapter}
                {q.fromVerse ? `:${q.fromVerse}` : ''}
              </span>
              <IconButton
                icon="trash"
                size="sm"
                label={`Remove ${books.name(q.book)} ${q.chapter} from the queue`}
                onClick={() => player.setQueue(queue.filter((_, j) => j !== i))}
              />
            </li>
          ))}
        </ol>
      )}
      <div className={s.sheetActions}>
        {tail && restCount > 0 && (
          <Button
            variant="tonal"
            icon="plus"
            onClick={() => player.enqueue(restOfBook(tail, books.books.map((b) => b.chapters), hasAudio))}
          >
            {`Queue the rest of ${books.name(tail.book)}`}
          </Button>
        )}
        {queue.length > 0 && (
          <Button variant="ghost" icon="trash" onClick={() => player.clearQueue()}>
            Clear queue ({describeChapters(queue, (b) => books.name(b))})
          </Button>
        )}
      </div>
    </Sheet>
  );
}
