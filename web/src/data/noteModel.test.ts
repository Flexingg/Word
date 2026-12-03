import { describe, expect, it } from 'vitest';
import {
  BODY_MAX,
  TITLE_MAX,
  formatTags,
  noteCreateFields,
  parseNote,
  parseTags,
  validateNoteInput,
  visibleNotes,
} from './noteModel';

const ts = (ms: number) => ({ toDate: () => new Date(ms) });
const base = { kind: 'free', title: 't', bodyMd: 'b', tags: ['a'], created: ts(1), updated: ts(2), deleted: false };

describe('parseTags', () => {
  it('trims, dedupes and drops empties', () => {
    expect(parseTags(' a, b ,,a\nc ')).toEqual(['a', 'b', 'c']);
  });
  it('round-trips with formatTags', () => {
    expect(parseTags(formatTags(['x', 'y']))).toEqual(['x', 'y']);
  });
  it('caps at 50 tags', () => {
    expect(parseTags(Array.from({ length: 80 }, (_, i) => `t${i}`).join(','))).toHaveLength(50);
  });
});

describe('validateNoteInput', () => {
  it('accepts a normal note', () => {
    expect(validateNoteInput({ title: 'Hi', bodyMd: '' })).toEqual([]);
  });
  it('rejects empty notes', () => {
    expect(validateNoteInput({ title: ' ', bodyMd: ' ' })).toHaveLength(1);
  });
  it('enforces rule limits', () => {
    expect(validateNoteInput({ title: 'x'.repeat(TITLE_MAX + 1), bodyMd: '' })).toHaveLength(1);
    expect(validateNoteInput({ title: 'x', bodyMd: 'y'.repeat(BODY_MAX + 1) })).toHaveLength(1);
    expect(validateNoteInput({ title: 'x', bodyMd: '', tags: Array(51).fill('a') })).toHaveLength(1);
  });
  it('rejects bad kind and non-integer anchors', () => {
    expect(validateNoteInput({ title: 'x', bodyMd: '', kind: 'nope' as never })).toHaveLength(1);
    expect(validateNoteInput({ title: 'x', bodyMd: '', anchorStart: 1.5 })).toHaveLength(1);
  });
});

describe('noteCreateFields', () => {
  it('defaults kind and omits undefined anchors', () => {
    const f = noteCreateFields({ title: ' T ', bodyMd: 'b' });
    expect(f).toEqual({ kind: 'free', title: 'T', bodyMd: 'b', tags: [] });
    expect('anchorStart' in f).toBe(false);
  });
  it('keeps anchors when given', () => {
    expect(noteCreateFields({ kind: 'verse', title: 'v', bodyMd: '', anchorStart: 1, anchorEnd: 2 })).toMatchObject({
      anchorStart: 1,
      anchorEnd: 2,
    });
  });
});

describe('parseNote', () => {
  it('parses a valid doc', () => {
    const n = parseNote('id1', { ...base, anchorStart: 5 }, true)!;
    expect(n).toMatchObject({ id: 'id1', kind: 'free', title: 't', tags: ['a'], anchorStart: 5, pending: true, deleted: false });
    expect(n.updated.getTime()).toBe(2);
    expect(n.anchorEnd).toBeUndefined();
  });
  it('returns null for malformed docs', () => {
    expect(parseNote('x', { ...base, kind: 'bogus' })).toBeNull();
    expect(parseNote('x', { ...base, title: 5 })).toBeNull();
  });
  it('falls back to now for pending server timestamps', () => {
    const now = new Date(999);
    const n = parseNote('x', { ...base, updated: null, created: null }, true, now)!;
    expect(n.updated).toBe(now);
  });
});

describe('visibleNotes', () => {
  it('hides tombstones and sorts newest first', () => {
    const mk = (id: string, ms: number, deleted: boolean) => parseNote(id, { ...base, updated: ts(ms), deleted })!;
    expect(visibleNotes([mk('a', 1, false), mk('b', 3, false), mk('c', 5, true)]).map((n) => n.id)).toEqual(['b', 'a']);
  });
});
