import { expect, test, type Browser, type BrowserContext, type Page } from '@playwright/test';

const AUTH = 'http://127.0.0.1:9099';
const FIRESTORE = 'http://127.0.0.1:8180';
const PROJECT = 'demo-cor925';
const ADMIN = { Authorization: 'Bearer owner' }; // the emulators treat this as an admin (rules bypass)

const run = Date.now().toString(36);
const EMAIL = `reader.${run}@example.com`;
const NAME = `Test Reader ${run}`;

async function signIn(page: Page, opts: { create: boolean }) {
  await page.goto('/');
  const popupPromise = page.waitForEvent('popup');
  await page.getByRole('button', { name: 'Sign in with Google' }).click();
  const popup = await popupPromise;
  await popup.waitForLoadState('domcontentloaded');
  if (opts.create) {
    await popup.locator('#add-account-button').click();
    await popup.locator('#email-input').fill(EMAIL);
    await popup.locator('#display-name-input').fill(NAME);
    await popup.getByRole('button', { name: /Sign in with Google\.com/i }).click();
  } else {
    await popup.locator('#accounts-list li', { hasText: EMAIL }).click();
  }
  await expect(page.getByTestId('user-name')).toHaveText(NAME);
}

async function newSignedInContext(browser: Browser, create: boolean): Promise<{ ctx: BrowserContext; page: Page }> {
  const ctx = await browser.newContext({ baseURL: 'http://127.0.0.1:5174' });
  const page = await ctx.newPage();
  await signIn(page, { create });
  return { ctx, page };
}

test('Google sign-in, profile doc, and a note round-trip between two browsers', async ({ browser }) => {
  const a = await newSignedInContext(browser, true);

  // users/{uid} exists with the contract fields.
  const accounts = (await (
    await fetch(`${AUTH}/identitytoolkit.googleapis.com/v1/projects/${PROJECT}/accounts:batchGet?maxResults=500`, {
      headers: ADMIN,
    })
  ).json()) as { users: { email: string; localId: string }[] };
  const uid: string = accounts.users.find((u) => u.email === EMAIL)!.localId;
  await expect
    .poll(async () => (await fetch(`${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}`, { headers: ADMIN })).status)
    .toBe(200);
  const profile = (await (
    await fetch(`${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}`, { headers: ADMIN })
  ).json()) as any;
  expect(profile.fields.email.stringValue).toBe(EMAIL);
  expect(profile.fields.displayName.stringValue).toBe(NAME);
  expect(profile.fields.createdAt.timestampValue).toBeTruthy();
  expect(profile.fields.apps.mapValue.fields.word.booleanValue).toBe(true);

  // Create a note in context A.
  const title = `Psalm 23 ${run}`;
  await a.page.getByLabel('Title').first().fill(title);
  await a.page.getByLabel('Note (Markdown)').first().fill('# The Lord is my shepherd');
  await a.page.getByRole('button', { name: 'Add note' }).click();
  await expect(a.page.getByTestId('note').filter({ hasText: title })).toBeVisible();
  await expect(a.page.getByTestId('sync-status')).toHaveAttribute('data-state', 'synced');

  // A second browser context signed in as the same account sees it (true cross-client round trip).
  const b = await newSignedInContext(browser, false);
  await expect(b.page.getByTestId('note').filter({ hasText: title })).toBeVisible();

  // Edit in A shows up in B.
  const noteA = a.page.getByTestId('note').filter({ hasText: title });
  await noteA.getByRole('button', { name: 'Edit' }).click();
  await a.page.getByTestId('note').getByLabel('Note (Markdown)').fill('Updated body');
  await a.page.getByRole('button', { name: 'Save' }).click();
  await expect(b.page.getByTestId('note').filter({ hasText: 'Updated body' })).toBeVisible();

  // Delete in A (tombstone) disappears in B, but the doc remains with deleted=true.
  await a.page.getByTestId('note').filter({ hasText: title }).getByRole('button', { name: 'Delete' }).click();
  await expect(a.page.getByTestId('note').filter({ hasText: title })).toHaveCount(0);
  await expect(b.page.getByTestId('note').filter({ hasText: title })).toHaveCount(0);
  const list = (await (
    await fetch(`${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}/apps/word/notes`, {
      headers: ADMIN,
    })
  ).json()) as any;
  expect(list.documents).toHaveLength(1);
  expect(list.documents[0].fields.deleted.booleanValue).toBe(true);

  // Sign out returns to the sign-in screen.
  await b.page.getByRole('button', { name: 'Sign out' }).click();
  await expect(b.page.getByRole('button', { name: 'Sign in with Google' })).toBeVisible();

  await a.ctx.close();
  await b.ctx.close();
});

test('sign-in screen shows branding and legal links', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Word' })).toBeVisible();
  await expect(page.getByText('Read, listen and pray — every day')).toBeVisible();
  await expect(page.getByRole('link', { name: 'Cor925' })).toHaveAttribute('href', 'https://cor925.com');
  await expect(page.getByRole('link', { name: 'Privacy' })).toHaveAttribute('href', 'https://cor925.com/privacy');
  await expect(page.getByRole('link', { name: 'Delete account' })).toHaveAttribute('href', 'https://cor925.com/delete-account');
});
