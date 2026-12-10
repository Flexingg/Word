import { useEffect, useMemo, useState } from 'react';
import { useCollection, useUid, type Doc } from '../../data';
import { MAX_VERSES } from '../../lib/memory/refs';
import { isVerseCard, queueSize, startOfDay } from '../../lib/memory/deck';
import { newCardsStartedSince } from '../../lib/catechism/cards';
import { rangeLabel } from '../../lib/circles/extras';
import { versesInRange } from '../../lib/notes/verses';
import { toast } from '../../lib/stores';
import { memorizeVerse } from './ops';

/** A clock that ticks every minute so "due in 5m" and the Due filter keep up (Android's ticks flow). */
export function useNow(): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), 60_000);
    return () => clearInterval(t);
  }, []);
  return now;
}

/** Live verse cards (catechism cards left out), newest first. */
export function useVerseCards() {
  const c = useCollection('memoryCards');
  const docs = useMemo(() => c.docs.filter(isVerseCard).sort((a, b) => b.created.getTime() - a.created.getTime()), [c.docs]);
  return { ...c, docs };
}

const label = (start: number, end: number) => rangeLabel({ start, end });

/** `text` of a verse range, up to 40 verses, cached for the session. */
const texts = new Map<string, Promise<string>>();
export function verseText(start: number, end: number): Promise<string> {
  const k = `${start}-${end}`;
  let p = texts.get(k);
  if (!p) {
    p = versesInRange(start, end, MAX_VERSES).then((v) => v.map(([, t]) => t).join(' '));
    texts.set(k, p);
  }
  return p;
}

/** The text of every card, filled in as it loads. */
export function useVerseTexts(cards: readonly Doc<'memoryCards'>[]): ReadonlyMap<string, string> {
  const [byId, setById] = useState<ReadonlyMap<string, string>>(new Map());
  const key = cards.map((c) => `${c.id}:${c.verseStart}-${c.verseEnd}`).join('|');
  useEffect(() => {
    let live = true;
    void Promise.all(cards.map(async (c) => [c.id, await verseText(c.verseStart, c.verseEnd).catch(() => '')] as const)).then((all) => {
      if (live) setById(new Map(all));
    });
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);
  return byId;
}

/** How many cards a review sitting would hold right now (due plus the new cards still allowed today): the Today card. */
export function useMemoryDue(): number {
  const cards = useCollection('memoryCards');
  const reviews = useCollection('memoryReviews', { orderBy: ['reviewedAt', 'desc'], limit: 300 });
  const now = useNow();
  return useMemo(() => queueSize(cards.docs, now, newCardsStartedSince(reviews.docs, startOfDay(now))), [cards.docs, reviews.docs, now]);
}

/** "Memorize" for a selected verse range: adds a card and toasts like Android ("John 3:16 added to memory verses"). */
export function useMemorize(): (start: number, end: number) => void {
  const uid = useUid();
  const cards = useCollection('memoryCards');
  return (start, end) => {
    const a = Math.min(start, end);
    const b = Math.max(start, end);
    const added = memorizeVerse(uid, a, b, cards.docs);
    toast(`${label(a, b)} ${added ? 'added to' : 'is already in'} memory verses`, { kind: added ? 'success' : 'info' });
  };
}
