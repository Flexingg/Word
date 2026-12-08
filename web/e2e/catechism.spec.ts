import { readFileSync } from 'node:fs';
import { expect, test } from '@playwright/test';
import { adminList, signIn, uniqueName } from './helpers';

const FILE = `# Westminster Shorter Catechism
A short catechism for the family.

## 1. What is the chief end of man?
Man's chief end is to glorify God (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26).

## 2. What rule hath God given to direct us how we may glorify and enjoy him?
The Word of God, which is contained in the Scriptures of the Old and New Testaments (2 Tim 3:16; Eph 2:20).
`;

test('import, verse links, memorize, review, recite and export', async ({ page }) => {
  await signIn(page, uniqueName('Catechist'));
  await page.goto('/catechism');
  await expect(page.getByText('No catechisms yet')).toBeVisible();

  await page.getByTestId('import-file').setInputFiles({ name: 'wsc.md', mimeType: 'text/markdown', buffer: Buffer.from(FILE) });
  await expect(page.getByRole('heading', { name: 'Westminster Shorter Catechism' })).toBeVisible();
  await expect(page.getByTestId('catechism-item')).toHaveCount(2);
  // Answers show tappable verse links; a tap opens the verse with "Open in reader".
  await expect(page.getByTestId('verse-link')).toHaveCount(4);
  await page.getByRole('button', { name: '1 Cor 10:31' }).click();
  await expect(page.getByTestId('verse-sheet-text')).toContainText('glory of God');
  await expect(page.getByRole('button', { name: 'Open in reader' })).toBeVisible();
  await page.keyboard.press('Escape');

  // Memorize all, then review: Q1 front, blanks, grade.
  await page.getByTestId('memorize-all').click();
  await expect(page.getByText('Not started')).toHaveCount(2);
  await page.getByRole('link', { name: /^Review/ }).click();
  await page.getByTestId('review-begin').click();
  await expect(page.getByTestId('review-front')).toContainText(/^Q\d\. /);
  // New cards start with the whole answer shown; Good moves them into the learning steps, which come back in the same sitting.
  for (let i = 0; i < 12 && !(await page.getByTestId('review-summary').isVisible()); i++) {
    // The card re-renders after a grade, so a click can race it: retry on the next turn.
    if (await page.getByTestId('grade-good').isVisible()) await page.getByTestId('grade-good').click({ timeout: 2000 }).catch(() => undefined);
    else if (await page.getByTestId('review-reveal').isVisible()) await page.getByTestId('review-reveal').click({ timeout: 2000 }).catch(() => undefined);
    await page.waitForTimeout(150);
  }
  await expect(page.getByTestId('review-summary')).toContainText(/Reviewed \d+ cards/);

  // Recite: reveal, got it, missed it.
  await page.goto('/catechism');
  await page.getByTestId('catechism-card').click();
  await page.getByRole('link', { name: 'Recite' }).click();
  await expect(page.getByTestId('recite-question')).toContainText('Q1. What is the chief end of man?');
  await page.getByTestId('recite-reveal').click();
  await page.getByTestId('recite-right').click();
  await page.getByTestId('recite-reveal').click();
  await page.getByTestId('recite-wrong').click();
  await expect(page.getByTestId('recite-summary')).toContainText('1 of 2 right');

  // Export downloads the Markdown of the spec; re-import updates by number.
  await page.goBack();
  await page.goto('/catechism');
  await page.getByTestId('catechism-card').click();
  const download = page.waitForEvent('download');
  await page.getByTestId('export').click();
  const file = await download;
  expect(file.suggestedFilename()).toBe('westminster-shorter-catechism.md');
  const text = readFileSync((await file.path())!, 'utf8');
  expect(text).toContain('## 1. What is the chief end of man?');
  const changed = FILE.replace('and to enjoy him forever', 'and to enjoy him for ever');
  await page.getByTestId('reimport-file').setInputFiles({ name: 'wsc.md', mimeType: 'text/markdown', buffer: Buffer.from(changed) });
  await expect(page.getByText('for ever').first()).toBeVisible();
  await expect(page.getByTestId('catechism-item')).toHaveCount(2);
});

