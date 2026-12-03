import { useEffect, useMemo, useState } from 'react';
import { formatClock } from '../../lib/audio/format';
import { planDayNumber, referencesToQueue } from '../../lib/audio/plan';
import { restOfBook } from '../../lib/audio/queue';
import { loadResume } from '../../lib/audio/resume';
import { books, formatPassage } from '../../lib/bible';
import { getPlan } from '../../lib/content';
import type { PlanContent } from '../../lib/contentTypes';
import { player, usePlayer, type QueueItem } from '../../lib/stores';
import { useCollection } from '../../data';
import { Button, Card, Chip, Segmented } from '../../ui';
import { useHasAudio } from './hooks';
import s from './audio.module.css';

function useTodaysPlan(): { plan: PlanContent; day: number; queue: QueueItem[] } | null {
  const { docs } = useCollection('plans');
  const day = useMemo(() => {
    const now = new Date();
    // The first subscribed plan whose today's reading is not done yet (or any started plan).
    for (const d of docs) {
      const n = planDayNumber(d.startDate, now);
      if (n >= 1 && !d.progress[String(n)]) return { id: d.id, day: n };
    }
    const first = docs.find((d) => planDayNumber(d.startDate, now) >= 1);
    return first ? { id: first.id, day: planDayNumber(first.startDate, now) } : null;
  }, [docs]);
  const [plan, setPlan] = useState<PlanContent | null>(null);
  useEffect(() => {
    let live = true;
    setPlan(null);
    if (day) getPlan(day.id).then((p) => live && setPlan(p)).catch(() => undefined);
    return () => {
      live = false;
    };
  }, [day?.id]);
  if (!day || !plan) return null;
  const reading = plan.readings.find((r) => r.day === day.day);
  if (!reading) return null;
  const queue = referencesToQueue(reading.sections.map((x) => x.reference), (b) => books.chapterCount(b));
  return queue.length > 0 ? { plan, day: day.day, queue } : null;
}

/** Idle view of /listen: continue, today's plan, and a book/chapter picker. */
export function Chooser({ onStarted }: { onStarted: () => void }) {
  const error = usePlayer((p) => p.error);
  const hasAudio = useHasAudio();
  const resume = loadResume();
  const todays = useTodaysPlan();
  const [book, setBook] = useState(resume?.book ?? 43);
  const [throughBook, setThroughBook] = useState(false);
  const [testament, setTestament] = useState<'OT' | 'NT'>(books.get(book)?.testament ?? 'NT');
  const list = books.books.filter((b) => b.testament === testament);
  const info = books.get(book);
  const missing = info ? Array.from({ length: info.chapters }, (_, i) => i + 1).filter((c) => !hasAudio({ book, chapter: c })) : [];

  const playChapter = (chapter: number) => {
    const rest = throughBook ? restOfBook({ book, chapter }, books.books.map((b) => b.chapters), hasAudio) : [];
    if (throughBook) player.setQueue(rest);
    player.play({ book, chapter });
    onStarted();
  };

  return (
    <div className={s.chooser}>
      {error && (
        <p className={s.error} role="alert">
          {error}
        </p>
      )}

      {resume && (
        <Card variant="tonal" padding="lg" className={s.resume}>
          <span className={s.eyebrow}>Continue listening</span>
          <h2 className={s.h2big}>{formatPassage(books.name(resume.book), resume.chapter)}</h2>
          <p className={s.muted}>{resume.positionMs > 0 ? `Pick up at ${formatClock(resume.positionMs)}` : 'From the beginning'}</p>
          <Button
            icon="play"
            onClick={() => {
              player.resume();
              onStarted();
            }}
          >
            Continue
          </Button>
        </Card>
      )}

      {todays && (
        <Card variant="gold" padding="lg" className={s.resume}>
          <span className={s.eyebrow}>
            {todays.plan.name} &middot; Day {todays.day}
          </span>
          <h2 className={s.h2big}>{todays.queue.map((q) => formatPassage(books.name(q.book), q.chapter)).slice(0, 3).join(', ')}{todays.queue.length > 3 ? '…' : ''}</h2>
          <Button
            icon="play"
            onClick={() => {
              const [first, ...rest] = todays.queue;
              if (!first) return;
              player.setQueue(rest);
              player.play(first, first.fromVerse);
              onStarted();
            }}
          >
            Listen to today&apos;s plan
          </Button>
        </Card>
      )}

      <section aria-labelledby="pick-h">
        <h2 id="pick-h" className={s.h2}>
          Choose a chapter
        </h2>
        <Segmented
          label="Testament"
          value={testament}
          onChange={(t) => {
            setTestament(t);
            const first = books.books.find((b) => b.testament === t);
            if (first) setBook(first.id);
          }}
          options={[
            { value: 'OT', label: 'Old Testament' },
            { value: 'NT', label: 'New Testament' },
          ]}
          fullWidth
        />
        <label className={`${s.field} ${s.bookField}`}>
          <span>Book</span>
          <select value={book} onChange={(e) => setBook(Number(e.target.value))} aria-label="Book">
            {list.map((b) => (
              <option key={b.id} value={b.id}>
                {b.name}
              </option>
            ))}
          </select>
        </label>
        <div className={s.chapterGrid} role="group" aria-label={`${info?.name ?? ''} chapters`}>
          {info &&
            Array.from({ length: info.chapters }, (_, i) => i + 1).map((c) => {
              const none = missing.includes(c);
              return (
                <button key={c} type="button" className={s.chapterBtn} disabled={none} onClick={() => playChapter(c)} aria-label={`${info.name} ${c}${none ? ', no audio yet' : ''}`}>
                  {c}
                </button>
              );
            })}
        </div>
        {missing.length > 0 && <p className={s.muted}>No audio yet for {info?.name}. We&apos;ll skip it when playing on.</p>}
        <Chip icon="check" selected={throughBook} onClick={() => setThroughBook((v) => !v)}>
          Play through the rest of the book
        </Chip>
      </section>
    </div>
  );
}
