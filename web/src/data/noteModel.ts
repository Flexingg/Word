/** Pure note helpers (no Firebase imports) so they can be unit tested. */

export type NoteKind = 'free' | 'verse' | 'chapter';

export const NOTE_KINDS: readonly NoteKind[] = ['free', 'verse', 'chapter'];
export const TITLE_MAX = 500;
export const BODY_MAX = 200_000;
export const TAGS_MAX = 50;

export interface Note {
  id: string;
  kind: NoteKind;
  title: string;
  bodyMd: string;
  tags: string[];
  anchorStart?: number;
  anchorEnd?: number;
  created: Date;
  updated: Date;
  deleted: boolean;
  /** True while the latest write has not been acknowledged by the server. */
  pending: boolean;
}

export interface NoteInput {
  kind?: NoteKind;
  title: string;
  bodyMd: string;
  tags?: string[];
  anchorStart?: number;
  anchorEnd?: number;
}

type TimestampLike = { toDate(): Date };

function isTimestampLike(v: unknown): v is TimestampLike {
  return typeof v === 'object' && v !== null && typeof (v as TimestampLike).toDate === 'function';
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
  for (const a of [input.anchorStart, input.anchorEnd]) {
    if (a !== undefined && !Number.isInteger(a)) errors.push('Anchors must be whole numbers.');
  }
  return errors;
}

/** Fields written on create (timestamps are added by the data layer). Omits undefined anchors. */
export function noteCreateFields(input: NoteInput) {
  const fields: {
    kind: NoteKind;
    title: string;
    bodyMd: string;
    tags: string[];
    anchorStart?: number;
    anchorEnd?: number;
  } = {
    kind: input.kind ?? 'free',
    title: input.title.trim(),
    bodyMd: input.bodyMd,
    tags: input.tags ?? [],
  };
  if (input.anchorStart !== undefined) fields.anchorStart = input.anchorStart;
  if (input.anchorEnd !== undefined) fields.anchorEnd = input.anchorEnd;
  return fields;
}

/**
 * Parses raw Firestore data into a Note. Returns null for malformed documents so one bad doc
 * cannot break the list. Pending server timestamps (null) fall back to `now`.
 */
export function parseNote(id: string, raw: Record<string, unknown>, pending = false, now = new Date()): Note | null {
  const kind = raw.kind;
  if (typeof kind !== 'string' || !NOTE_KINDS.includes(kind as NoteKind)) return null;
  if (typeof raw.title !== 'string' || typeof raw.bodyMd !== 'string') return null;
  const tags = Array.isArray(raw.tags) ? raw.tags.filter((t): t is string => typeof t === 'string') : [];
  const note: Note = {
    id,
    kind: kind as NoteKind,
    title: raw.title,
    bodyMd: raw.bodyMd,
    tags,
    created: isTimestampLike(raw.created) ? raw.created.toDate() : now,
    updated: isTimestampLike(raw.updated) ? raw.updated.toDate() : now,
    deleted: raw.deleted === true,
    pending,
  };
  if (Number.isInteger(raw.anchorStart)) note.anchorStart = raw.anchorStart as number;
  if (Number.isInteger(raw.anchorEnd)) note.anchorEnd = raw.anchorEnd as number;
  return note;
}

/** Newest first, hiding tombstones. */
export function visibleNotes(notes: readonly Note[]): Note[] {
  return notes.filter((n) => !n.deleted).sort((a, b) => b.updated.getTime() - a.updated.getTime());
}
