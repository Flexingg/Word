import { execFileSync, spawn, type ChildProcess } from 'node:child_process';
import { appendFileSync, mkdtempSync, rmSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { expect, test } from '@playwright/test';
import { resolvePorts } from '../scripts/ports.mjs';
import { signIn, uniqueName } from './helpers';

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
  const env = { ...process.env, VITE_USE_EMULATORS: 'true', VITE_AUTH_EMULATOR_PORT: String(ports.auth), VITE_FIRESTORE_EMULATOR_PORT: String(ports.firestore) };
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
