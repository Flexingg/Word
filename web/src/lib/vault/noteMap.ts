/** Maps a parsed vault file to the fields of a new note (Firestore note data), recovering what the file says. */
import { END_OF_CHAPTER, parseReference, refRange, verseId } from '../bible';
import { BODY_MAX, TAGS_MAX, TITLE_MAX } from '../../data/noteModel';
import type { NoteData } from '../../data/schema';
import type { ImportedNote } from './importer';

/**
 * Android's `importNote` creates a plain free note for a file it does not know. Files this app exported say more (kind,
 * `refs:`, day, plan, book anchor), so a new note takes those too: a verse note stays a verse note when you restore from a
 * zip or folder. An existing note is never re-typed (only title, body and tags are saved into it).
 */
export function newNoteData(args: { title: string; body: string; tags: string[]; parsed: ImportedNote }): NoteData {
  const { parsed: p } = args;
  const data: NoteData = { kind: 'free', title: args.title.slice(0, TITLE_MAX), bodyMd: args.body, tags: args.tags.slice(0, TAGS_MAX) };
  if (p.kind === 'verse' || p.kind === 'chapter') {
    const ref = (p.extra['refs'] ?? []).map((r) => parseReference(r)).find((r) => r !== undefined);
    if (ref) {
      if (p.kind === 'verse' && ref.verseStart !== undefined) {
        const range = refRange(ref);
        data.kind = 'verse';
        data.anchorStart = range.start;
        data.anchorEnd = range.end;
      } else if (p.kind === 'chapter' && ref.verseStart === undefined) {
        data.kind = 'chapter';
        data.anchorStart = verseId(ref.book, ref.chapter, 0);
        data.anchorEnd = ref.endChapter && ref.endChapter > ref.chapter ? verseId(ref.book, ref.endChapter, END_OF_CHAPTER) : data.anchorStart;
      }
    }
  } else if ((p.kind === 'day' || p.kind === 'plan') && p.day) {
    data.kind = p.kind === 'plan' && p.planId && p.planDay !== undefined ? 'plan' : 'day';
    data.day = p.day;
    if (data.kind === 'plan') {
      data.planId = p.planId!;
      data.planDay = p.planDay!;
    }
  } else if (p.kind === 'book' && p.bookId) {
    data.kind = 'book';
    data.bookId = p.bookId;
    if (p.bookTitle !== undefined) data.bookTitle = p.bookTitle;
    if (p.bookSection !== undefined) data.bookSection = p.bookSection;
    if (p.bookStart !== undefined) data.bookStart = p.bookStart;
    if (p.bookEnd !== undefined) data.bookEnd = p.bookEnd;
    if (p.bookQuote !== undefined) data.bookQuote = p.bookQuote.slice(0, 1000);
  }
  return data;
}

/** A file whose note would be rejected by the Firestore rules (too long), with the reason; undefined when it fits. */
export function tooBig(args: { body: string }): string | undefined {
  return args.body.length > BODY_MAX ? `note is longer than ${BODY_MAX.toLocaleString()} characters` : undefined;
}
