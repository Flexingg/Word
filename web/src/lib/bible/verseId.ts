/**
 * Verse identifiers are plain integers encoded as BBCCCVVV (book, chapter, verse): John 3:16 = 43003016.
 * Chapter ids are BBCCC (book * 1000 + chapter), as in the `chapterProgress` collection and the audio manifest.
 * Mirrors Android `core/model/VerseId.kt`.
 */

/** Verse number meaning "to the end of this chapter": Genesis 1-9 is 1:0 .. 9:999 and still sorts with real verse ids. */
export const END_OF_CHAPTER = 999;

export type VerseId = number;
export type ChapterId = number;

export interface DecodedVerse {
  book: number;
  chapter: number;
  verse: number;
}

export function verseId(book: number, chapter: number, verse: number): VerseId {
  return book * 1_000_000 + chapter * 1_000 + verse;
}

export function decodeVerseId(id: VerseId): DecodedVerse {
  return { book: Math.floor(id / 1_000_000), chapter: Math.floor(id / 1_000) % 1_000, verse: id % 1_000 };
}

export function verseIdBook(id: VerseId): number {
  return Math.floor(id / 1_000_000);
}

export function verseIdChapter(id: VerseId): number {
  return Math.floor(id / 1_000) % 1_000;
}

export function verseIdVerse(id: VerseId): number {
  return id % 1_000;
}

export function chapterId(book: number, chapter: number): ChapterId {
  return book * 1_000 + chapter;
}

export function decodeChapterId(id: ChapterId): { book: number; chapter: number } {
  return { book: Math.floor(id / 1_000), chapter: id % 1_000 };
}

/** BBCCC of the chapter a verse id belongs to. */
export function chapterIdOf(id: VerseId): ChapterId {
  return Math.floor(id / 1_000);
}

/** True for the end-of-chapter marker used by whole-chapter ranges. */
export function isChapterEnd(id: VerseId): boolean {
  return id % 1_000 === END_OF_CHAPTER;
}

/** Verse 0 of a chapter: where chapter notes anchor. */
export function chapterAnchor(book: number, chapter: number): VerseId {
  return verseId(book, chapter, 0);
}

export function isChapterAnchor(id: VerseId): boolean {
  return id % 1_000 === 0;
}

export function isValidVerseId(id: unknown): id is VerseId {
  if (typeof id !== 'number' || !Number.isInteger(id) || id < 1_000_000) return false;
  const { book, chapter } = decodeVerseId(id);
  return book >= 1 && book <= 66 && chapter >= 0;
}
