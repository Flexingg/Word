import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { expect, test, type Page } from '@playwright/test';
import { zipFiles } from '../src/lib/notes/zip';
import { adminList, signIn, uniqueName } from './helpers';

test.use({ viewport: { width: 1280, height: 900 } });

const bodyOf = (d: any): string => d.fields?.bodyMd?.stringValue ?? '';
const titleOf = (d: any): string => d.fields?.title?.stringValue ?? '';

/** Playwright cannot drive the native directory picker: hand the app an OPFS directory instead (same handle interface). */
async function mockPicker(page: Page, dir: string, opts: { gatedPermission?: boolean } = {}) {
  await page.addInitScript(
    ({ dir, gated }) => {
      (window as any).showDirectoryPicker = async () => (await navigator.storage.getDirectory()).getDirectoryHandle(dir, { create: true });
      if (gated) {
        // A reloaded page must ask again (needs a user gesture), like a real folder handle.
        const key = 'vault-e2e-granted';
        (FileSystemHandle.prototype as any).queryPermission = async () => (sessionStorage.getItem(key) ? 'granted' : 'prompt');
        (FileSystemHandle.prototype as any).requestPermission = async () => {
          sessionStorage.setItem(key, '1');
          return 'granted';
        };
      }
    },
    { dir, gated: !!opts.gatedPermission },
  );
}

async function readFolder(page: Page, dir: string): Promise<Record<string, string>> {
  return page.evaluate(async (dir) => {
    const out: Record<string, string> = {};
    const root = await navigator.storage.getDirectory();
    let top: FileSystemDirectoryHandle;
    try {
      top = await root.getDirectoryHandle(dir);
    } catch {
      return out;
    }
    const walk = async (h: any, p: string): Promise<void> => {
      for await (const [name, e] of h.entries()) {
        if (e.kind === 'directory') await walk(e, `${p}${name}/`);
        else out[`${p}${name}`] = await (await e.getFile()).text();
      }
    };
    await walk(top, '');
    return out;
  }, dir);
}

async function writeFile(page: Page, dir: string, path: string, text: string) {
  await page.evaluate(
    async ({ dir, path, text }) => {
      let h: FileSystemDirectoryHandle = await (await navigator.storage.getDirectory()).getDirectoryHandle(dir, { create: true });
      const parts = path.split('/');
      for (const p of parts.slice(0, -1)) h = await h.getDirectoryHandle(p, { create: true });
      const w = await (await h.getFileHandle(parts[parts.length - 1]!, { create: true })).createWritable();
      await w.write(text);
      await w.close();
    },
    { dir, path, text },
  );
}

async function deleteFile(page: Page, dir: string, path: string) {
  await page.evaluate(
    async ({ dir, path }) => {
      let h: FileSystemDirectoryHandle = await (await navigator.storage.getDirectory()).getDirectoryHandle(dir);
      const parts = path.split('/');
      for (const p of parts.slice(0, -1)) h = await h.getDirectoryHandle(p);
      await h.removeEntry(parts[parts.length - 1]!);
    },
    { dir, path },
  );
}

async function newNote(page: Page, title: string, body: string) {
  await page.goto('/notes/new');
  await page.getByLabel('Title').fill(title);
  await page.getByLabel('Note body (Markdown)').fill(body);
}

const noteFile = (files: Record<string, string>, needle: string) => Object.keys(files).find((p) => p.startsWith('Word/Notes/') && files[p]!.includes(needle));

