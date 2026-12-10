import { describe, expect, it } from 'vitest';
import { planOneWay, planTwoWay, type FileMark, type NoteSyncState, type RenderedRef, type SyncOp, type VaultFile } from './planner';
import { sha256 } from './sha256';

const none = new Map<string, string>();

describe('SyncPlanner (Android SyncPlannerTest)', () => {
  const rn = (id: string, path: string, hash: string): RenderedRef => ({ id, path, hash });
  const st = (id: string, deleted: boolean, exportPath: string | null, exportHash: string | null): NoteSyncState => ({ id, deleted, exportPath, exportHash });

  it('writes a new note', () => {
    expect(planOneWay([st('a', false, null, null)], [rn('a', 'Notes/2026/a--a.md', 'h1')], none, none)).toEqual([
      { type: 'WriteNote', noteId: 'a', path: 'Notes/2026/a--a.md', hash: 'h1' },
    ]);
  });
  it('skips an unchanged note', () => {
    expect(planOneWay([st('a', false, 'p.md', 'h1')], [rn('a', 'p.md', 'h1')], none, none)).toEqual([]);
  });
  it('rewrites changed content in place', () => {
    expect(planOneWay([st('a', false, 'p.md', 'h1')], [rn('a', 'p.md', 'h2')], none, none)).toEqual([{ type: 'WriteNote', noteId: 'a', path: 'p.md', hash: 'h2' }]);
  });
  it('moves a renamed note and writes only if the content changed', () => {
    expect(planOneWay([st('a', false, 'old.md', 'h1')], [rn('a', 'new.md', 'h1')], none, none)).toEqual([{ type: 'MoveNote', noteId: 'a', from: 'old.md', to: 'new.md' }]);
    expect(planOneWay([st('a', false, 'old.md', 'h1')], [rn('a', 'new.md', 'h2')], none, none)).toEqual([
      { type: 'MoveNote', noteId: 'a', from: 'old.md', to: 'new.md' },
      { type: 'WriteNote', noteId: 'a', path: 'new.md', hash: 'h2' },
    ]);
  });
  it('removes the file then the row of a deleted note', () => {
    expect(planOneWay([st('a', true, 'p.md', 'h'), st('b', true, null, null)], [], none, none)).toEqual([
      { type: 'DeleteNoteFile', noteId: 'a', path: 'p.md' },
      { type: 'PurgeRow', noteId: 'a' },
      { type: 'PurgeRow', noteId: 'b' },
    ]);
  });
  it('writes aggregates when changed and deletes them when gone', () => {
    const desired = new Map([['README.md', 'r'], ['Bookmarks.md', 'b']]);
    const prev = new Map([['README.md', sha256('r')], ['Bookmarks.md', 'stale'], ['Highlights/43 John.md', 'x']]);
    expect(planOneWay([], [], desired, prev)).toEqual([
      { type: 'DeleteAggregate', path: 'Highlights/43 John.md' },
      { type: 'WriteAggregate', path: 'Bookmarks.md', hash: sha256('b') },
    ]);
  });
  it('force rewrites everything; order is deletes, moves, writes, purges', () => {
    const ops = planOneWay(
      [st('a', false, 'p.md', 'h1'), st('b', false, 'old.md', 'h2'), st('c', true, 'c.md', 'h3')],
      [rn('a', 'p.md', 'h1'), rn('b', 'new.md', 'h2')],
      new Map([['README.md', 'r']]),
      new Map([['README.md', sha256('r')]]),
      true,
    );
    expect(ops).toEqual([
      { type: 'DeleteNoteFile', noteId: 'c', path: 'c.md' },
      { type: 'MoveNote', noteId: 'b', from: 'old.md', to: 'new.md' },
      { type: 'WriteNote', noteId: 'a', path: 'p.md', hash: 'h1' },
      { type: 'WriteNote', noteId: 'b', path: 'new.md', hash: 'h2' },
      { type: 'WriteAggregate', path: 'README.md', hash: sha256('r') },
      { type: 'PurgeRow', noteId: 'c' },
    ]);
  });
});

