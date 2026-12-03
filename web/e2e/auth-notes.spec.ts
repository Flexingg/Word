import { expect, test, type Browser, type BrowserContext, type Page } from '@playwright/test';
import { ADMIN, FIRESTORE, PROJECT, adminDoc, goTab, openAccountMenu, signIn, uniqueName } from './helpers';

const NAME = uniqueName('Test Reader');

async function newSignedInContext(browser: Browser, name: string): Promise<{ ctx: BrowserContext; page: Page; uid: string }> {
  const ctx = await browser.newContext();
  const page = await ctx.newPage();
  const { uid } = await signIn(page, name);
  return { ctx, page, uid };
}

test('Google sign-in, profile doc, and a note round-trip between two browsers', async ({ browser }) => {
  const a = await newSignedInContext(browser, NAME);
  const uid = a.uid;

  // The signed-in shell shows the user in the account menu.
  await openAccountMenu(a.page);
  await expect(a.page.getByTestId('user-name')).toHaveText(NAME);
  await a.page.keyboard.press('Escape');

  // users/{uid} exists with the contract fields.
  await expect.poll(async () => (await adminDoc(`users/${uid}`)).status).toBe(200);
  const profile = (await adminDoc(`users/${uid}`)).fields!;
  expect(profile.displayName.stringValue).toBe(NAME);
  expect(profile.createdAt.timestampValue).toBeTruthy();
  expect(profile.apps.mapValue.fields.word.booleanValue).toBe(true);

  // Create a note in context A.
  await goTab(a.page, 'Notes');
  const title = `Psalm 23 ${NAME}`;
  await a.page.getByLabel('Title').first().fill(title);
  await a.page.getByLabel('Note (Markdown)').first().fill('# The Lord is my shepherd');
  await a.page.getByRole('button', { name: 'Add note' }).click();
  await expect(a.page.getByTestId('note').filter({ hasText: title })).toBeVisible();
  await expect(a.page.getByTestId('sync-status')).toHaveAttribute('data-state', 'synced');

  // A second browser context signed in as the same account sees it (true cross-client round trip).
  const b = await newSignedInContext(browser, NAME);
  await goTab(b.page, 'Notes');
  await expect(b.page.getByTestId('note').filter({ hasText: title })).toBeVisible();

  // Edit in A shows up in B.
  const noteA = a.page.getByTestId('note').filter({ hasText: title });
  await noteA.getByRole('button', { name: 'Edit' }).click();
  await a.page.getByTestId('note').getByLabel('Note (Markdown)').fill('Updated body');
  await a.page.getByRole('button', { name: 'Save' }).click();
  await expect(b.page.getByTestId('note').filter({ hasText: 'Updated body' })).toBeVisible();

  // Delete in A (tombstone) disappears in B, but the doc remains with deleted=true and the rule-required fields.
  await a.page.getByTestId('note').filter({ hasText: title }).getByRole('button', { name: 'Delete' }).click();
  await expect(a.page.getByTestId('note').filter({ hasText: title })).toHaveCount(0);
  await expect(b.page.getByTestId('note').filter({ hasText: title })).toHaveCount(0);
  const list = (await (
    await fetch(`${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}/apps/word/notes`, { headers: ADMIN })
  ).json()) as { documents: { fields: Record<string, any> }[] };
  expect(list.documents).toHaveLength(1);
  const doc = list.documents[0]!.fields;
  expect(doc.deleted.booleanValue).toBe(true);
  expect(doc.created.timestampValue).toBeTruthy();
  expect(doc.updated.timestampValue).toBeTruthy();
  expect(doc.kind.stringValue).toBe('free');

  // Sign out returns to the sign-in screen.
  await openAccountMenu(b.page);
  await b.page.getByRole('menuitem', { name: 'Sign out' }).click();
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
