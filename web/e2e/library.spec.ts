import { expect, test, type Page } from '@playwright/test';
import { openAccountMenu, signIn, uniqueName } from './helpers';
import { span, swordZip, v, zip } from '../src/lib/modules/testFixtures';

// Module library: import a USFM translation, a SWORD commentary and a Markdown book, read them next to the Bible.
const usfm = `\\id JHN Test USFM Version
\\c 3
\\p
\\v 15 That whoever believes may have eternal life in him.
\\v 16 USFMSIXTEEN For God so loved the world in a different translation.
\\v 17 Not to condemn the world.
`;

const commentary = swordZip(
  'TestComm',
  'zCom',
  [
    span(v(43, 3, 1), '<title>Nicodemus</title><p>COMMENTSTART The ruler came by night.</p>', v(43, 3, 8)),
    span(v(43, 3, 9), '<p>COMMENTWIDE Born of water and the Spirit.</p>', v(43, 3, 12)),
  ],
  { CompressType: 'ZIP', BlockType: 'BOOK' },
);

const file = (name: string, data: Uint8Array | string, mimeType = 'application/octet-stream') => ({
  name,
  mimeType,
  buffer: Buffer.from(typeof data === 'string' ? data : data),
});

const number = (page: Page, n: number) => page.getByRole('region', { name: 'John 3' }).getByRole('button', { name: `Select verse ${n}`, exact: true });

async function openLibrary(page: Page) {
  await openAccountMenu(page);
  await page.getByRole('menuitem', { name: 'Library' }).click();
  await expect(page).toHaveURL(/\/library$/);
  await expect(page.getByRole('heading', { name: 'Library', level: 1 })).toBeVisible();
}

