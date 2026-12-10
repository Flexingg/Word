import { execFileSync, spawn, type ChildProcess } from 'node:child_process';
import { appendFileSync, mkdtempSync, rmSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { expect, test } from '@playwright/test';
import { resolvePorts } from '../scripts/ports.mjs';
import { adminList, goTab, signIn, uniqueName } from './helpers';

/**
 * PWA / offline, against a production build served by `vite preview` (the dev server never registers a service
 * worker). The build goes to a temp dir with the emulator wiring, and the preview runs on a free port, so this spec
 * collides with nothing. Needs the emulators (run through `npm run e2e:full`).
 */
test.describe.configure({ mode: 'serial' });

let outDir = '';
let server: ChildProcess | undefined;
let baseURL = '';

const freePort = () =>
  new Promise<number>((resolve, reject) => {
    const s = createServer();
    s.once('error', reject);
    s.listen(0, '127.0.0.1', () => {
      const { port } = s.address() as { port: number };
      s.close(() => resolve(port));
    });
  });

test.beforeAll(async () => {
  test.setTimeout(300_000);
  const ports = resolvePorts();
  outDir = mkdtempSync(join(tmpdir(), 'word-preview-'));
  const env = { ...process.env, VITE_USE_EMULATORS: 'true', VITE_FIREBASE_PROJECT_ID: ports.projectId, VITE_AUTH_EMULATOR_PORT: String(ports.auth), VITE_FIRESTORE_EMULATOR_PORT: String(ports.firestore) };
  execFileSync('npx', ['vite', 'build', '--outDir', outDir, '--emptyOutDir'], { env, stdio: 'ignore' });
  const port = await freePort();
  baseURL = `http://127.0.0.1:${port}`;
  server = spawn('npx', ['vite', 'preview', '--outDir', outDir, '--port', String(port), '--strictPort'], { env, stdio: 'ignore' });
  for (let i = 0; i < 100; i++) {
    if (await fetch(baseURL).then((r) => r.ok, () => false)) return;
    await new Promise((r) => setTimeout(r, 200));
  }
  throw new Error('vite preview did not start');
});

test.afterAll(() => {
  server?.kill('SIGTERM');
  if (outDir) rmSync(outDir, { recursive: true, force: true });
});

test('installable: manifest, icons and a registered service worker', async ({ browser }) => {
  const ctx = await browser.newContext({ baseURL });
  const page = await ctx.newPage();
  await page.goto('/');
  const href = await page.locator('link[rel="manifest"]').getAttribute('href');
  expect(href).toBeTruthy();
  const manifest = await (await page.request.get(new URL(href!, baseURL).toString())).json();
  expect(manifest).toMatchObject({ name: 'Word', display: 'standalone', start_url: '/', scope: '/' });
  const sizes = (manifest.icons as { sizes: string; src: string }[]).map((i) => i.sizes);
  expect(sizes).toEqual(expect.arrayContaining(['192x192', '512x512']));
  for (const icon of manifest.icons as { src: string }[]) expect((await page.request.get(icon.src)).ok()).toBe(true);
  expect(await page.locator('meta[name="theme-color"]').count()).toBeGreaterThan(0);

  const sw = await page.evaluate(async () => {
    const reg = await navigator.serviceWorker.ready;
    return { scope: new URL(reg.scope).pathname, state: reg.active?.state, script: reg.active ? new URL(reg.active.scriptURL).pathname : '' };
  });
  expect(sw).toMatchObject({ scope: '/', script: '/sw.js' });
  expect(['activating', 'activated']).toContain(sw.state);
  await page.waitForFunction(() => navigator.serviceWorker.getRegistration().then((r) => r?.active?.state === 'activated'));
  // The worker handles fetch (an install criterion) and precached the shell, but not content or auth endpoints.
  const cached = await page.evaluate(async () => {
    const out: string[] = [];
    for (const name of await caches.keys()) for (const r of await (await caches.open(name)).keys()) out.push(new URL(r.url).pathname);
    return out;
  });
  expect(cached).toEqual(expect.arrayContaining(['/', '/index.html', '/manifest.webmanifest', '/fonts/SourceSerif4-regular.ttf']));
  expect(cached.some((p) => p.startsWith('/assets/') && p.endsWith('.wasm'))).toBe(true);
  expect(cached.some((p) => p.startsWith('/__/'))).toBe(false);
  expect(cached).not.toContain('/content/search.db');
  await ctx.close();
});

test('the shell loads offline after a first visit, and an update offers a reload', async ({ browser }) => {
  test.setTimeout(180_000);
  const ctx = await browser.newContext({ baseURL });
  const page = await ctx.newPage();
  await signIn(page, uniqueName('Offline Tester'));
  await page.evaluate(() => navigator.serviceWorker.ready);
  await page.reload(); // now controlled by the worker
  await expect(page.getByRole('navigation', { name: 'Main' })).toBeVisible();
  expect(await page.evaluate(() => Boolean(navigator.serviceWorker.controller))).toBe(true);

  // Warm a content file through the worker, then go offline.
  await page.goto('/read/jn/3');
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
  await page.goto('/settings');
  await expect(page.getByRole('heading', { name: 'Settings', level: 1 })).toBeVisible();
  // Search downloads its index once (cached in OPFS by the worker).
  await page.goto('/search?q=lamp+feet');
  await expect(page.getByRole('link', { name: /Psalms 119:105/ }).first()).toBeVisible({ timeout: 60_000 });
  await page.goto('/settings');
  await ctx.setOffline(true);

  // Reload (a document navigation) and a deep link both render the shell from the cache.
  await page.reload();
  await expect(page.getByRole('navigation', { name: 'Main' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Settings', level: 1 })).toBeVisible();
  await page.goto('/search');
  await expect(page.getByRole('heading', { name: 'Search', level: 1 })).toBeVisible();
  // ...and search still works offline from the cached index.
  await page.goto('/search?q=lamp+feet');
  await expect(page.getByRole('link', { name: /Psalms 119:105/ }).first()).toBeVisible({ timeout: 30_000 });
  await page.getByRole('link', { name: 'Notes' }).click();
  await expect(page.getByRole('heading', { name: 'Notes', level: 1 })).toBeVisible();
  await ctx.setOffline(false);

  // A new deploy: a byte-different sw.js installs, waits, and the page offers "Update available".
  appendFileSync(join(outDir, 'sw.js'), `\n// build ${Date.now()}\n`);
  await page.evaluate(async () => (await navigator.serviceWorker.getRegistration())?.update());
  await expect(page.getByText('Update available')).toBeVisible();
  const reloaded = page.waitForEvent('load');
  await page.getByRole('button', { name: 'Reload' }).click();
  await reloaded;
  await expect(page.getByRole('navigation', { name: 'Main' })).toBeVisible();
  await expect(page.getByText('Update available')).toHaveCount(0);
  await ctx.close();
});

test('user data written offline persists across a reload and syncs when back online', async ({ browser }) => {
  test.setTimeout(240_000);
  const ctx = await browser.newContext({ baseURL });
  const page = await ctx.newPage();
  const { uid } = await signIn(page, uniqueName('Offline Writer'));
  await page.evaluate(() => navigator.serviceWorker.ready);
  await page.reload(); // controlled by the worker
  await expect(page.getByRole('navigation', { name: 'Main' })).toBeVisible();

  const verse = (n: number) => page.locator(`[data-v="${43003000 + n}"]`).first();
  const number = (n: number) => page.getByRole('region', { name: 'John 3' }).getByRole('button', { name: `Select verse ${n}`, exact: true });
  const toolbar = page.getByRole('toolbar', { name: 'Verse actions' });
  const openChapter = async () => {
    await page.goto('/read/jn/3');
    await expect(page.getByTestId('reader-reference')).toHaveText('John 3');
    await expect(number(16)).toBeVisible();
  };
  await openChapter(); // warm the chapter through the worker
  await goTab(page, 'Notes');
  await expect(page.getByRole('heading', { name: 'Notes', level: 1 })).toBeVisible();
  await page.goto('/read/jn/3');
  await expect(number(16)).toBeVisible();

  await ctx.setOffline(true);

  // Highlight verse 16, bookmark verse 17, note on verse 18: all while offline.
  await number(16).click();
  await page.getByRole('button', { name: 'Highlight', exact: true }).click();
  await page.getByRole('button', { name: 'Highlight yellow' }).click();
  await expect(verse(16)).toHaveAttribute('data-hl', 'yellow');
  await expect(toolbar).toHaveCount(0);

  await number(17).click();
  await page.getByRole('button', { name: 'Bookmark', exact: true }).click();
  await number(17).click();
  await expect(page.getByRole('button', { name: 'Remove bookmark' })).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(toolbar).toHaveCount(0);

  await number(18).click();
  await page.getByRole('button', { name: 'Add note' }).click();
  await expect(page).toHaveURL(/\/notes\/[\w-]+/);
  await page.getByLabel('Title').fill('Offline verse note');
  await page.getByLabel('Note body (Markdown)').fill('Written offline about verse 18');

  // A markdown note created from the Notes tab.
  await goTab(page, 'Notes');
  await page.getByRole('link', { name: 'New note' }).first().click();
  await page.getByLabel('Title').fill('Offline markdown note');
  await page.getByLabel('Note body (Markdown)').fill('# Heading\n\n- [ ] sync me');
  await page.waitForTimeout(1500); // editor autosave debounce
  await goTab(page, 'Notes');
  await expect(page.getByText('Offline markdown note').first()).toBeVisible();
  await expect(page.getByText('Offline verse note').first()).toBeVisible();

  // Reload while still offline: the queued writes survive in IndexedDB and the local cache.
  await page.goto('/notes');
  await page.reload();
  await expect(page.getByText('Offline markdown note').first()).toBeVisible({ timeout: 30_000 });
  await expect(page.getByText('Offline verse note').first()).toBeVisible();
  await page.goto('/read/jn/3');
  await expect(number(16)).toBeVisible();
  await expect(verse(16)).toHaveAttribute('data-hl', 'yellow');
  await number(17).click();
  await expect(page.getByRole('button', { name: 'Remove bookmark' })).toBeVisible();
  await page.keyboard.press('Escape');

  // Nothing can have reached the server yet.
  expect(await adminList(`users/${uid}/apps/word/notes`)).toHaveLength(0);

  // Back online: the queued writes sync.
  await ctx.setOffline(false);
  const live = async (col: string) => (await adminList(`users/${uid}/apps/word/${col}`)).filter((d) => d.fields?.deleted?.booleanValue !== true);
  await expect.poll(async () => (await live('highlights')).length, { timeout: 60_000 }).toBe(1);
  await expect.poll(async () => (await live('bookmarks')).map((d) => d.name.split('/').pop()), { timeout: 60_000 }).toEqual(['43003017']);
  await expect
    .poll(async () => (await live('notes')).map((d) => d.fields.title?.stringValue).sort(), { timeout: 60_000 })
    .toEqual(['Offline markdown note', 'Offline verse note']);
  const hl = (await live('highlights'))[0].fields;
  expect([hl.verseStart.integerValue, hl.color.stringValue]).toEqual(['43003016', 'yellow']);
  const verseNote = (await live('notes')).find((d) => d.fields.title?.stringValue === 'Offline verse note')!.fields;
  expect(verseNote.anchorStart.integerValue).toBe('43003018');
  await ctx.close();
});

test('"Download the whole Bible" in Settings makes unvisited chapters, cross references, the lexicon and search work offline', async ({ browser }) => {
  test.setTimeout(420_000);
  const ctx = await browser.newContext({ baseURL });
  const page = await ctx.newPage();
  await signIn(page, uniqueName('Offline Bible'));
  await page.evaluate(() => navigator.serviceWorker.ready);
  await page.reload(); // controlled by the worker
  await page.goto('/settings');
  const section = page.getByRole('region', { name: 'Offline Bible' });
  await expect(section).toBeVisible();
  await expect(section).toContainText('Save the whole Bible on this device');
  await section.getByRole('button', { name: 'Download the Bible' }).click();
  await expect(section.getByRole('progressbar', { name: 'Offline download progress' })).toBeVisible();
  await expect(section.getByText('Available offline.')).toBeVisible({ timeout: 300_000 });
  await expect(section.getByRole('button', { name: 'Remove offline copy' })).toBeVisible();
  // The bulk download is marked so the worker does not store a second copy in Cache Storage.
  const doubled = await page.evaluate(async () => {
    const out: string[] = [];
    for (const name of await caches.keys()) for (const r of await (await caches.open(name)).keys()) out.push(new URL(r.url).pathname);
    return out.filter((p) => p.startsWith('/content/chapters/') || p.startsWith('/content/lexicon/')).length;
  });
  expect(doubled).toBe(0);
  expect(await page.evaluate(() => JSON.parse(localStorage.getItem('word.offline.v1') ?? '{}').optedIn)).toBe(true);

  await ctx.setOffline(true);

  // A chapter never opened before, its cross references and a lexicon entry.
  await page.goto('/read/rev/22?v=1');
  await expect(page.getByTestId('reader-reference')).toHaveText('Revelation 22');
  const rev = page.getByRole('region', { name: 'Revelation 22' });
  await expect(rev.getByRole('button', { name: 'Select verse 1', exact: true })).toBeVisible({ timeout: 30_000 });
  await page.locator('[data-v="66022001"] [data-s]').first().click();
  await expect(page.getByTestId('lexicon-entry')).toBeVisible({ timeout: 30_000 });
  await expect(page.getByTestId('lexicon-entry')).toContainText(/[GH]\d+/);
  await page.keyboard.press('Escape');
  await expect(page.getByTestId('lexicon-entry')).toHaveCount(0);
  await rev.getByRole('button', { name: 'Select verse 1', exact: true }).click();
  await page.getByRole('button', { name: 'More actions' }).click();
  await page.getByRole('button', { name: 'Cross references' }).click();
  const xrefs = page.getByRole('list', { name: 'Cross references' });
  await expect(xrefs.getByRole('link').first()).toBeVisible({ timeout: 30_000 });
  await expect(xrefs.getByRole('link').first()).not.toContainText('…', { timeout: 15_000 });
  await page.keyboard.press('Escape');

  // Search works from the index saved by the download.
  await page.goto('/search?q=lamp+feet');
  await expect(page.getByRole('link', { name: /Psalms 119:105/ }).first()).toBeVisible({ timeout: 30_000 });

  // Back online, remove the offline copy: state resets.
  await ctx.setOffline(false);
  await page.goto('/settings');
  await page.getByRole('button', { name: 'Remove offline copy' }).click();
  await expect(page.getByRole('button', { name: 'Download the Bible' })).toBeVisible();
  expect(await page.evaluate(() => localStorage.getItem('word.offline.v1'))).toBeNull();
  await ctx.close();
});