test('publish to a circle, learn this, update prompt, question of the week', async ({ browser }) => {
  const ctxA = await browser.newContext();
  const a = await ctxA.newPage();
  await signIn(a, uniqueName('Cat Owner'));
  await a.goto('/circles');
  await a.getByRole('button', { name: 'New circle' }).click();
  await a.getByLabel('Name').fill('Catechism family');
  await a.getByRole('button', { name: 'Create circle' }).click();
  await expect(a.getByRole('heading', { name: 'Catechism family' })).toBeVisible();
  const cid = new URL(a.url()).pathname.split('/')[2]!;

  await a.goto('/catechism');
  await a.getByTestId('import-file').setInputFiles({ name: 'wsc.md', mimeType: 'text/markdown', buffer: Buffer.from(FILE) });
  await expect(a.getByTestId('catechism-item')).toHaveCount(2);
  await a.getByTestId('publish').click();
  await a.getByRole('button', { name: 'Publish', exact: true }).click();
  await expect(a.getByText('In the circle, version 1')).toBeVisible();
  await a.keyboard.press('Escape');

  // A member joins, sees the catechism and learns it.
  await a.goto(`/circles/${cid}`);
  await a.getByRole('button', { name: 'Invite' }).click();
  await a.getByRole('button', { name: 'Create invite link' }).click();
  const link = await a.getByLabel('Invite link').inputValue();
  await a.getByRole('button', { name: 'Close' }).click();
  const ctxB = await browser.newContext();
  const b = await ctxB.newPage();
  const path = new URL(link).pathname;
  await b.goto(path);
  await signIn(b, uniqueName('Cat Guest'));
  await b.goto(path);
  await b.getByRole('button', { name: 'Join circle' }).click();
  await expect(b.getByTestId('circle-catechism')).toContainText('Westminster Shorter Catechism');
  await b.getByTestId('learn-this').click();
  await expect(b.getByTestId('circle-catechism').getByRole('link', { name: 'Open' })).toBeVisible();

  // The owner sets the question of the week from the circle home; both see it.
  await a.goto(`/circles/${cid}`);
  await a.getByLabel('Question', { exact: true }).selectOption({ index: 1 });
  await a.getByRole('button', { name: 'Set', exact: true }).last().click();
  await expect(a.getByTestId('qow-text')).toContainText('Q2. What rule hath God given');
  await b.reload();
  await expect(b.getByTestId('qow-text')).toContainText('Q2.');
  await b.goto('/');
  await expect(b.getByTestId('today-qow')).toContainText('Q2. What rule hath God given');

  // The owner edits Q1 and updates the circle copy; the member gets the update prompt and applies it.
  await a.goto('/catechism');
  await a.getByTestId('catechism-card').click();
  await a.getByRole('button', { name: 'Edit Q1' }).click();
  await a.getByLabel('Answer (Markdown)').fill('To glorify God (1 Cor 10:31) and enjoy him forever.');
  await a.getByRole('button', { name: 'Save', exact: true }).click();
  await a.getByTestId('publish').click();
  await a.getByRole('button', { name: 'Update', exact: true }).click();
  await expect(a.getByText('In the circle, version 2')).toBeVisible();
  await b.goto(`/circles/${cid}`);
  await expect(b.getByTestId('catechism-update').first()).toContainText('Catechism updated, apply?');
  await b.getByRole('button', { name: 'Apply' }).first().click();
  await expect(b.getByTestId('catechism-update')).toHaveCount(0);

  const cats = await adminList(`circles/${cid}/catechisms`);
  expect(cats).toHaveLength(1);
  expect(cats[0]!.fields?.rev?.integerValue).toBe('2');
  await ctxA.close();
  await ctxB.close();
});
