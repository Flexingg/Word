import { beforeEach, describe, expect, it } from 'vitest';
import { render } from '../notes/export';
import { MemoryVaultFs } from './fs';
import { MemorySource } from './memorySource';
import { parse } from './importer';
import { sha256 } from './sha256';
import { runSync, summary, type NoteTrack, type SyncResult } from './syncer';
import { T0, TestCtx, note } from './testCtx';

const A = 'a1111111-0000-4000-8000-000000000001';
const B = 'b2222222-0000-4000-8000-000000000002';
const A_PATH = 'Notes/2026/jesus-wept--a1111111.md';
const B_PATH = 'Notes/2026/second-note--b2222222.md';
const NOW = new Date(2026, 11, 5, 14, 32);

let fs: MemoryVaultFs;
let src: MemorySource;
let tracks: Map<string, NoteTrack>;
let aggregates: Map<string, string>;

const sync = (o: { twoWay?: boolean; force?: boolean } = {}): Promise<SyncResult> =>
  runSync({ fs, source: src, tracks, aggregates, twoWay: o.twoWay ?? true, force: o.force ?? false, now: NOW });

beforeEach(() => {
  fs = new MemoryVaultFs();
  src = new MemorySource(TestCtx, T0 + 600_000);
  tracks = new Map();
  aggregates = new Map();
  src.add(note({ id: A }));
  src.add(note({ id: B, title: 'Second note', kind: 'free', anchorStart: undefined, anchorEnd: undefined, body: 'Other body', tags: [] }));
});

