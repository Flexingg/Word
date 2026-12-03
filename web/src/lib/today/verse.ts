/** Verse of the day: Android `VerseOfDayRepository.forDate` (curated list, pick by epoch day, skip unreadable entries). */
import { parseReference } from '../bible';
import { books } from '../bible';
import { getChapter, plainText } from '../content';
import { parseVerseList, verseOfDayIndex } from '../habit/verseOfDay';
import type { LocalDate } from '../habit/dates';
import { VERSE_OF_DAY_TEXT } from './verseList';

export const VERSE_REFS: string[] = parseVerseList(VERSE_OF_DAY_TEXT);

export interface VerseOfTheDay {
  date: LocalDate;
  label: string;
  text: string;
  book: number;
  chapter: number;
  verse: number;
}

/** "text" - Reference, for sharing (Android `shareText`). */
export const verseShareText = (v: Pick<VerseOfTheDay, 'text' | 'label'>): string => `“${v.text}”\n— ${v.label} (BSB)`;

/** `John 3:16-17` style label for a verse range of one chapter. */
export function verseLabel(book: number, chapter: number, start: number, end: number): string {
  const name = books.name(book);
  return end > start ? `${name} ${chapter}:${start}-${end}` : `${name} ${chapter}:${start}`;
}

export async function verseOfTheDay(date: LocalDate): Promise<VerseOfTheDay | null> {
  if (VERSE_REFS.length === 0) return null;
  const base = verseOfDayIndex(date, VERSE_REFS.length);
  for (let step = 0; step < 5; step++) {
    const text = VERSE_REFS[(base + step) % VERSE_REFS.length]!;
    const ref = parseReference(text);
    if (!ref) continue;
    try {
      const ch = await getChapter(ref.book, ref.chapter);
      const start = ref.verseStart ?? 1;
      const end = ref.verseEnd ?? ref.verseStart ?? 1;
      const verses = ch.verses.filter((v) => v.v >= start && v.v <= end);
      const body = verses.map((v) => plainText(v.t).trim()).join(' ').replace(/\s+/g, ' ').trim();
      if (!body) continue;
      return { date, label: verseLabel(ref.book, ref.chapter, start, end), text: body, book: ref.book, chapter: ref.chapter, verse: start };
    } catch {
      continue;
    }
  }
  return null;
}
