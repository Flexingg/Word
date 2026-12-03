import { expect, test } from '@playwright/test';
import { adminDoc, goTab, openAccountMenu, signIn, uniqueName } from './helpers';

test.describe('app shell', () => {
  test('tabs, menu routes, lazy features and the reader/content pipeline', async ({ page }) => {
    const name = uniqueName('Shell Tester');
    await signIn(page, name);

    // Today is the home tab with the five-tab nav island.
    const nav = page.getByRole('navigation', { name: 'Main' });
    await expect(nav.getByRole('link')).toHaveText(['Today', 'Read', 'Listen', 'Notes', 'Plans']);
    await expect(page.getByRole('heading', { name: /Good|Peace/ })).toBeVisible();
    await expect(nav.getByRole('link', { name: 'Today' })).toHaveAttribute('aria-current', 'page');

    // Each tab loads its (lazy) feature placeholder.
    await goTab(page, 'Listen');
    await expect(page.getByRole('heading', { name: 'Listen', level: 1 })).toBeVisible();
    await expect(page.getByText('Coming soon')).toBeVisible();
    await goTab(page, 'Plans');
    await expect(page.getByRole('heading', { name: 'Plans', level: 1 })).toBeVisible();
    await goTab(page, 'Notes');
    await expect(page.getByRole('heading', { name: 'Notes', level: 1 })).toBeVisible();

    // Read redirects to the last position (Genesis 1 by default) and renders real content from /content.
    await goTab(page, 'Read');
    await expect(page).toHaveURL(/\/read\/gen\/1$/);
    await expect(page.getByRole('heading', { name: 'Genesis 1', level: 1 })).toBeVisible();
    await expect(page.getByTestId('chapter-text')).toContainText('In the beginning');
    // Aliases and numeric ids resolve in the route param; next chapter navigates.
    await page.getByRole('link', { name: 'Next chapter' }).click();
    await expect(page).toHaveURL(/\/read\/gen\/2$/);
    await page.goto('/read/jn/3');
    await expect(page.getByTestId('chapter-text')).toContainText('For God so loved the world');
    await page.goto('/read/nonsense/1');
    await expect(page).toHaveURL(/\/read\/gen\/1$/);

    // Header menu reaches Prayer, Progress, Search and Settings.
    for (const [item, heading] of [['Prayer', 'Prayer'], ['Progress', 'Progress'], ['Search', 'Search'], ['Settings', 'Settings']] as const) {
      await openAccountMenu(page);
      await page.getByRole('menuitem', { name: item }).click();
      await expect(page.getByRole('heading', { name: heading, level: 1 })).toBeVisible();
    }
    await page.getByRole('link', { name: 'Search' }).first().click();
    await expect(page).toHaveURL(/\/search$/);

    // Unknown routes go home.
    await page.goto('/definitely/not/a/page');
    await expect(page).toHaveURL(/\/$/);
  });

  test('reading position follows the reader and persists to settings', async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('Position Tester'));
    await page.goto('/read/ps/23');
    await expect(page.getByTestId('chapter-text')).toContainText('shepherd');
    await expect.poll(async () => (await adminDoc(`users/${uid}/apps/word`)).fields?.readerPosition?.mapValue.fields.book.integerValue, { timeout: 8000 }).toBe('19');
    // /read now resumes there.
    await page.goto('/read');
    await expect(page).toHaveURL(/\/read\/ps\/23$/);
  });

  test('theme setting applies and survives a reload (and is stored in the settings doc)', async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('Theme Tester'));
    await page.goto('/settings');
    await page.getByRole('radio', { name: 'AMOLED' }).click();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'amoled');
    await expect.poll(async () => (await adminDoc(`users/${uid}/apps/word`)).fields?.appearance?.mapValue.fields.theme.stringValue).toBe('amoled');
    await page.getByRole('radio', { name: 'Light' }).click();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'light');
    const bg = await page.evaluate(() => getComputedStyle(document.body).backgroundColor);
    expect(bg).toBe('rgb(251, 248, 241)'); // parchment
    await page.reload();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'light');
    await page.getByRole('radio', { name: 'AMOLED' }).click();
    expect(await page.evaluate(() => getComputedStyle(document.body).backgroundColor)).toBe('rgb(0, 0, 0)');
  });

  test('phone layout: floating nav island, no horizontal scroll; wide layout: side rail', async ({ page }) => {
    await signIn(page, uniqueName('Layout Tester'));
    await page.setViewportSize({ width: 390, height: 844 });
    for (const path of ['/', '/read/john/3', '/notes', '/settings']) {
      await page.goto(path);
      await expect(page.getByRole('navigation', { name: 'Main' })).toBeVisible();
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow, `horizontal overflow on ${path}`).toBeLessThanOrEqual(0);
    }
    const phone = (await page.getByRole('navigation', { name: 'Main' }).boundingBox())!;
    expect(phone.y + phone.height).toBeGreaterThan(844 - 40); // docked to the bottom
    expect(phone.width).toBeGreaterThan(300);

    await page.setViewportSize({ width: 1280, height: 800 });
    await page.goto('/');
    const rail = (await page.getByRole('navigation', { name: 'Main' }).boundingBox())!;
    expect(rail.x).toBeLessThan(40);
    expect(rail.height).toBeGreaterThan(rail.width);
  });

  test('shared stores: sheets (swipe/escape to close), toasts and the player stub', async ({ page }) => {
    await signIn(page, uniqueName('Store Tester'));
    await page.evaluate(() => {
      const w = (window as any).__word;
      w.openSheet({ id: 'demo', title: 'Demo sheet', content: 'hello from a sheet' });
    });
    const dialog = page.getByRole('dialog', { name: 'Demo sheet' });
    await expect(dialog).toBeVisible();
    await expect(dialog).toContainText('hello from a sheet');
    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);

    // swipe down on the handle closes it
    await page.evaluate(() => (window as any).__word.openSheet({ id: 'swipe', title: 'Swipe me', content: 'x' }));
    const sheet = page.getByRole('dialog', { name: 'Swipe me' });
    await expect(sheet).toBeVisible();
    await page.waitForTimeout(400);
    const box = (await sheet.boundingBox())!;
    await page.mouse.move(box.x + box.width / 2, box.y + 10);
    await page.mouse.down();
    await page.mouse.move(box.x + box.width / 2, box.y + 200, { steps: 8 });
    await page.mouse.up();
    await expect(sheet).toHaveCount(0);

    await page.evaluate(() => (window as any).__word.toast('Saved to Word', { kind: 'success' }));
    await expect(page.getByRole('status').filter({ hasText: 'Saved to Word' })).toBeVisible();

    await page.evaluate(() => (window as any).__word.player.play({ book: 43, chapter: 3 }, 16));
    const st = await page.evaluate(() => (window as any).__word.player.get());
    expect(st.chapter).toEqual({ book: 43, chapter: 3 });
    expect(st.verse).toBe(16);
    await expect(page.getByTestId('mini-player-slot')).toBeAttached();
  });
});