describe('vault sync (two-way)', () => {
  it('exports notes and aggregates on the first run, then is up to date', async () => {
    const r = await sync();
    expect(r.errors).toEqual([]);
    expect(r.written).toBe(3); // two notes + README
    expect(fs.text(A_PATH)).toBe(render(src.live().find((n) => n.id === A)!, TestCtx));
    expect(fs.text('README.md')).toContain('kept in sync with the Word Bible app in both directions');
    expect(tracks.get(A)?.exportPath).toBe(A_PATH);
    expect(summary(r)).toBe('Synced: 0 imported, 3 exported');

    const again = await sync();
    expect(again).toMatchObject({ written: 0, moved: 0, deleted: 0, imported: 0, conflicts: 0, errors: [] });
    expect(summary(again)).toBe('Up to date');
  });

  it('imports a file edited in the folder', async () => {
    await sync();
    const edited = fs.text(A_PATH)!.replace('Shortest verse, deepest grief.', 'Edited in Obsidian #fresh');
    fs.put(A_PATH, edited);
    const r = await sync();
    expect(r.errors).toEqual([]);
    expect(r.imported).toBe(1);
    const n = src.live().find((x) => x.id === A)!;
    expect(n.body).toBe('Edited in Obsidian #fresh');
    expect(n.tags).toEqual(['grief', 'john', 'fresh']);
    expect(n.kind).toBe('verse'); // an existing note keeps its kind and anchor
    expect(n.anchorStart).toBe(43011035);
    // the app did not echo the import back as a change
    const again = await sync();
    expect(again).toMatchObject({ written: 0, imported: 0, conflicts: 0 });
  });

  it('writes app edits to the file (and renames it after a new title)', async () => {
    await sync();
    src.edit(A, { body: 'App edit' });
    expect((await sync()).written).toBe(1);
    expect(fs.text(A_PATH)).toContain('App edit');
    src.edit(B, { title: 'Renamed note' });
    const r = await sync();
    expect(r.moved).toBe(1);
    expect(fs.files.has(B_PATH)).toBe(false);
    expect(fs.text('Notes/2026/renamed-note--b2222222.md')).toContain('title: "Renamed note"');
  });

  it('keeps the app version and a conflict copy when both sides changed', async () => {
    await sync();
    fs.put(A_PATH, fs.text(A_PATH)!.replace('Shortest verse, deepest grief.', 'File edit'));
    src.edit(A, { body: 'App edit' });
    const r = await sync();
    expect(r.errors).toEqual([]);
    expect(r.conflicts).toBe(1);
    const copy = 'Notes/2026/jesus-wept--a1111111 (conflict 2026-12-05 1432).md';
    expect(fs.text(copy)).toContain('File edit');
    expect(fs.text(A_PATH)).toContain('App edit');
    expect(src.live().find((n) => n.id === A)!.body).toBe('App edit');
    expect(summary(r)).toBe('Synced: 0 imported, 1 exported, 1 conflict(s) kept as copies');
    // the copy is never read as a note
    expect(await sync()).toMatchObject({ written: 0, imported: 0, conflicts: 0 });
    expect(src.live()).toHaveLength(2);
  });

  it('deleting the file deletes the note; deleting the note deletes the file', async () => {
    await sync();
    await fs.delete(A_PATH);
    const r = await sync();
    expect(r.imported).toBe(1);
    expect(src.notes.get(A)!.deleted).toBe(true);
    await sync(); // like Android, the tracking row of a deleted note is purged by the next run
    expect(tracks.has(A)).toBe(false);

    src.remove(B);
    const r2 = await sync();
    expect(r2.deleted).toBe(1);
    expect(fs.files.has(B_PATH)).toBe(false);
    expect(tracks.has(B)).toBe(false);
  });

  it('a deleted note whose file was edited comes back', async () => {
    await sync();
    src.remove(A);
    fs.put(A_PATH, fs.text(A_PATH)!.replace('Shortest verse, deepest grief.', 'Rescued'));
    const r = await sync();
    expect(r.imported).toBe(1);
    expect(src.notes.get(A)!.deleted).toBe(false);
    expect(src.live().find((n) => n.id === A)!.body).toBe('Rescued');
  });

  it('an unavailable folder rewrites files instead of deleting notes', async () => {
    await sync();
    fs.files.clear(); // folder emptied / unmounted
    const r = await sync();
    expect(r.errors).toEqual([]);
    expect(src.notes.get(A)!.deleted).toBe(false);
    expect(src.notes.get(B)!.deleted).toBe(false);
    expect(fs.files.has(A_PATH)).toBe(true);
    expect(fs.files.has(B_PATH)).toBe(true);
  });

  it('a new file becomes a note and gets its id written into the file', async () => {
    await sync();
    fs.put('Notes/Ideas/seed.md', '# Seed idea\n\nPlant #garden things\n');
    const r = await sync();
    expect(r.errors).toEqual([]);
    expect(r.imported).toBe(1);
    const n = src.live().find((x) => x.id === 'new-1')!;
    expect(n).toMatchObject({ kind: 'free', title: 'Seed idea', body: 'Plant #garden things', tags: ['garden'] });
    expect(parse(fs.text('Notes/Ideas/seed.md')!).id).toBe('new-1');
    expect(tracks.get('new-1')?.mark?.pinned).toBe(true);
    expect(await sync()).toMatchObject({ written: 0, moved: 0, imported: 0, conflicts: 0 });
    // the file stays where the user put it, even after an app edit
    src.edit('new-1', { body: 'Changed in app' });
    await sync();
    expect(fs.text('Notes/Ideas/seed.md')).toContain('Changed in app');
  });

  it('a file without a title falls back to its name', async () => {
    fs.put('Notes/my-thought--1f0c2a9e.md', 'just words');
    await sync();
    expect(src.live().find((x) => x.id === 'new-1')!.title).toBe('my-thought');
  });

  it('a copied file becomes its own note', async () => {
    await sync();
    fs.put('Notes/2026/copy of jesus.md', fs.text(A_PATH)!);
    const r = await sync();
    expect(r.imported).toBe(1);
    expect(src.live()).toHaveLength(3);
    expect(parse(fs.text('Notes/2026/copy of jesus.md')!).id).toBe('new-1');
  });

  it('a moved file is adopted and kept in place', async () => {
    await sync();
    const text = fs.text(A_PATH)!;
    await fs.delete(A_PATH);
    fs.put('Notes/Topics/grief.md', text);
    const r = await sync();
    expect(r.errors).toEqual([]);
    expect(tracks.get(A)?.exportPath).toBe('Notes/Topics/grief.md');
    expect(src.notes.get(A)!.deleted).toBe(false);
    src.edit(A, { body: 'Edited after the move' });
    await sync();
    expect(fs.text('Notes/Topics/grief.md')).toContain('Edited after the move');
    expect(fs.files.has(A_PATH)).toBe(false);
  });

  it('ignores dot folders, temp files, conflict copies and aggregates', async () => {
    fs.put('Notes/.obsidian/x.md', 'config');
    fs.put('Notes/a.md.tmp', 'tmp');
    fs.put('Notes/a (conflict 2026-01-01 1010).md', 'copy');
    fs.put('Notes/agg.md', '---\ngenerator: Word\ntype: bookmarks\n---\n');
    await sync();
    expect(src.live()).toHaveLength(2);
  });

  it('never overwrites a foreign file at a note path or aggregate path', async () => {
    fs.put(A_PATH, 'someone elses file without our id');
    fs.put('README.md', 'my own readme');
    const r = await sync();
    expect(r.errors.some((e) => e.startsWith(`${A_PATH}: `) || e.startsWith('README.md: '))).toBe(true);
    expect(fs.text('README.md')).toBe('my own readme');
    expect(r.errors.some((e) => e.includes('was not written by Word'))).toBe(true);
  });

  it('highlights and bookmarks are export only and removed when gone', async () => {
    src.highlights = [{ start: 43003016, end: 43003016, colorId: 'yellow' }];
    src.bookmarks = [{ verseId: 43003016, label: 'x' }];
    await sync();
    expect(fs.files.has('Highlights/43 John.md')).toBe(true);
    expect(fs.files.has('Bookmarks.md')).toBe(true);
    src.bookmarks = [];
    const r = await sync();
    expect(r.deleted).toBe(1);
    expect(fs.files.has('Bookmarks.md')).toBe(false);
  });

  it('a note that changed in the app during an import is left for the next sync', async () => {
    await sync();
    fs.put(A_PATH, fs.text(A_PATH)!.replace('Shortest verse, deepest grief.', 'File edit'));
    const original = src.get.bind(src);
    src.get = async (id) => {
      src.edit(A, { body: 'raced' });
      src.get = original;
      return original(id);
    };
    const r = await sync();
    expect(r.errors[0]).toContain('changed in the app meanwhile');
    expect(src.live().find((n) => n.id === A)!.body).toBe('raced');
    // next run: both changed, so a conflict copy keeps the file's edit
    const r2 = await sync();
    expect(r2.conflicts).toBe(1);
  });
});

describe('vault sync (one-way)', () => {
  it('writes files with the one-way README and never reads edits back', async () => {
    await sync({ twoWay: false });
    expect(fs.text('README.md')).toContain('one-way export');
    fs.put(A_PATH, 'edited');
    fs.put('Notes/x.md', 'new');
    const r = await sync({ twoWay: false });
    expect(r.imported).toBe(0);
    expect(src.live()).toHaveLength(2);
    // force rewrites even unchanged notes
    const f = await sync({ twoWay: false, force: true });
    expect(f.written).toBeGreaterThanOrEqual(2);
    expect(fs.text(A_PATH)).toContain('Jesus wept');
  });

  it('hashes aggregates by content', async () => {
    await sync({ twoWay: false });
    expect(aggregates.get('README.md')).toBe(sha256(fs.text('README.md')!));
  });
});
