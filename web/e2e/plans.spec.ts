import { expect, test } from '@playwright/test';
import { ADMIN, FIRESTORE, PROJECT, adminDoc, adminList, signIn, uniqueName } from './helpers';

const base = (uid: string, collection: string) => `${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}/apps/word/${collection}`;
const int = (n: number) => ({ integerValue: String(Math.trunc(n)) });
const str = (s: string) => ({ stringValue: s });

async function seed(uid: string, collection: string, id: string, data: Record<string, unknown>) {
  const now = new Date().toISOString();
  const res = await fetch(`${base(uid, collection)}?documentId=${encodeURIComponent(id)}`, {
    method: 'POST',
    headers: { ...ADMIN, 'Content-Type': 'application/json' },
    body: JSON.stringify({ fields: { ...data, deleted: { booleanValue: false }, created: { timestampValue: now }, updated: { timestampValue: now } } }),
  });
  expect(res.ok, await res.clone().text()).toBe(true);
}

async function storedOverride(uid: string): Promise<any> {
  let text = '';
  await expect
    .poll(async () => {
      text = (await adminDoc(`users/${uid}/apps/word/plans/gospels-30`)).fields?.override?.stringValue ?? '';
      return text.length;
    })
    .toBeGreaterThan(0);
  return JSON.parse(text);
}

const iso = (d: Date) => {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
};
const daysAgo = (n: number) => iso(new Date(Date.now() - n * 86_400_000));

test('browse, start a plan with a start date, mark a day done and it persists', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Plans1'));
  await page.goto('/plans');
  await expect(page.getByTestId('plan-gospels-30')).toBeVisible();
  await expect(page.getByTestId('plan-bible-in-a-year')).toBeVisible();
  await page.getByTestId('plan-gospels-30').click();
  await expect(page.getByRole('heading', { name: 'The Gospels in 30 Days', level: 1 })).toBeVisible();
  await page.getByRole('radio', { name: 'Today' }).click();
  await page.getByRole('button', { name: 'Start this plan' }).click();

  await expect(page.getByTestId('plan-day')).toHaveAttribute('data-day', '1');
  await expect(page.getByTestId('plan-day')).toContainText('Matthew 1');
  await page.getByRole('button', { name: 'Mark day done' }).click();
  await expect(page.getByTestId('plan-day')).toHaveAttribute('data-status', 'done');

  await expect
    .poll(async () => {
      const d = await adminDoc(`users/${uid}/apps/word/plans/gospels-30`);
      return Object.keys(d.fields?.progress?.mapValue?.fields ?? {}).join(',');
    })
    .toBe('1');
  expect((await adminDoc(`users/${uid}/apps/word/plans/gospels-30`)).fields?.startDate.stringValue).toBe(iso(new Date()));

  await page.reload();
  await expect(page.getByTestId('day-1')).toHaveAttribute('data-status', 'done');
  await expect(page.getByTestId('plan-pct')).toContainText('3%');
  await page.goto('/plans');
  await expect(page.getByTestId('following-gospels-30')).toBeVisible();
});

test('reading the chapters completes the plan day automatically', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Plans2'));
  await seed(uid, 'plans', 'gospels-30', { startDate: str(iso(new Date())), mode: str('subscription'), progress: { mapValue: { fields: {} } } });
  for (let c = 1; c <= 5; c++) await seed(uid, 'chapterProgress', String(40000 + c), { readAt: int(Date.now()), readCount: int(1), listenCount: int(0) });
  await page.goto('/plans/gospels-30');
  await expect(page.getByTestId('plan-day')).toHaveAttribute('data-status', 'done');
  await expect(page.getByTestId('day-status')).toContainText('by reading');
});

test('falling behind offers catch-up: spreading the missed days is stored as an override', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Plans3'));
  await seed(uid, 'plans', 'gospels-30', { startDate: str(daysAgo(4)), mode: str('subscription'), progress: { mapValue: { fields: {} } } });
  await page.goto('/plans/gospels-30');
  await expect(page.getByTestId('catch-up')).toBeVisible();
  await page.getByRole('button', { name: 'Spread missed days across the rest' }).click();
  await expect(page.getByTestId('catch-up')).toBeHidden();
  const override = await storedOverride(uid);
  expect(override.totalDays).toBe(30);
  expect(override.readings[0].sections).toEqual([]);
  // the first 4 days were moved; the chapters live on in the days that remain
  expect(override.readings.slice(4).every((r: any) => r.sections.length > 0)).toBe(true);
});

test('shifting the end date makes the plan longer', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Plans4'));
  await seed(uid, 'plans', 'gospels-30', { startDate: str(daysAgo(3)), mode: str('subscription'), progress: { mapValue: { fields: {} } } });
  await page.goto('/plans/gospels-30');
  await page.getByRole('button', { name: 'Shift the end date' }).click();
  await expect(page.getByTestId('catch-up')).toBeHidden();
  expect((await storedOverride(uid)).totalDays).toBe(33);
});

test('build a custom plan from books, then follow it', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Plans5'));
  await page.goto('/plans/new');
  await page.getByLabel('Name').fill('John in a week');
  await page.getByRole('group', { name: 'Books' }).getByRole('button', { name: 'John', exact: true }).click();
  await expect(page.getByTestId('builder-preview')).toContainText('21 chapters');
  await page.getByRole('radio', { name: 'Finish by a date' }).click();
  await page.getByLabel('Finish by').fill(iso(new Date(Date.now() + 6 * 86_400_000)));
  await expect(page.getByTestId('builder-preview')).toContainText('7 days');
  await page.getByRole('radio', { name: 'Verse count' }).click();
  await page.getByRole('button', { name: 'Save plan' }).click();
  await expect(page.getByRole('heading', { name: 'John in a week', level: 1 })).toBeVisible();
  const docs = await adminList(`users/${uid}/apps/word/customPlans`);
  expect(docs.length).toBe(1);
  const plan = JSON.parse(docs[0].fields.json.stringValue);
  expect(plan.totalDays).toBe(7);
  expect(plan.readings.flatMap((r: any) => r.sections.map((s: any) => s.reference)).join(' ')).toContain('John 1');
  await page.getByRole('button', { name: 'Start this plan' }).click();
  await expect(page.getByTestId('plan-day')).toHaveAttribute('data-day', '1');
});

test('a plan day note is created with the plan id and day and opens the notes editor', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Plans6'));
  await seed(uid, 'plans', 'gospels-30', { startDate: str(iso(new Date())), mode: str('subscription'), progress: { mapValue: { fields: {} } } });
  await page.goto('/plans/gospels-30');
  await page.getByRole('button', { name: 'Add a note' }).click();
  await expect(page).toHaveURL(/\/notes\/[^/]+$/);
  await expect
    .poll(async () => {
      const docs = await adminList(`users/${uid}/apps/word/notes`);
      const n = docs.find((d) => d.fields?.kind?.stringValue === 'plan');
      return n ? `${n.fields.planId.stringValue}:${n.fields.planDay.integerValue}` : '';
    })
    .toBe('gospels-30:1');
});
