/** Pure note helpers (no Firebase imports) so they can be unit tested. */

import { codecs, parseMeta } from './codec';
import { NOTE_KINDS, type Doc, type NoteData, type NoteKind } from './schema';

export { NOTE_KINDS };
export type { NoteKind };
export const TITLE_MAX = 500;
export const BODY_MAX = 200_000;
export const TAGS_MAX = 50;

/** A note document (see `schema.ts`): data fields plus id/created/updated/deleted/pending. */
export type Note = Doc<'notes'>;

export interface NoteInput {
  kind?: NoteKind;
  title: string;
  bodyMd: string;
  tags?: string[];
  anchorStart?: number;
  anchorEnd?: number;
  bookId?: string;
  bookTitle?: string;
  bookSection?: number;
  bookStart?: number;
  bookEnd?: number;
  bookQuote?: string;
}

/** Splits "a, b  c" style input into unique, trimmed tags. */
export function parseTags(raw: string): string[] {
  const seen = new Set<string>();
  for (const part of raw.split(/[,\n]/)) {
    const t = part.trim();
    if (t) seen.add(t);
  }
  return [...seen].slice(0, TAGS_MAX);
}

export function formatTags(tags: readonly string[]): string {
  return tags.join(', ');
}

/** Returns a list of human readable problems; empty when the input is valid. */
export function validateNoteInput(input: NoteInput): string[] {
  const errors: string[] = [];
  if (input.title.length > TITLE_MAX) errors.push(`Title must be at most ${TITLE_MAX} characters.`);
  if (input.bodyMd.length > BODY_MAX) errors.push(`Body must be at most ${BODY_MAX} characters.`);
  if (!input.title.trim() && !input.bodyMd.trim()) errors.push('Add a title or some text.');
  if (input.kind !== undefined && !NOTE_KINDS.includes(input.kind)) errors.push('Unknown note kind.');
  if ((input.tags?.length ?? 0) > TAGS_MAX) errors.push(`At most ${TAGS_MAX} tags.`);
  for (const a of [input.anchorStart, input.anchorEnd, input.bookSection, input.bookStart, input.bookEnd]) {
    if (a !== undefined && !Number.isInteger(a)) errors.push('Anchors must be whole numbers.');
  }
  return errors;
}

/** Data fields written on create/replace (timestamps are added by the data layer). Undefined anchors are omitted. */
export function noteCreateFields(input: NoteInput): NoteData {
  const fields: NoteData = {
    kind: input.kind ?? 'free',
    title: input.title.trim(),
    bodyMd: input.bodyMd,
    tags: input.tags ?? [],
  };
  if (input.anchorStart !== undefined) fields.anchorStart = input.anchorStart;
  if (input.anchorEnd !== undefined) fields.anchorEnd = input.anchorEnd;
  if (input.bookId !== undefined) fields.bookId = input.bookId;
  if (input.bookTitle !== undefined) fields.bookTitle = input.bookTitle;
  if (input.bookSection !== undefined) fields.bookSection = input.bookSection;
  if (input.bookStart !== undefined) fields.bookStart = input.bookStart;
  if (input.bookEnd !== undefined) fields.bookEnd = input.bookEnd;
  if (input.bookQuote !== undefined) fields.bookQuote = input.bookQuote;
  return fields;
}

/**
 * Parses raw Firestore data into a Note. Returns null for malformed documents so one bad doc
 * cannot break the list. Pending server timestamps (null) fall back to `now`.
 */
export function parseNote(id: string, raw: Record<string, unknown>, pending = false, now = new Date()): Note | null {
  const data = codecs.notes.parse(raw);
  return data ? { ...data, ...parseMeta(id, raw, pending, now) } : null;
}

/** Newest first, hiding tombstones. */
export function visibleNotes(notes: readonly Note[]): Note[] {
  return notes.filter((n) => !n.deleted).sort((a, b) => b.updated.getTime() - a.updated.getTime());
}
