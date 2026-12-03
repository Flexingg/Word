import { useEffect, useState } from 'react';
import { decodeVerseId, formatVerseId, readPath } from '../../lib/bible';
import { getChapter, plainText } from '../../lib/content';
import { player, toast } from '../../lib/stores';
import { useCollection, useWriter, type Doc } from '../../data';
import { Button, Card } from '../../ui';
import { playAtMs } from './hooks';
import s from './audio.module.css';

function FlagRow({ flag, onDone }: { flag: Doc<'verseFlags'>; onDone: (f: Doc<'verseFlags'>) => void }) {
  const id = Number(flag.id);
  const { book, chapter, verse } = decodeVerseId(id);
  const [text, setText] = useState('');
  useEffect(() => {
    let live = true;
    if (verse > 0) {
      getChapter(book, chapter)
        .then((c) => {
          const v = c.verses.find((x) => x.v === verse);
          if (live && v) setText(plainText(v.t));
        })
        .catch(() => undefined);
    }
    return () => {
      live = false;
    };
  }, [book, chapter, verse]);
  const label = formatVerseId(id).replace(/:0$/, '');
  return (
    <li>
      <Card variant="surface" padding="md" className={s.flagCard}>
        <div className={s.flagHead}>
          <strong>{label}</strong>
          {verse === 0 && flag.positionMs !== undefined && <span className={s.muted}>flagged at {Math.floor(flag.positionMs / 60000)}:{String(Math.floor(flag.positionMs / 1000) % 60).padStart(2, '0')}</span>}
        </div>
        {text && <p className={`${s.flagText} scripture`}>{text}</p>}
        <div className={s.flagActions}>
          <Button
            size="sm"
            variant="tonal"
            icon="play"
            aria-label={`Listen to ${label}`}
            onClick={() => (verse > 0 ? player.play({ book, chapter }, verse) : playAtMs({ book, chapter }, flag.positionMs ?? 0))}
          >
            Listen
          </Button>
          <Button size="sm" variant="ghost" icon="read" to={readPath({ book, chapter, ...(verse > 0 ? { verse } : {}) })} aria-label={`Read ${label}`}>
            Read
          </Button>
          <Button size="sm" variant="ghost" icon="check" aria-label={`Done with ${label}`} onClick={() => onDone(flag)}>
            Done
          </Button>
        </div>
      </Card>
    </li>
  );
}

/** The study queue: verses flagged while listening, newest first. */
export function FlagList() {
  const { docs } = useCollection('verseFlags');
  const writer = useWriter('verseFlags');
  const flags = [...docs].sort((a, b) => b.updated.getTime() - a.updated.getTime());
  if (flags.length === 0) return null;
  const done = (f: Doc<'verseFlags'>) => {
    void writer.remove(f.id).catch(() => undefined);
    toast('Removed from flagged verses', {
      action: { label: 'Undo', onClick: () => void writer.put({ ...(f.positionMs !== undefined ? { positionMs: f.positionMs } : {}) }, f.id).done.catch(() => undefined) },
    });
  };
  return (
    <section className={s.flags} aria-labelledby="flag-h" data-testid="flag-list">
      <h2 id="flag-h" className={s.h2}>
        Flagged verses <span className={s.count}>{flags.length}</span>
      </h2>
      <ul className={s.cards}>
        {flags.map((f) => (
          <FlagRow key={f.id} flag={f} onDone={done} />
        ))}
      </ul>
    </section>
  );
}
