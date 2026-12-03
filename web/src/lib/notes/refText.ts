/** Human reference labels and Obsidian-style wikilinks for verse id ranges (port of Android `RefText`). */
import { books, decodeVerseId } from '../bible';

export type BookName = (book: number) => string;
const defaultName: BookName = (b) => books.name(b);

/**
 * "John 11", "John 11:35", "John 11:35-37", "John 11:50-12:3", "John 21:25 - Acts 1:3" or, for whole chapters,
 * "Genesis 1-9". Verse 0 means chapter; an end verse of 999 means "to the end of that chapter".
 */
export function label(start: number, end?: number, bookName: BookName = defaultName): string {
  const s = decodeVerseId(start);
  const e = decodeVerseId(end ?? start);
  const sName = bookName(s.book);
  const eValue = end ?? start;
  if (s.verse === 0) {
    if (eValue <= start || (e.book === s.book && e.chapter === s.chapter)) return `${sName} ${s.chapter}`;
    if (e.book === s.book) return `${sName} ${s.chapter}-${e.chapter}`;
    return `${sName} ${s.chapter} - ${bookName(e.book)} ${e.chapter}`;
  }
  if (eValue <= start) return `${sName} ${s.chapter}:${s.verse}`;
  if (e.book === s.book && e.chapter === s.chapter) return `${sName} ${s.chapter}:${s.verse}-${e.verse}`;
  if (e.book === s.book) return `${sName} ${s.chapter}:${s.verse}-${e.chapter}:${e.verse}`;
  return `${sName} ${s.chapter}:${s.verse} - ${bookName(e.book)} ${e.chapter}:${e.verse}`;
}

/** `[[John 11#35]]`, `[[John 11#35]]–[[John 11#37]]` for ranges, `[[John 11]]` for a chapter, `[[Genesis 1]]–[[Genesis 9]]`. */
export function wikilink(start: number, end?: number, bookName: BookName = defaultName): string {
  const s = decodeVerseId(start);
  const e = decodeVerseId(end ?? start);
  const eValue = end ?? start;
  if (s.verse === 0) {
    const first = `[[${bookName(s.book)} ${s.chapter}]]`;
    return eValue <= start || (e.book === s.book && e.chapter === s.chapter) ? first : `${first}–[[${bookName(e.book)} ${e.chapter}]]`;
  }
  const first = single(start, bookName);
  return eValue <= start ? first : `${first}–${single(eValue, bookName)}`;
}

export function single(id: number, bookName: BookName = defaultName): string {
  const v = decodeVerseId(id);
  return v.verse === 0 ? `[[${bookName(v.book)} ${v.chapter}]]` : `[[${bookName(v.book)} ${v.chapter}#${v.verse}]]`;
}

/** Verse text for a quote: one verse plain, several as "[35] text [36] text" ("[11:50]" across chapters). */
export function quoteText(verses: readonly (readonly [number, string])[], truncated = false): string {
  if (verses.length === 0) return '';
  let body: string;
  if (verses.length === 1) body = verses[0]![1].trim();
  else {
    const multi = new Set(verses.map(([id]) => decodeVerseId(id).chapter)).size > 1;
    body = verses
      .map(([id, text]) => {
        const v = decodeVerseId(id);
        return `[${multi ? `${v.chapter}:${v.verse}` : v.verse}] ${text.trim()}`;
      })
      .join(' ');
  }
  return truncated ? `${body} …` : body;
}
