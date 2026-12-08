import { expect, test } from '@playwright/test';
import { adminList, signIn, uniqueName } from './helpers';

test('create a circle, invite by link, join from a second account, pray', async ({ browser }) => {
  const ownerName = uniqueName('Circle Owner');
  const guestName = uniqueName('Circle Guest');
  const ctxA = await browser.newContext();
  const a = await ctxA.newPage();
  await signIn(a, ownerName);

  await a.goto('/circles');
  await a.getByRole('button', { name: 'New circle' }).click();
  await a.getByLabel('Name').fill('Tuesday study');
  await a.getByRole('button', { name: 'Create circle' }).click();
  await expect(a.getByRole('heading', { name: 'Tuesday study' })).toBeVisible();

  await a.getByRole('button', { name: 'Invite' }).click();
  await a.getByRole('button', { name: 'Create invite link' }).click();
  const link = await a.getByLabel('Invite link').inputValue();
  expect(link).toMatch(/^https:\/\/word\.cor925\.com\/j\/[A-Za-z0-9_-]+\/[A-Za-z0-9_-]{32}$/);
  await a.getByRole('button', { name: 'Close' }).click();

  // The guest opens the link signed out: sign-in first, then the preview, then the join.
  const ctxB = await browser.newContext();
  const b = await ctxB.newPage();
  const path = new URL(link).pathname;
  await b.goto(path);
  await signIn(b, guestName);
  await b.goto(path);
  await expect(b.getByText('Tuesday study')).toBeVisible();
  await b.getByRole('button', { name: 'Join circle' }).click();
  await expect(b.getByRole('heading', { name: 'Tuesday study' })).toBeVisible();
  await expect(b.getByTestId('circle-member')).toHaveCount(2);

  // A prayer request from the guest shows up live for the owner and "I prayed" counts.
  await b.getByRole('button', { name: 'Add' }).click();
  await b.getByRole('textbox', { name: 'Request' }).fill('Wisdom for the week');
  await b.getByRole('button', { name: 'Add request' }).click();
  await expect(a.getByText('Wisdom for the week').first()).toBeVisible();
  await a.getByRole('button', { name: 'I prayed' }).click();
  await expect(a.getByText(/Prayed today by/)).toBeVisible();

  // The progress writer keeps the owner's progress doc (shares.progress defaults to on).
  const cid = path.split('/')[2]!;
  await expect.poll(async () => (await adminList(`circles/${cid}/progress`)).length).toBeGreaterThan(0);

  const circles = await adminList('circles');
  expect(circles.some((d) => d.fields?.name?.stringValue === 'Tuesday study')).toBe(true);
  await ctxA.close();
  await ctxB.close();
});
