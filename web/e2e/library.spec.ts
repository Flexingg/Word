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
  await page.getByRole('menuitem', { name: 'Bibles & commentaries' }).click();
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

test('a Bible-sized OSIS file imports in the background without freezing the page', async ({ page }) => {
  test.setTimeout(180_000);
  await signIn(page, uniqueName('Library Big'));
  await page.goto('/library');

  // ~10 MB of OSIS: 9,600 long verses over 16 books.
  const books = ['Gen', 'Exod', 'Lev', 'Num', 'Deut', 'Josh', 'Judg', 'Ps', 'Isa', 'Jer', 'Matt', 'Mark', 'Luke', 'John', 'Acts', 'Rom'];
  const parts: string[] = [
    '<?xml version="1.0" encoding="UTF-8"?><osis><osisText osisIDWork="BigBible" xml:lang="en"><header><work osisWork="BigBible"><title>Big Bible</title></work></header>',
  ];
  const filler = 'and the LORD said unto him, Behold, I have given thee all things, and in the beginning was the word '.repeat(10);
  for (const b of books) {
    for (let c = 1; c <= 30; c++) {
      for (let n = 1; n <= 20; n++) parts.push(`<verse osisID="${b}.${c}.${n}">${b} ${c}:${n} <w lemma="strong:H1">${filler}</w></verse>`);
    }
  }
  parts.push('</osisText></osis>');
  const xml = Buffer.from(parts.join('\n'));
  expect(xml.length).toBeGreaterThan(8_000_000);

  // Count how long the page's main thread stalls while the worker parses.
  await page.evaluate(() => {
    const w = window as unknown as { __maxGap: number };
    w.__maxGap = 0;
    let last = performance.now();
    setInterval(() => {
      const now = performance.now();
      w.__maxGap = Math.max(w.__maxGap, now - last);
      last = now;
    }, 20);
  });
  await page.getByTestId('library-file-input').setInputFiles({ name: 'bigbible.osis', mimeType: 'application/xml', buffer: xml });
  // Playwright's own hand-over of the 10 MB file stalls the page; measure from when the import itself runs.
  await expect(page.getByRole('progressbar', { name: 'Importing bigbible.osis' })).toBeVisible();
  await page.evaluate(() => ((window as unknown as { __maxGap: number }).__maxGap = 0));
  await expect(page.getByTestId('module-bigbible')).toBeVisible({ timeout: 90_000 });
  await expect(page.getByTestId('module-bigbible')).toContainText('9,600 verses');
  const gap = await page.evaluate(() => (window as unknown as { __maxGap: number }).__maxGap);
  expect(gap).toBeLessThan(700);
});

test('the reader header keeps its actions on a phone with the library button added', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 800 });
  await signIn(page, uniqueName('Library Phone'));
  await page.goto('/read/1thess/5');
  await expect(page.getByTestId('reader-reference')).toHaveText('1 Thessalonians 5');
  for (const name of ['Commentary and translations', 'Listen to this chapter', 'Reading options', 'Next chapter']) {
    await expect(page.getByRole('button', { name }).or(page.getByRole('link', { name }))).toBeInViewport();
  }
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  // With nothing installed the sheet says how to add modules instead of staying empty.
  await page.getByRole('button', { name: 'Commentary and translations' }).click();
  await expect(page.getByRole('dialog').getByRole('link', { name: 'Library' })).toBeVisible();
  await page.getByRole('dialog').getByRole('tab', { name: 'Compare translations' }).click();
  await expect(page.getByRole('dialog')).toContainText('Select a verse');
});
