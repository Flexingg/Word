import { describe, expect, it } from 'vitest';
import { applyRemote, editingLabel, editingNow, mapCursor, merge3, resolveSave } from './merge';

const base = 'Psalm 23\n\nThe Lord is my shepherd.\n\nQuestions:\n- ';

describe('merge3', () => {
  it('keeps both people\'s words when they edit different places', () => {
    const mine = base.replace('Questions:', 'Questions (mine):');
    const theirs = base.replace('shepherd.', 'shepherd; I shall not want.');
    const merged = merge3(base, mine, theirs);
    expect(merged).toContain('Questions (mine):');
    expect(merged).toContain('I shall not want.');
  });
  it('keeps both when both append at the end', () => {
    const merged = merge3('a\n', 'a\nme\n', 'a\nthey\n');
    expect(merged).toContain('me');
    expect(merged).toContain('they');
  });
  it('is the identity when nothing changed locally or remotely', () => {
    expect(merge3(base, base, 'remote')).toBe('remote');
    expect(merge3(base, 'local', base)).toBe('local');
    expect(merge3(base, 'same', 'same')).toBe('same');
  });
  it('never loses my insertion even when the surrounding text was rewritten', () => {
    const merged = merge3('hello world', 'hello brave world', 'completely different');
    expect(merged).toContain('brave');
  });
});

describe('resolveSave', () => {
  it('writes my text when nothing moved, merging otherwise, always rev + 1', () => {
    expect(resolveSave({ baseRev: 2, base: 'a', local: 'ab' }, { rev: 2, body: 'a' })).toEqual({ body: 'ab', rev: 3 });
    const r = resolveSave({ baseRev: 2, base: 'one two', local: 'one TWO' }, { rev: 5, body: 'ONE two' });
    expect(r.rev).toBe(6);
    expect(r.body).toBe('ONE TWO');
  });
});

describe('cursor mapping', () => {
  it('moves the cursor right when text is inserted before it', () => {
    expect(mapCursor('hello world', 'big hello world', 8)).toBe(12);
  });
  it('keeps the cursor when text is inserted after it', () => {
    expect(mapCursor('hello world', 'hello world!!!', 3)).toBe(3);
  });
  it('clamps to the new length', () => {
    expect(mapCursor('hello world', 'hi', 11)).toBeLessThanOrEqual(2);
  });
  it('applyRemote merges the snapshot into typing and carries the caret', () => {
    const state = { base: 'AAA\nBBB', baseRev: 1, text: 'AAA\nBBB typed', selStart: 13, selEnd: 13 };
    const next = applyRemote(state, { rev: 2, body: 'Zero\nAAA\nBBB' })!;
    expect(next.text).toBe('Zero\nAAA\nBBB typed');
    expect(next.baseRev).toBe(2);
    expect(next.base).toBe('Zero\nAAA\nBBB');
    expect(next.selStart).toBe(next.text.length);
    expect(applyRemote(state, { rev: 1, body: 'x' })).toBeNull();
  });
});

describe('presence', () => {
  const rows = [
    { uid: 'me', name: 'Me', editing: true, atMs: 1000 },
    { uid: 'a', name: 'Sarah', editing: true, atMs: 50_000 },
    { uid: 'b', name: 'Old', editing: true, atMs: 1000 },
    { uid: 'c', name: 'Idle', editing: false, atMs: 60_000 },
  ];
  it('ignores me, stale and non-editing rows', () => {
    expect(editingNow(rows, 'me', 70_000)).toEqual(['Sarah']);
    expect(editingNow(rows, 'me', 120_000)).toEqual([]);
  });
  it('words the label', () => {
    expect(editingLabel([])).toBe('');
    expect(editingLabel(['Sarah'])).toBe('Sarah is editing');
    expect(editingLabel(['A', 'B'])).toBe('A and B are editing');
    expect(editingLabel(['A', 'B', 'C'])).toBe('A and 2 others are editing');
  });
});