test('imports USFM and SWORD modules, lists them, and shows them in the reader sheets', async ({ page }) => {
  test.setTimeout(120_000);
  await signIn(page, uniqueName('Library Tester'));
  await openLibrary(page);
  await expect(page.getByText('stored on this device', { exact: false }).first()).toBeVisible();
  await expect(page.getByText('No modules yet')).toBeVisible();

  // Import a USFM translation and a SWORD commentary together.
  await page.getByTestId('library-file-input').setInputFiles([file('webtest_usfm.usfm', usfm), file('testcomm.zip', commentary, 'application/zip')]);
  const bible = page.getByTestId('module-webtest');
  const comm = page.getByTestId('module-testcomm');
  await expect(bible).toBeVisible({ timeout: 30_000 });
  await expect(comm).toBeVisible({ timeout: 30_000 });
  await expect(bible).toContainText('Test USFM Version');
  await expect(bible).toContainText('Translation');
  await expect(bible).toContainText('3 verses');
  await expect(comm).toContainText('Test TestComm');
  await expect(comm).toContainText('Commentary');
  await expect(comm).toContainText('en');
  await expect(comm).toContainText(/\d+(\.\d)? (B|KB|MB)/);
  await expect(page.getByRole('status').filter({ hasText: 'Imported 2 modules' })).toBeVisible();

  // The list is remembered on this device after a reload.
  await page.reload();
  await expect(page.getByTestId('module-webtest')).toBeVisible();

  // About sheet shows the license text.
  await page.getByRole('button', { name: 'About Test TestComm' }).click();
  await expect(page.getByRole('dialog')).toContainText('Public Domain');
  await page.keyboard.press('Escape');

  // Reader: select John 3:16 and open the sheet.
  await page.goto('/read/john/3');
  await expect(page.getByTestId('reader-reference')).toHaveText('John 3');
  await number(page, 16).click();
  await page.getByRole('button', { name: 'Commentary and translations' }).click();
  const sheet = page.getByRole('dialog');
  await expect(sheet.getByRole('tab', { name: 'Compare translations' })).toBeVisible();

  // Commentary tab: John 3:16 sits in "3:9-3:12" stretched over the empty verses to the chapter's end.
  await expect(sheet.getByRole('heading', { name: 'Commentaries on John 3:16' })).toBeVisible();
  await expect(sheet.getByText('COMMENTWIDE Born of water and the Spirit.')).toBeVisible();
  await expect(sheet.getByText('COMMENTSTART')).toHaveCount(0);

  // Compare translations: the app's own text first, then the installed translation.
  await sheet.getByRole('tab', { name: 'Compare translations' }).click();
  await expect(sheet.getByRole('heading', { name: 'BSB' })).toBeVisible();
  await expect(sheet.getByRole('heading', { name: 'Test USFM Version' })).toBeVisible();
  await expect(sheet.getByText('USFMSIXTEEN For God so loved the world in a different translation.')).toBeVisible();
  await page.keyboard.press('Escape');

  // No selection: the chapter's commentary (its first entry, verses 1-8).
  await page.getByRole('button', { name: 'Clear selection' }).click();
  await page.getByRole('button', { name: 'Commentary and translations' }).click();
  await expect(page.getByRole('dialog').getByRole('heading', { name: 'Commentary on John 3' })).toBeVisible();
  await expect(page.getByRole('dialog').getByText('COMMENTSTART The ruler came by night.')).toBeVisible();
  await expect(page.getByRole('dialog').getByRole('heading', { name: 'Nicodemus' })).toBeVisible();
  await page.keyboard.press('Escape');

  // Removing a module removes it from the sheets.
  await page.goto('/library');
  await page.getByRole('button', { name: 'Remove Test USFM Version' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Remove', exact: true }).click();
  await expect(page.getByTestId('module-webtest')).toHaveCount(0);
  await expect(page.getByTestId('module-testcomm')).toBeVisible();
});

test('refuses unsupported modules with a clear message, imports a Markdown book, backs the library up', async ({ page }) => {
  test.setTimeout(120_000);
  await signIn(page, uniqueName('Library Errors'));
  await page.goto('/library');
  const input = page.getByTestId('library-file-input');

  const locked = swordZip('Locked', 'zText', [span(v(1, 1, 1), 'In the beginning')], { CompressType: 'ZIP', CipherKey: '' });
  await input.setInputFiles(file('locked.zip', locked, 'application/zip'));
  await expect(page.getByRole('alert')).toContainText('encrypted');
  await page.getByRole('button', { name: 'Dismiss' }).click();

  const genbook = zip({ 'mods.d/creeds.conf': '[Creeds]\nModDrv=RawGenBook\nDataPath=./modules/genbook/creeds/\n' });
  await input.setInputFiles(file('creeds.zip', genbook, 'application/zip'));
  await expect(page.getByRole('alert')).toContainText('RawGenBook driver');
  await page.getByRole('button', { name: 'Dismiss' }).click();

  // A Markdown book: sections from its headings, read in the library.
  await input.setInputFiles(file('creed.md', "# The Creed\n\nIntro text.\n\n## Article One\n\nI believe in **God**.\n"));
  const book = page.getByTestId('module-creed');
  await expect(book).toBeVisible({ timeout: 30_000 });
  await expect(book).toContainText('Book');
  await expect(book).toContainText('2 sections');
  await book.getByRole('link', { name: 'Read' }).click();
  await page.getByRole('link', { name: 'Article One' }).click();
  await expect(page.getByText('I believe in')).toBeVisible();
  await expect(page.locator('span', { hasText: 'God' }).first()).toBeVisible();

  // Export the library, wipe it, and restore it from the zip.
  await page.goto('/library');
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Export library' }).click();
  const path = await (await download).path();
  await page.getByRole('button', { name: 'Remove The Creed' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Remove', exact: true }).click();
  await expect(page.getByText('No modules yet')).toBeVisible();
  await page.getByTestId('library-restore-input').setInputFiles(path);
  await expect(page.getByTestId('module-creed')).toBeVisible({ timeout: 30_000 });
});
