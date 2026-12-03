import { useEffect, useState } from 'react';
import { Button, Card } from '../../ui';
import { readPath } from '../../lib/bible';
import type { LocalDate } from '../../lib/habit/dates';
import { toast } from '../../lib/stores';
import { verseOfTheDay, verseShareText, type VerseOfTheDay } from '../../lib/today/verse';
import s from './today.module.css';

export function VerseCard({ date }: { date: LocalDate }) {
  const [verse, setVerse] = useState<VerseOfTheDay | null | undefined>(undefined);
  useEffect(() => {
    let live = true;
    setVerse(undefined);
    verseOfTheDay(date).then(
      (v) => live && setVerse(v),
      () => live && setVerse(null),
    );
    return () => {
      live = false;
    };
  }, [date]);

  async function share() {
    if (!verse) return;
    const text = verseShareText(verse);
    try {
      if (typeof navigator.share === 'function') await navigator.share({ text, title: verse.label });
      else {
        await navigator.clipboard.writeText(text);
        toast('Verse copied', { kind: 'success' });
      }
    } catch (e) {
      if (e instanceof DOMException && e.name === 'AbortError') return;
      toast('Could not share the verse', { kind: 'error' });
    }
  }

  return (
    <Card variant="outline" className={s.block} aria-label="Verse of the day" data-testid="verse-card">
      <h3 className={s.tileTitle}>Verse of the day</h3>
      {verse === undefined ? (
        <p className={s.muted}>Loading...</p>
      ) : verse === null ? (
        <p className={s.muted}>Today's verse is not available right now.</p>
      ) : (
        <>
          <p className={`${s.verse} scripture`}>{verse.text}</p>
          <p className={s.muted}>{verse.label}</p>
          <div className={s.row}>
            <Button variant="tonal" size="sm" icon="share" onClick={share}>
              Share
            </Button>
            <Button variant="ghost" size="sm" icon="read" to={readPath({ book: verse.book, chapter: verse.chapter, verse: verse.verse })}>
              Read in context
            </Button>
          </div>
        </>
      )}
    </Card>
  );
}