test('two-way folder sync: export, edit in folder, conflict copy, delete, new file', async ({ page }) => {
  const dir = `vault-${Date.now()}`;
  await mockPicker(page, dir);
  const { uid } = await signIn(page, uniqueName('Vault Sync'));
  const path = `users/${uid}/apps/word/notes`;

  await newNote(page, 'Vault note', 'First body #sync');
  await expect.poll(async () => (await adminList(path)).map(bodyOf)).toEqual(['First body #sync']);

  await page.goto('/settings');
  await expect(page.getByRole('heading', { name: 'Notes folder' })).toBeVisible();
  await page.getByRole('button', { name: 'Choose sync folder' }).click();
  await expect(page.getByTestId('vault-folder')).toHaveText(dir);
  await expect(page.getByTestId('vault-status')).toContainText('Synced');

  // the note and the aggregates are in the folder, in Android's layout
  let files = await readFolder(page, dir);
  const noteName = noteFile(files, 'First body #sync');
  expect(noteName).toMatch(/^Word\/Notes\/\d{4}\/vault-note--[0-9a-f]{8}\.md$/);
  expect(files[noteName!]).toMatch(/^---\nid: "[0-9a-f-]{36}"\nkind: free\ntitle: "Vault note"\ncreated: \S+Z\nupdated: \S+Z\ntags: \[\]\nrefs: \[\]\n---\n\n# Vault note\n\nFirst body #sync\n$/);
  expect(files['Word/README.md']).toContain('kept in sync with the Word Bible app in both directions');
  const rel = noteName!.slice('Word/'.length);

  // 1. an edit made in the folder is imported (through the data layer, so it reaches Firestore)
  await writeFile(page, dir, noteName!, files[noteName!]!.replace('First body #sync', 'Edited in Obsidian #sync #fresh'));
  await page.getByRole('button', { name: 'Sync now' }).click();
  await expect.poll(async () => (await adminList(path)).map(bodyOf)).toEqual(['Edited in Obsidian #sync #fresh']);
  const doc = (await adminList(path))[0];
  // Firestore rules reject extra note fields: tracking must stay in IndexedDB
  expect(Object.keys(doc.fields).sort()).toEqual(['bodyMd', 'created', 'deleted', 'kind', 'tags', 'title', 'updated']);
  expect(doc.fields.tags.arrayValue.values.map((v: any) => v.stringValue)).toEqual(['sync', 'fresh']);
  await expect(page.getByTestId('vault-counts')).toContainText(/Errors 0/);

  // 2. both sides changed: the app version wins, the file's version is kept as a conflict copy
  files = await readFolder(page, dir);
  await newNoteEdit(page, uid, path, 'APP SIDE');
  await writeFile(page, dir, noteName!, files[noteName!]!.replace('Edited in Obsidian #sync #fresh', 'FILE SIDE'));
  // opening the app reconciles (as does focus, a timer and any change): both sides changed
  await page.goto('/settings');
  await expect(page.getByTestId('vault-counts')).toContainText('Conflicts 1');
  files = await readFolder(page, dir);
  const copy = Object.keys(files).find((p) => / \(conflict \d{4}-\d{2}-\d{2} \d{4}\)\.md$/.test(p));
  expect(copy, `files: ${Object.keys(files)}`).toBeTruthy();
  expect(copy!.startsWith(`Word/${rel.replace(/\.md$/, '')} (conflict `)).toBe(true);
  expect(files[copy!]).toContain('FILE SIDE');
  expect(files[noteName!]).toContain('APP SIDE');
  expect((await adminList(path)).map(bodyOf)).toEqual(['APP SIDE']);

  // 3. a new file becomes a note and is given an id; the conflict copy is not a note
  await writeFile(page, dir, 'Word/Notes/Ideas/seed.md', '# Seed idea\n\nPlant things #garden\n');
  await page.getByRole('button', { name: 'Sync now' }).click();
  await expect.poll(async () => (await adminList(path)).map(titleOf).sort()).toEqual(['Seed idea', 'Vault note']);
  // the id is written back once the note is saved (a moment after Firestore has it)
  await expect.poll(async () => (await readFolder(page, dir))['Word/Notes/Ideas/seed.md']).toMatch(/^---\nid: "[0-9a-f-]{36}"\n---\n/);

  // 4. deleting a file deletes the note (a tombstone: the document stays)
  await deleteFile(page, dir, 'Word/Notes/Ideas/seed.md');
  await page.getByRole('button', { name: 'Sync now' }).click();
  await expect
    .poll(async () => (await adminList(path)).filter((d) => d.fields.deleted.booleanValue === true).map(titleOf))
    .toEqual(['Seed idea']);

  // Disconnect forgets the folder but leaves its files
  await page.getByRole('button', { name: 'Disconnect' }).click();
  await expect(page.getByRole('button', { name: 'Choose sync folder' })).toBeVisible();
  expect(Object.keys(await readFolder(page, dir)).length).toBeGreaterThanOrEqual(3);
});

/** Edits the single note through the editor and waits until Firestore has the new body. */
async function newNoteEdit(page: Page, _uid: string, path: string, body: string) {
  const id = (await adminList(path))[0].name.split('/').pop();
  await page.goto(`/notes/${id}`);
  await page.getByLabel('Note body (Markdown)').fill(body);
  await expect.poll(async () => (await adminList(path)).map(bodyOf)).toEqual([body]);
}

test('after a reload the folder asks for access again, and reconnecting syncs', async ({ page }) => {
  const dir = `vault-${Date.now()}-r`;
  await mockPicker(page, dir, { gatedPermission: true });
  const { uid } = await signIn(page, uniqueName('Vault Reconnect'));
  const path = `users/${uid}/apps/word/notes`;
  await newNote(page, 'Persisted', 'Body');
  await expect.poll(async () => (await adminList(path)).length).toBe(1);

  await page.goto('/settings');
  await page.getByRole('button', { name: 'Choose sync folder' }).click();
  await expect(page.getByTestId('vault-status')).toContainText('Synced');

  await page.evaluate(() => sessionStorage.clear());
  await page.reload();
  await expect(page.getByTestId('vault-folder')).toHaveText(dir);
  await expect(page.getByTestId('vault-permission')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Sync now' })).toHaveCount(0);

  await page.getByRole('button', { name: 'Reconnect folder' }).click();
  await expect(page.getByTestId('vault-permission')).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Sync now' })).toBeVisible();
});

test('browsers without the directory picker export a zip and import a zip or a folder', async ({ page }) => {
  await page.addInitScript(() => {
    delete (window as any).showDirectoryPicker;
    delete (Window.prototype as any).showDirectoryPicker;
  });
  const { uid } = await signIn(page, uniqueName('Vault Zip'));
  const path = `users/${uid}/apps/word/notes`;
  await page.goto('/settings');
  expect(await page.evaluate(() => 'showDirectoryPicker' in window)).toBe(false);
  await expect(page.getByTestId('vault-unsupported')).toContainText('File System Access API');
  await expect(page.getByRole('button', { name: 'Choose sync folder' })).toHaveCount(0);

  // import a zip as Android writes it: Word/ root, a verse note with refs, an aggregate that must be skipped
  const verseNote = [
    '---', 'id: "11111111-2222-4333-8444-555555555555"', 'kind: verse', 'title: "Jesus wept"', 'created: 2026-10-12T10:00:00Z', 'updated: 2026-10-12T10:01:00Z',
    'tags:', '  - grief', 'refs:', '  - "John 11:35"', '---', '', '# Jesus wept', '', '> [[John 11#35]]', '>', '> Jesus wept.', '', 'Shortest verse.', '',
  ].join('\n');
  const zip = zipFiles({
    'Notes/2026/jesus-wept--11111111.md': verseNote,
    'Notes/Ideas/plain.md': '# Plain idea\n\nA #hand written note\n',
    'Bookmarks.md': '---\ngenerator: Word\ntype: bookmarks\n---\n\n# Bookmarks\n',
  });
  await page.getByTestId('vault-zip-input').setInputFiles({ name: 'word-export.zip', mimeType: 'application/zip', buffer: Buffer.from(zip) });
  await expect(page.getByTestId('vault-import-result')).toContainText('2 new');
  await expect.poll(async () => (await adminList(path)).map(titleOf).sort()).toEqual(['Jesus wept', 'Plain idea']);
  const verse = (await adminList(path)).find((d) => titleOf(d) === 'Jesus wept')!;
  expect(verse.fields.kind.stringValue).toBe('verse');
  expect(Number(verse.fields.anchorStart.integerValue)).toBe(43011035);
  expect(verse.fields.tags.arrayValue.values.map((v: any) => v.stringValue)).toEqual(['grief']);
  expect(bodyOf(verse)).toBe('Shortest verse.');

  // the same zip again changes nothing
  await page.getByTestId('vault-zip-input').setInputFiles({ name: 'word-export.zip', mimeType: 'application/zip', buffer: Buffer.from(zip) });
  await expect(page.getByTestId('vault-import-result')).toContainText('0 new, 0 updated, 2 unchanged');
  expect((await adminList(path)).length).toBe(2);

  // import a folder
  const folder = mkdtempSync(join(tmpdir(), 'vault-import-'));
  mkdirSync(join(folder, 'sub'));
  writeFileSync(join(folder, 'sub', 'Folder note.md'), 'Written by hand\n');
  writeFileSync(join(folder, 'ignored.txt'), 'no');
  await page.getByTestId('vault-folder-input').setInputFiles(folder);
  await expect(page.getByTestId('vault-import-result')).toContainText('1 new');
  await expect.poll(async () => (await adminList(path)).map(titleOf).sort()).toEqual(['Folder note', 'Jesus wept', 'Plain idea']);

  // export zip downloads
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Export zip' }).click();
  expect((await download).suggestedFilename()).toMatch(/^word-export-\d{4}-\d{2}-\d{2}\.zip$/);
});
