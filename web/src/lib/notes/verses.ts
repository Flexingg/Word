/** Verse text lookups for notes and prayers, on top of the shared static content fetchers. */
import { books, decodeVerseId, verseId } from '../bible';
import { getChapter, plainText } from '../content';

/**
 * Verses with ids in start..end (inclusive), at most `limit`, canonical order. `start` verse 0 means "from verse 1",
 * and `end` 999 (or any id past the chapter) is clamped by the chapter's own verses. Spans several chapters.
 */
export async function versesInRange(start: number, end: number, limit: number): Promise<[number, string][]> {
  const s = decodeVerseId(start);
  const e = decodeVerseId(end);
  const out: [number, string][] = [];
  let book = s.book;
  let chapter = s.chapter;
  for (let guard = 0; guard < 200 && out.length < limit; guard++) {
    const lo = verseId(book, chapter, 0);
    if (lo > end) break;
    const ch = await getChapter(book, chapter).catch(() => undefined);
    if (!ch) break;
    for (const v of ch.verses) {
      if (v.id < start || v.id > end) continue;
      out.push([v.id, plainText(v.t)]);
      if (out.length >= limit) break;
    }
    if (book === e.book && chapter >= e.chapter) break;
    const next = books.nextChapter(book, chapter);
    if (!next) break;
    book = next.book;
    chapter = next.chapter;
  }
  return out;
}
