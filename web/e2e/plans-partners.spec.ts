import { expect, test, type Browser, type Page } from '@playwright/test';
import { ADMIN, FIRESTORE, PROJECT, signIn, uniqueName } from './helpers';

const base = (uid: string, collection: string) => `${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}/apps/word/${collection}`;
const str = (s: string) => ({ stringValue: s });
const int = (n: number) => ({ integerValue: String(Math.trunc(n)) });
const iso = (d: Date) => {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
};
const daysAgo = (n: number) => iso(new Date(Date.now() - n * 86_400_000));

async function seedPlan(uid: string, startDate: string, doneDays: number[]) {
  const now = new Date().toISOString();
  const progress = Object.fromEntries(doneDays.map((d) => [String(d), { mapValue: { fields: { completedAt: int(Date.now()), via: str('manual') } } }]));
  const res = await fetch(`${base(uid, 'plans')}?documentId=gospels-30`, {
    method: 'POST',
    headers: { ...ADMIN, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      fields: { startDate: str(startDate), mode: str('subscription'), progress: { mapValue: { fields: progress } }, deleted: { booleanValue: false }, created: { timestampValue: now }, updated: { timestampValue: now } },
    }),
  });
  expect(res.ok, await res.clone().text()).toBe(true);
}

async function otherUser(browser: Browser, baseURL: string | undefined, name: string): Promise<{ page: Page; uid: string }> {
  const ctx = await browser.newContext({ baseURL });
  const page = await ctx.newPage();
  const { uid } = await signIn(page, name);
  return { page, uid };
}

test('reading together: invite, join, check-in and update across two users', async ({ page, browser, baseURL }) => {
  const a = await signIn(page, uniqueName('Anna'));
  await seedPlan(a.uid, daysAgo(4), [1, 2, 3, 4]);
  const b = await otherUser(browser, baseURL, uniqueName('Bea'));

  // Anna invites (asked for her name first)
  await page.goto('/plans/gospels-30');
  await expect(page.getByTestId('partners-card')).toContainText('Reading together');
  await page.getByRole('button', { name: 'Invite a friend' }).click();
  await page.getByLabel('Name').fill('Anna');
  await page.getByRole('button', { name: 'Continue' }).click();
  const inviteText = await page.getByTestId('share-text').inputValue();
  expect(inviteText).toContain('Read The Gospels in 30 Days with me in the Word app');
  expect(inviteText).toMatch(/WORD1\.[A-Za-z0-9_-]+/);

  // Bea pastes the whole message
  await b.page.goto('/plans/join');
  await b.page.getByTestId('join-input').fill(`hey! ${inviteText}`);
  await b.page.getByTestId('join-continue').click();
  await expect(b.page.getByTestId('join-invite')).toContainText('Anna invited you to read together');
  await b.page.getByRole('button', { name: /^Join, starting/ }).click();
  await expect(b.page.getByTestId('partners-card')).toContainText('Anna');
  await expect(b.page.getByTestId('partners-card')).toContainText('No check-in yet');

  // Bea shares her progress (nothing done, plan started 4 days ago)
  await b.page.getByRole('button', { name: 'Share my progress' }).click();
  await b.page.getByLabel('Name').fill('Bea');
  await b.page.getByRole('button', { name: 'Continue' }).click();
  const checkIn1 = await b.page.getByTestId('share-text').inputValue();
  expect(checkIn1).toContain("Bea's The Gospels in 30 Days check-in: 0 of 30 days done, 4 days behind");

  // Anna opens the link from the message
  const link = /https?:\/\/\S+\/plans\/join\?code=\S+/.exec(checkIn1)?.[0];
  expect(link).toBeTruthy();
  await page.goto(link!);
  await expect(page.getByTestId('join-checkin')).toContainText("Bea's check-in");
  await expect(page.getByTestId('join-summary')).toHaveText('0 of 30 days done, 4 days behind');
  await page.getByRole('button', { name: 'Save check-in' }).click();
  const row = page.getByTestId('partners-card');
  await expect(row).toContainText('Bea');
  await expect(row.getByTestId('partner-status')).toHaveText('4 days behind');
  await expect(row.getByTestId('partner-days')).toContainText('0 of 30 days done');
  await expect(row.getByTestId('partner-days')).toContainText('you 4');

  // Partners are kept on this device: still there after a reload
  await page.reload();
  await expect(page.getByTestId('partners-card').getByTestId('partner-status')).toHaveText('4 days behind');

  // Bea catches up and sends a newer check-in; it replaces the old one
  await b.page.getByRole('button', { name: 'Close' }).first().click().catch(() => undefined);
  for (const d of [1, 2, 3, 4]) {
    await b.page.getByTestId(`day-${d}`).click();
    await b.page.getByRole('button', { name: 'Mark day done' }).click();
    await expect(b.page.getByTestId('plan-day')).toHaveAttribute('data-status', 'done');
  }
  await b.page.getByRole('button', { name: 'Share my progress' }).click();
  const checkIn2 = await b.page.getByTestId('share-text').inputValue();
  expect(checkIn2).toContain('4 of 30 days done, on track');
  await page.goto('/plans/join');
  await page.getByTestId('join-input').fill(checkIn2);
  await page.getByTestId('join-continue').click();
  await expect(page.getByTestId('join-checkin')).toContainText("This updates Bea's earlier check-in.");
  await page.getByRole('button', { name: 'Save check-in' }).click();
  const updated = page.getByTestId('partners-card');
  await expect(updated.getByTestId('partner-status')).toHaveText('On track');
  await expect(updated.getByTestId('partner-days')).toContainText('4 of 30 days done');

  // An older check-in never replaces the newer one
  await page.goto('/plans/join');
  await page.getByTestId('join-input').fill(checkIn1);
  await page.getByTestId('join-continue').click();
  await page.getByRole('button', { name: 'Save check-in' }).click();
  await expect(page.getByTestId('partners-card').getByTestId('partner-status')).toHaveText('On track');

  // Remove
  await page.getByRole('button', { name: 'Remove', exact: true }).first().click();
  await page.getByRole('dialog').getByRole('button', { name: 'Remove', exact: true }).click();
  await expect(page.getByTestId('partners-card')).toContainText('Invite a friend');
  await expect(page.getByTestId('partners-card').getByTestId('partner-status')).toHaveCount(0);
});

test('a code from Android imports, and a bad code is refused', async ({ page }) => {
  const u = await signIn(page, uniqueName('Gold'));
  await seedPlan(u.uid, '2026-11-01', []);
  await page.goto('/plans/join');
  await page.getByTestId('join-input').fill('hello there');
  await page.getByTestId('join-continue').click();
  await expect(page.getByTestId('join-invalid')).toBeVisible();

  // Golden check-in made by java.util.zip (Android's gzip): Anna, bible-in-a-year, days 1-3 and 5 of 365.
  const golden =
    'WORD1.H4sIAAAAAAAA_yXNQQrCQAwF0KsMWU9gMmMr7U5v0WXaDhiUICpFkd7dPxiy-P8RyJc2GiWSrTTSWjeWXA4UyVFP7op4R5xtvlU2Z-VP1UfTdnFuHMyDhunPT2hOuWcRTgJ4AZZLXa7maPhS-i7SGypcYgdTnMhxwA45tdl_vWNtQJUAAAA';
  await page.getByTestId('join-input').fill(golden);
  await page.getByTestId('join-continue').click();
  await expect(page.getByTestId('join-checkin')).toContainText("Anna's check-in");
  await expect(page.getByTestId('join-summary')).toContainText('4 of 365 days done');
});
