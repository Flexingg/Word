import { deflateRawSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import { buildVault, render } from '../notes/export';
import { zipFiles, crc32 } from '../notes/zip';
import { filesFromZip, importFiles } from './importFiles';
import { MemorySource } from './memorySource';
import { T0, TestCtx, note } from './testCtx';

/** A deflate-compressed zip with data descriptors' sizes in the central directory, like java.util.zip writes. */
function deflatedZip(files: Record<string, string>): Uint8Array {
  const enc = new TextEncoder();
  const chunks: Uint8Array[] = [];
  const central: Uint8Array[] = [];
  let off = 0;
  for (const [name, text] of Object.entries(files)) {
    const nm = enc.encode(name);
    const raw = enc.encode(text);
    const data = new Uint8Array(deflateRawSync(raw));
    const lh = new DataView(new ArrayBuffer(30));
    lh.setUint32(0, 0x04034b50, true);
    lh.setUint16(4, 20, true);
    lh.setUint16(8, 8, true);
    lh.setUint16(26, nm.length, true);
    chunks.push(new Uint8Array(lh.buffer), nm, data);
    const cd = new DataView(new ArrayBuffer(46));
    cd.setUint32(0, 0x02014b50, true);
    cd.setUint16(10, 8, true);
    cd.setUint32(16, crc32(raw), true);
    cd.setUint32(20, data.length, true);
    cd.setUint32(24, raw.length, true);
    cd.setUint16(28, nm.length, true);
    cd.setUint32(42, off, true);
    central.push(new Uint8Array(cd.buffer), nm);
    off += 30 + nm.length + data.length;
  }
  const size = central.reduce((n, c) => n + c.length, 0);
  const end = new DataView(new ArrayBuffer(22));
  end.setUint32(0, 0x06054b50, true);
  end.setUint16(8, Object.keys(files).length, true);
  end.setUint16(10, Object.keys(files).length, true);
  end.setUint32(12, size, true);
  end.setUint32(16, off, true);
  const all = [...chunks, ...central, new Uint8Array(end.buffer)];
  const out = new Uint8Array(all.reduce((n, c) => n + c.length, 0));
  let p = 0;
  for (const c of all) {
    out.set(c, p);
    p += c.length;
  }
  return out;
}

const A = 'a1111111-0000-4000-8000-000000000001';

describe('zip import', () => {
  it('reads stored and deflated zips, only note files', async () => {
    const stored = zipFiles({ 'Notes/2026/a.md': 'héllo', 'Notes/.obsidian/x.md': 'no', 'README.txt': 'no' });
    expect((await filesFromZip(stored)).map((f) => [f.path, f.text])).toEqual([['Word/Notes/2026/a.md', 'héllo']]);
    const deflated = deflatedZip({ 'Word/Notes/b.md': 'x'.repeat(5000) + ' ünï', 'Word/Bookmarks.md': 'b' });
    const files = await filesFromZip(deflated);
    expect(files.map((f) => f.path)).toEqual(['Word/Notes/b.md', 'Word/Bookmarks.md']);
    expect(files[0]!.text).toBe('x'.repeat(5000) + ' ünï');
  });
  it('rejects things that are not zips', async () => {
    await expect(filesFromZip(new Uint8Array([1, 2, 3, 4]))).rejects.toThrow('not a zip');
  });
});

describe('importFiles', () => {
  const fresh = () => new MemorySource(TestCtx, T0 + 600_000);

  it('restores an export into an empty account, keeping kind and anchors', async () => {
    const exported = buildVault(
      [note({ id: A }), note({ id: 'b', kind: 'chapter', title: '', anchorStart: 43011000, anchorEnd: 43012999, body: 'Two chapters' }), note({ id: 'c', kind: 'day', title: 'Journal', anchorStart: undefined, anchorEnd: undefined, day: '2026-11-09' })],
      [{ start: 43003016, end: 43003016, colorId: 'yellow' }],
      [{ verseId: 43003016, label: 'x' }],
      TestCtx,
    );
    const src = fresh();
    const files = await filesFromZip(zipFiles(exported));
    const r = await importFiles(files, src);
    expect(r).toMatchObject({ created: 3, updated: 0, unchanged: 0, errors: [] });
    const n = (id: string) => src.notes.get(id)!.note;
    expect(n(A)).toMatchObject({ kind: 'verse', title: 'Jesus wept', body: 'Shortest verse, deepest grief.', tags: ['grief', 'john'], anchorStart: 43011035, anchorEnd: 43011035, created: T0 });
    expect(n('b')).toMatchObject({ kind: 'chapter', anchorStart: 43011000, anchorEnd: 43012999 });
    expect(n('c')).toMatchObject({ kind: 'day', day: '2026-11-09' });
    // importing again changes nothing
    expect(await importFiles(files, src)).toMatchObject({ created: 0, updated: 0, unchanged: 3 });
  });

  it('updates a note only for a newer, different file', async () => {
    const src = fresh();
    src.add(note({ id: A, updated: T0 + 60_000 }));
    const file = (extra: string, updated: string) => ({ path: 'Notes/a.md', text: `---\nid: "${A}"\ntitle: "Jesus wept"\nupdated: ${updated}\ntags: []\n---\n\n${extra}\n` });
    expect(await importFiles([file('Older text', '2026-10-12T10:00:00Z')], src)).toMatchObject({ older: 1, updated: 0 });
    expect(await importFiles([file('Newer text', '2030-01-01T00:00:00Z')], src)).toMatchObject({ updated: 1 });
    expect(src.notes.get(A)!.note).toMatchObject({ body: 'Newer text', tags: [], kind: 'verse' });
  });

  it('hand-written files become free notes once', async () => {
    const src = fresh();
    const files = [{ path: 'Vault/ideas/seed.md', text: '# Seed\n\nGrow #things\n' }, { path: 'Vault/README.md', text: '---\ngenerator: Word\n---\n' }];
    expect(await importFiles(files, src)).toMatchObject({ created: 1 });
    expect([...src.notes.values()][0]!.note).toMatchObject({ kind: 'free', title: 'Seed', body: 'Grow #things', tags: ['things'] });
    expect(await importFiles(files, src)).toMatchObject({ created: 0, unchanged: 1 });
    expect(src.notes.size).toBe(1);
  });

  it('a note deleted in the app only returns for a newer file', async () => {
    const src = fresh();
    src.add(note({ id: A }));
    src.remove(A);
    const text = render(note({ id: A, body: 'Other', updated: T0 }), TestCtx);
    expect(await importFiles([{ path: 'Notes/a.md', text }], src)).toMatchObject({ older: 1 });
    expect(src.notes.get(A)!.deleted).toBe(true);
    const newer = render(note({ id: A, body: 'Other', updated: T0 + 9_999_999_999 }), TestCtx);
    expect(await importFiles([{ path: 'Notes/a.md', text: newer }], src)).toMatchObject({ updated: 1 });
    expect(src.notes.get(A)!.deleted).toBe(false);
  });
});