describe('TwoWayPlanner (Android TwoWayPlannerTest)', () => {
  const stamp = '2026-12-05 1432';
  const row = (id: string, o: { path?: string | null; hash?: string | null; deleted?: boolean } = {}): NoteSyncState => ({
    id,
    deleted: o.deleted ?? false,
    exportPath: o.path === undefined ? `Notes/2026/${id}.md` : o.path,
    exportHash: o.hash === undefined ? `h-${id}` : o.hash,
  });
  const rendered = (id: string, hash = `h-${id}`, path = `Notes/2026/${id}.md`): RenderedRef => ({ id, path, hash });
  const file = (id: string | null, o: { path?: string; hash?: string; same?: boolean } = {}): VaultFile => ({
    path: o.path ?? `Notes/2026/${id}.md`,
    id,
    hash: o.hash ?? `h-${id}`,
    matchesDb: o.same ?? false,
  });
  const plan = (rows: NoteSyncState[], desired: RenderedRef[], files: VaultFile[], marks: Record<string, FileMark> = {}): SyncOp[] =>
    planTwoWay(rows, desired, files, new Map(Object.entries(marks)), none, none, stamp);
  const A = 'Notes/2026/a.md';

  it('does nothing when nothing changed', () => {
    expect(plan([row('a')], [rendered('a')], [file('a')])).toEqual([]);
  });
  it('imports a file changed only', () => {
    expect(plan([row('a')], [rendered('a')], [file('a', { hash: 'edited' })])).toEqual([{ type: 'ImportNote', noteId: 'a', path: A, dbHash: 'h-a', restore: false }]);
  });
  it('a file changed but with the same content just acknowledges', () => {
    expect(plan([row('a')], [rendered('a')], [file('a', { hash: 'reformatted', same: true })])).toEqual([{ type: 'AcknowledgeNote', noteId: 'a', path: A, dbHash: 'h-a' }]);
  });
  it('exports when only the app changed', () => {
    expect(plan([row('a')], [rendered('a', 'new')], [file('a')])).toEqual([{ type: 'WriteNote', noteId: 'a', path: A, hash: 'new' }]);
  });
  it('both changed keeps the app version and a copy of the file', () => {
    expect(plan([row('a')], [rendered('a', 'new')], [file('a', { hash: 'edited' })])).toEqual([
      { type: 'ConflictCopy', noteId: 'a', path: A, copyPath: 'Notes/2026/a (conflict 2026-12-05 1432).md' },
      { type: 'WriteNote', noteId: 'a', path: A, hash: 'new' },
    ]);
  });
  it('both changed to the same content is no conflict', () => {
    expect(plan([row('a')], [rendered('a', 'new')], [file('a', { hash: 'edited', same: true })])).toEqual([{ type: 'AcknowledgeNote', noteId: 'a', path: A, dbHash: 'new' }]);
  });
  it('the mark hash is the base for the file', () => {
    const marks = { a: { path: A, hash: 'raw', size: 1, modified: 1 } };
    expect(plan([row('a')], [rendered('a')], [file('a', { hash: 'raw' })], marks)).toEqual([]);
    expect(plan([row('a')], [rendered('a')], [file('a', { hash: 'h-a' })], marks)).toHaveLength(1);
  });
  it('a new file without id creates a note', () => {
    expect(plan([], [], [file(null, { path: 'Notes/Ideas/idea.md', hash: 'x' })])).toEqual([{ type: 'CreateNote', path: 'Notes/Ideas/idea.md', noteId: null, rewriteId: true }]);
  });
  it('a file with an unknown id keeps its id', () => {
    expect(plan([], [], [file('zzz')])).toEqual([{ type: 'CreateNote', path: 'Notes/2026/zzz.md', noteId: 'zzz', rewriteId: false }]);
  });
  it('a copied file gets its own note', () => {
    expect(plan([row('a')], [rendered('a')], [file('a'), file('a', { path: 'Notes/2026/a copy.md' })])).toEqual([
      { type: 'CreateNote', path: 'Notes/2026/a copy.md', noteId: null, rewriteId: true },
    ]);
  });
  it('a file deleted while the app is unchanged deletes the note', () => {
    expect(plan([row('a'), row('b')], [rendered('a'), rendered('b')], [file('b')])).toEqual([{ type: 'SoftDeleteNote', noteId: 'a' }]);
  });
  it('every tracked file missing in a small vault deletes nothing', () => {
    // A Notes folder that vanished (moved, unmounted, mid-sync) lists as empty; that must not delete the notes.
    const ops = plan([row('a'), row('b')], [rendered('a'), rendered('b')], []);
    expect(ops.some((o) => o.type === 'SoftDeleteNote')).toBe(false);
    expect(ops.filter((o) => o.type === 'WriteNote')).toHaveLength(2);
  });
  it('a file deleted while the app changed is written again', () => {
    expect(plan([row('a')], [rendered('a', 'new')], [])).toEqual([{ type: 'WriteNote', noteId: 'a', path: A, hash: 'new' }]);
  });
  it('many missing files look like an unavailable folder', () => {
    const ids = [1, 2, 3, 4, 5, 6].map((i) => `n${i}`);
    const ops = plan(ids.map((i) => row(i)), ids.map((i) => rendered(i)), []);
    expect(ops.some((o) => o.type === 'SoftDeleteNote')).toBe(false);
    expect(ops.filter((o) => o.type === 'WriteNote')).toHaveLength(6);
  });
  it('a note deleted in the app removes the file', () => {
    expect(plan([row('a', { deleted: true })], [], [file('a')])).toEqual([{ type: 'DeleteNoteFile', noteId: 'a', path: A }, { type: 'PurgeRow', noteId: 'a' }]);
  });
  it('a deleted note whose file was edited is restored', () => {
    expect(plan([row('a', { deleted: true })], [], [file('a', { hash: 'edited' })])).toEqual([{ type: 'ImportNote', noteId: 'a', path: A, dbHash: null, restore: true }]);
  });
  it('a deleted note with no file just purges', () => {
    expect(plan([row('a', { deleted: true })], [], [])).toEqual([{ type: 'PurgeRow', noteId: 'a' }]);
  });
  it('a moved file is adopted, not recreated', () => {
    expect(plan([row('a')], [rendered('a')], [file('a', { path: 'Notes/Topics/grief.md' })])).toEqual([{ type: 'AdoptPath', noteId: 'a', path: 'Notes/Topics/grief.md' }]);
  });
  it('a moved file that also changed is imported from the new path', () => {
    expect(plan([row('a')], [rendered('a')], [file('a', { path: 'Notes/Topics/g.md', hash: 'edited' })])).toEqual([
      { type: 'AdoptPath', noteId: 'a', path: 'Notes/Topics/g.md' },
      { type: 'ImportNote', noteId: 'a', path: 'Notes/Topics/g.md', dbHash: 'h-a', restore: false },
    ]);
  });
  it('exporting a moved or pinned file keeps its path', () => {
    expect(plan([row('a')], [rendered('a', 'new')], [file('a', { path: 'Notes/Topics/g.md' })])).toEqual([
      { type: 'AdoptPath', noteId: 'a', path: 'Notes/Topics/g.md' },
      { type: 'WriteNote', noteId: 'a', path: 'Notes/Topics/g.md', hash: 'new' },
    ]);
    const pinnedMarks = { a: { path: 'Notes/Topics/g.md', hash: 'h-a', size: 1, modified: 1, pinned: true } };
    expect(plan([row('a', { path: 'Notes/Topics/g.md' })], [rendered('a', 'new')], [file('a', { path: 'Notes/Topics/g.md' })], pinnedMarks)).toEqual([
      { type: 'WriteNote', noteId: 'a', path: 'Notes/Topics/g.md', hash: 'new' },
    ]);
  });
  it('a renamed title moves an unpinned file', () => {
    expect(plan([row('a')], [rendered('a', 'new', 'Notes/2026/better.md')], [file('a')])).toEqual([
      { type: 'MoveNote', noteId: 'a', from: A, to: 'Notes/2026/better.md' },
      { type: 'WriteNote', noteId: 'a', path: 'Notes/2026/better.md', hash: 'new' },
    ]);
  });
  it('aggregates stay export only', () => {
    expect(planTwoWay([], [], [], new Map(), new Map([['Bookmarks.md', 'b']]), none, stamp)).toEqual([{ type: 'WriteAggregate', path: 'Bookmarks.md', hash: sha256('b') }]);
  });
  it('conflicts come first and purges last', () => {
    const ops = plan(
      [row('a'), row('b', { deleted: true }), row('c')],
      [rendered('a', 'new'), rendered('c')],
      [file('a', { hash: 'edited' }), file('b'), file('c', { hash: 'edited' })],
    );
    expect(ops[0]!.type).toBe('ConflictCopy');
    expect(ops[ops.length - 1]!.type).toBe('PurgeRow');
  });
});
