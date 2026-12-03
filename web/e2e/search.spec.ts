import { expect, test, type Page } from '@playwright/test';
import { ADMIN, FIRESTORE, PROJECT, signIn, uniqueName } from './helpers';

/** Writes a document into the user's Word data as admin (rules bypassed), in the Firestore REST value format. */
async function adminCreate(uid: string, collection: string, id: string, fields: Record<string, unknown>) {
  const now = new Date().toISOString();
  const res = await fetch(`${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}/apps/word/${collection}/${id}`, {
    method: 'PATCH',
    headers: { ...ADMIN, 'content-type': 'application/json' },
    body: JSON.stringify({ fields: { ...fields, created: { timestampValue: now }, updated: { timestampValue: now }, deleted: { booleanValue: false } } }),
  });
  expect(res.status).toBe(200);
}

const str = (stringValue: string) => ({ stringValue });
const box = (page: Page) => page.getByRole('searchbox', { name: /Search verses/ });

test.describe('search', () => {
  test('reference jump, phrase search, Strong numbers, notes and marks, recents', async ({ page }) => {
    test.setTimeout(120_000);
    const name = uniqueName('Search Tester');
    const { uid } = await signIn(page, name);

    const token = `zebracorn${Date.now().toString(36)}`;
    await adminCreate(uid, 'notes', `note-${token}`, {
      kind: str('free'),
      title: str(`Sermon on ${token}`),
      bodyMd: str('Walk **humbly** with your God.'),
      tags: { arrayValue: { values: [str('church')] } },
    });
    await adminCreate(uid, 'highlights', `hl-${token}`, {
      verseStart: { integerValue: '19119105' },
      verseEnd: { integerValue: '19119105' },
      color: str('green'),
    });

    // Header search icon -> /search
    await page.getByRole('link', { name: 'Search' }).first().click();
    await expect(page).toHaveURL(/\/search$/);
    await expect(page.getByRole('heading', { name: 'Search', level: 1 })).toBeVisible();

    // 1. Reference jump: instant, no database needed.
    await box(page).fill('rom 8 28');
    const jump = page.getByRole('link', { name: /Go to Romans 8:28/ });
    await expect(jump).toBeVisible();
    await jump.click();
    await expect(page).toHaveURL(/\/read\/rom\/8\?v=28$/);

    // 2. Full text phrase: "lamp to my feet" -> Psalms 119:105, matches highlighted.
    await page.goto('/search?q=%22lamp%20to%20my%20feet%22');
    await expect(box(page)).toHaveValue('"lamp to my feet"');
    const hit = page.getByRole('link', { name: /Psalms 119:105/ }).first();
    await expect(hit).toBeVisible({ timeout: 45_000 });
    await expect(hit.locator('mark').first()).toBeVisible();
    await expect(hit).toHaveAttribute('href', /\/read\/ps\/119\?v=105$/);
    // The same words unquoted also find it, and the url follows the query.
    await box(page).fill('lamp feet');
    await expect(page.getByRole('link', { name: /Psalms 119:105/ }).first()).toBeVisible();
    await expect(page).toHaveURL(/q=lamp(\+|%20)feet/);

    // 3. Strong's G26: the lexicon entry and its occurrences.
    await box(page).fill('G26');
    const entry = page.getByRole('region', { name: "Strong's G26" });
    await expect(entry).toBeVisible();
    await expect(entry).toContainText('ἀγάπη');
    await expect(entry).toContainText(/\d+ verses/);
    await expect(page.getByRole('region', { name: 'Occurrences' }).getByRole('link').first()).toBeVisible();
    // lowercase works too, and a lemma search offers the word
    await box(page).fill('agape');
    await expect(page.getByRole('region', { name: 'Words' }).getByRole('button', { name: /G26/ })).toBeVisible();

    // 4. Notes and marks come from the user's own data.
    await box(page).fill(token);
    const noteLink = page.getByRole('region', { name: 'Notes' }).getByRole('link', { name: new RegExp(token) });
    await expect(noteLink).toBeVisible();
    await expect(noteLink).toHaveAttribute('href', `/notes/note-${token}`);
    await box(page).fill('lamp');
    const marks = page.getByRole('region', { name: 'Marks' });
    await expect(marks.getByRole('link', { name: /Psalms 119:105/ })).toBeVisible();
    await expect(marks).toContainText('Highlight');

    // 5. Tabs narrow the results, and nothing found says so.
    await page.getByRole('tab', { name: 'Notes' }).click();
    await expect(page.getByRole('region', { name: 'Verses' })).toHaveCount(0);
    await page.getByRole('tab', { name: 'All' }).click();
    await box(page).fill('qqqxzxzx');
    await expect(page.getByText(/No results for/)).toBeVisible();

    // 6. Recent searches are remembered per device after a result was opened.
    await box(page).fill('lamp feet');
    await page.getByRole('link', { name: /Psalms 119:105/ }).first().click();
    await expect(page).toHaveURL(/\/read\/ps\/119/);
    await page.goto('/search');
    await expect(page.getByRole('region', { name: 'Recent searches' }).getByRole('button', { name: 'lamp feet' })).toBeVisible();
  });

  test('scope filter and keyboard navigation', async ({ page }) => {
    await signIn(page, uniqueName('Search Keys'));
    await page.goto('/search');
    await box(page).fill('beginning');
    await page.getByRole('tab', { name: 'Verses' }).click();
    await expect(page.getByRole('region', { name: 'Verses' }).getByRole('link').first()).toBeVisible({ timeout: 45_000 });

    // New Testament only: no Genesis results.
    await page.getByLabel('Limit to').selectOption('nt');
    await expect(page.getByRole('region', { name: 'Verses' }).getByRole('link', { name: /^Genesis/ })).toHaveCount(0);
    await expect(page.getByRole('region', { name: 'Verses' }).getByRole('link').first()).toBeVisible();
    await page.getByLabel('Limit to').selectOption('book:1');
    await expect(page.getByRole('region', { name: 'Verses' }).getByRole('link', { name: /^Genesis 1:1/ })).toBeVisible();

    // Keyboard: arrow down into the results, Enter opens.
    await box(page).focus();
    await page.keyboard.press('ArrowDown');
    await expect(page.getByRole('region', { name: 'Verses' }).getByRole('link').first()).toBeFocused();
    await page.keyboard.press('ArrowUp');
    await expect(box(page)).toBeFocused();
    await page.keyboard.press('ArrowDown');
    await page.keyboard.press('Enter');
    await expect(page).toHaveURL(/\/read\/gen\//);
  });

  test('verse results paginate', async ({ page }) => {
    await signIn(page, uniqueName('Search Pages'));
    await page.goto('/search?q=the');
    const links = page.getByRole('region', { name: 'Verses' }).getByRole('link');
    await expect(links.first()).toBeVisible({ timeout: 45_000 });
    await expect(links).toHaveCount(40);
    await page.getByRole('button', { name: 'Show more verses' }).click();
    await expect(links).toHaveCount(80);
  });

  // Phone screenshots for docs: `SHOTS=1 npm run e2e:full -- e2e/search.spec.ts -g screenshots`
  test('screenshots (phone)', async ({ browser }) => {
    test.skip(!process.env.SHOTS, 'set SHOTS=1 to write web/docs/search-*.png');
    test.setTimeout(120_000);
    const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true });
    const page = await ctx.newPage();
    const { uid } = await signIn(page, uniqueName('Shots'));
    await adminCreate(uid, 'notes', 'shot-note', {
      kind: str('free'),
      title: str('Love one another'),
      bodyMd: str('Notes from Sunday: the greatest of these is love.'),
      tags: { arrayValue: { values: [str('sermon')] } },
    });
    await adminCreate(uid, 'highlights', 'shot-hl', { verseStart: { integerValue: '43003016' }, verseEnd: { integerValue: '43003016' }, color: str('yellow') });
    const shot = (n: string) => page.screenshot({ path: `docs/search-${n}.png` });
    await page.goto('/search');
    await expect(page.getByRole('searchbox')).toBeVisible();
    await shot('empty');
    await page.goto('/search?q=love');
    await expect(page.getByRole('region', { name: 'Verses' }).getByRole('link').first()).toBeVisible({ timeout: 60_000 });
    await expect(page.getByRole('region', { name: 'Notes' })).toBeVisible();
    await shot('results');
    await page.goto('/search?q=G26');
    await expect(page.getByRole('region', { name: "Strong's G26" })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Occurrences' })).toBeVisible();
    await shot('strongs');
    await page.goto('/search?q=rom%208%2028');
    await expect(page.getByRole('link', { name: /Go to Romans 8:28/ })).toBeVisible();
    await page.waitForTimeout(800);
    await shot('reference');
    await ctx.close();
  });
});

