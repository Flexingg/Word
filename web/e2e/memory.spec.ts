import { expect, test, type Page } from '@playwright/test';
import { adminList, signIn, uniqueName } from './helpers';

const cardsOf = async (uid: string) => (await adminList(`users/${uid}/apps/word/memoryCards`)).filter((d) => d.fields.deleted?.booleanValue !== true);
const range = (d: { fields: Record<string, { integerValue?: string }> }) => `${d.fields.verseStart?.integerValue}-${d.fields.verseEnd?.integerValue}`;

async function addByReference(page: Page, ref: string) {
  await page.getByRole('button', { name: 'Add', exact: true }).click();
  await page.getByLabel('Reference').fill(ref);
  await page.getByRole('button', { name: 'Find verse' }).click();
  await expect(page.getByTestId('memory-preview')).toBeVisible();
  await page.getByTestId('memory-add').click();
}

test('add by reference, search, filter, reset, remove and CSV export', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Memory deck'));
  await page.goto('/memory');
  await expect(page.getByText('No memory verses yet')).toBeVisible();
  await addByReference(page, 'jn 3:16');
  await addByReference(page, 'Romans 8:28-29');
  await expect(page.getByTestId('memory-card')).toHaveCount(2);
  await expect(page.getByTestId('memory-counts')).toContainText('2 verses · 0 due · 2 new');
  await expect.poll(async () => (await cardsOf(uid)).map(range).sort()).toEqual(['43003016-43003016', '45008028-45008029']);
  // Android-compatible doc: no `kind`, new FSRS state.
  const doc = (await cardsOf(uid))[0]!;
  expect(doc.fields.state?.integerValue).toBe('0');
  expect(doc.fields.clozeStage?.integerValue).toBe('0');

  // A duplicate is not added twice.
  await addByReference(page, 'John 3:16');
  await expect(page.getByTestId('memory-card')).toHaveCount(2);

  await page.getByLabel('Search verses').fill('loved the world');
  await expect(page.getByTestId('memory-card')).toHaveCount(1);
  await expect(page.getByTestId('memory-card')).toContainText('John 3:16');
  await page.getByLabel('Search verses').fill('');
  await page.getByRole('button', { name: 'Due', exact: true }).click();
  await expect(page.getByText('No verses match')).toBeVisible();
  await page.getByRole('button', { name: 'All', exact: true }).click();

  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Export CSV' }).click();
  const file = await download;
  expect(file.suggestedFilename()).toBe('memory-verses.csv');
  const csv = (await (await import('node:fs/promises')).readFile((await file.path())!, 'utf8')).split('\r\n');
  expect(csv[0]).toBe('reference,text,due,interval_days');
  expect(csv.some((l) => l.startsWith('John 3:16,'))).toBe(true);

  await page.getByRole('button', { name: 'Reset progress for John 3:16' }).click();
  await page.getByTestId('memory-confirm').click();
  await page.getByRole('button', { name: 'Remove Romans 8:28-29' }).click();
  await page.getByTestId('memory-confirm').click();
  await expect(page.getByTestId('memory-card')).toHaveCount(1);
  await expect.poll(async () => (await cardsOf(uid)).map(range)).toEqual(['43003016-43003016']);
});

test('memorize from the reader, then the Today card leads to the review', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Memory flow'));
  await expect(page.getByTestId('memory-due-card')).toHaveCount(0);
  await page.goto('/read/john/3?v=16');
  const num = (v: number) => page.getByRole('region', { name: 'John 3' }).getByRole('button', { name: `Select verse ${v}`, exact: true });
  await expect(num(16)).toBeVisible();
  await num(16).click();
  await num(17).click();
  await page.getByRole('button', { name: 'More actions' }).click();
  await page.getByRole('button', { name: 'Memorize' }).click();
  await expect(page.getByText('John 3:16-17 added to memory verses')).toBeVisible();
  await expect.poll(async () => (await cardsOf(uid)).map(range)).toEqual(['43003016-43003017']);

  // Selecting the same verses again says it is already there.
  await num(16).click();
  await num(17).click();
  await page.getByRole('button', { name: 'More actions' }).click();
  await page.getByRole('button', { name: 'Memorize' }).click();
  await expect(page.getByText('John 3:16-17 is already in memory verses')).toBeVisible();
  expect(await cardsOf(uid)).toHaveLength(1);

  // Today shows the due card; it opens the review of a new card, and grading logs it.
  await page.goto('/');
  await expect(page.getByTestId('memory-due-card')).toContainText('1 card to review');
  await page.getByTestId('memory-due-card').click();
  await expect(page).toHaveURL(/\/catechism\/review\?c=verses/);
  await page.getByTestId('review-begin').click();
  await expect(page.getByTestId('review-front')).toContainText('John 3:16-17');
  await page.getByTestId('grade-good').click();
  await expect.poll(async () => (await adminList(`users/${uid}/apps/word/memoryReviews`)).length).toBe(1);
  const [card] = await cardsOf(uid);
  expect(card!.fields.reps?.integerValue).toBe('1');
  expect(card!.fields.state?.integerValue).toBe('1');
});
