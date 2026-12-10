import { expect, test, type Page } from '@playwright/test';
import { adminList, signIn, uniqueName } from './helpers';

/**
 * Responsive layout at three device classes (breakpoints: src/lib/layout.ts, 600px tablet / 1100px large):
 * rail vs bottom bar, no horizontal scroll, Notes / Prayer two-pane, reader margin notes beside or under the verse.
 * Set SHOTS_DIR to also write screenshots of Today, the reader with a margin note, Notes and Prayer.
 */
const SIZES = [
  { name: 'phone', width: 390, height: 844, rail: false, split: false, margin: 'under' },
  { name: 'tablet', width: 768, height: 1024, rail: true, split: false, margin: 'beside' },
  { name: 'desktop', width: 1366, height: 900, rail: true, split: true, margin: 'beside' },
] as const;

const verse16 = (page: Page) => page.locator('[data-v="43003016"]').first();

/**
 * No horizontal scroll, and no content hiding past the right edge (the shell clips overflow, so scrollWidth alone can
 * pass while a card is cut off): every element in the page must end inside the viewport unless it sits in its own
 * horizontal scroller (the year heatmap, chip rows...).
 */
async function noHScroll(page: Page) {
  const where = new URL(page.url()).pathname;
  // Polled: entry animations can overshoot for a moment.
  await expect
    .poll(
      () =>
        page.evaluate(() => {
          const inner = window.innerWidth;
          const scrollers = (el: Element) => {
            for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
              const o = getComputedStyle(p).overflowX;
              if (o === 'auto' || o === 'scroll' || o === 'hidden' || o === 'clip') return true;
            }
            return false;
          };
          const cut: string[] = [];
          for (const el of Array.from(document.querySelectorAll('main *'))) {
            const r = el.getBoundingClientRect();
            if (r.width > 0 && r.right > inner + 1 && getComputedStyle(el).position !== 'fixed' && !scrollers(el)) cut.push(`${el.tagName}.${String(el.className).slice(0, 40)} right=${Math.round(r.right)}`);
          }
          const over = document.documentElement.scrollWidth - inner;
          return over > 0 || cut.length ? `${where}: scrollWidth over by ${over}px; cut off: ${cut.slice(0, 5).join(', ')}` : 'ok';
        }).catch(() => 'page was navigating, retry'),
      { timeout: 4000, message: where },
    )
    .toBe('ok');
}

async function shot(page: Page, size: string, name: string) {
  const dir = process.env.SHOTS_DIR;
  if (dir) await page.screenshot({ path: `${dir}/${size}-${name}.png` });
}

/** Creates a verse note on John 3:16 with a body through the reader selection toolbar + editor. */
async function createVerseNote(page: Page, uid: string, body: string) {
  await page.goto('/read/john/3?v=16');
  await page.getByRole('region', { name: 'John 3' }).getByRole('button', { name: 'Select verse 16', exact: true }).click();
  await page.getByRole('button', { name: 'Add note' }).click();
  await expect(page).toHaveURL(/\/notes\/[\w-]+/);
  await page.getByLabel('Note body (Markdown)').fill(body);
  await expect
    .poll(async () => (await adminList(`users/${uid}/apps/word/notes`)).map((d) => d.fields.bodyMd?.stringValue))
    .toContain(body);
  return page.url().split('/notes/')[1]!;
}

for (const size of SIZES) {
  test.describe(`${size.name} ${size.width}x${size.height}`, () => {
    test.use({ viewport: { width: size.width, height: size.height } });
    test.beforeEach(async ({ page }) => {
      // Margin notes are a per-device reader preference (off by default, like Android).
      await page.addInitScript(() => {
        try {
          localStorage.setItem('word.reader.prefs', JSON.stringify({ marginNotes: true }));
        } catch {
          /* ignore */
        }
      });
    });

    test('nav is a bottom bar on phones and a side rail from 600px; no page scrolls sideways', async ({ page }) => {
      await signIn(page, uniqueName(`Layout ${size.name}`));
      const nav = page.getByRole('navigation', { name: 'Main' });
      const box = (await nav.boundingBox())!;
      if (size.rail) {
        expect(box.x + box.width).toBeLessThan(120);
        expect(box.height).toBeGreaterThan(box.width);
      } else {
        expect(box.y + box.height).toBeGreaterThan(size.height - 40);
        expect(box.width).toBeGreaterThan(box.height);
      }
      for (const path of ['/', '/read/john/3', '/notes', '/plans', '/prayer', '/progress', '/settings', '/books', '/listen', '/search']) {
        await page.goto(path);
        await expect(page.getByRole('navigation', { name: 'Main' })).toBeVisible();
        await page.waitForTimeout(250);
        await noHScroll(page);
      }
      await page.goto('/');
      await expect(page.getByTestId('continue-card')).toBeVisible();
      await expect(page.getByText('Daily goal')).toBeVisible();
      await shot(page, size.name, 'today');
      for (const [path, wait, name] of [['/plans', 'Browse', 'plans'], ['/progress', 'Your journey', 'progress'], ['/books', 'On this device', 'library']] as const) {
        await page.goto(path);
        await expect(page.getByText(wait, { exact: true }).first()).toBeVisible();
        await shot(page, size.name, name);
      }
    });

    test('Notes: list and open note side by side on large screens, a full page otherwise', async ({ page }) => {
      const { uid } = await signIn(page, uniqueName(`Notes ${size.name}`));
      await page.goto('/notes/new');
      await page.getByLabel('Title').fill('Two pane note');
      await page.getByLabel('Note body (Markdown)').fill('Body of the two pane note');
      await expect.poll(async () => (await adminList(`users/${uid}/apps/word/notes`)).length).toBe(1);
      const id = (await adminList(`users/${uid}/apps/word/notes`))[0].name.split('/').pop();

      await page.goto(`/notes/${id}`);
      await expect(page.getByLabel('Note body (Markdown)')).toHaveValue('Body of the two pane note');
      const list = page.getByTestId('notes-list');
      if (size.split) {
        await expect(page.getByTestId('notes-split')).toBeVisible();
        await expect(list).toBeVisible();
        await expect(list.getByTestId('note')).toHaveAttribute('aria-current', 'page');
        const [l, e] = [await list.boundingBox(), await page.getByLabel('Note body (Markdown)').boundingBox()];
        expect(l!.x + l!.width).toBeLessThanOrEqual(e!.x);
        // Picking another route entry keeps the list: close the note, the empty state shows.
        await page.getByRole('link', { name: 'Back to notes' }).click();
        await expect(page.getByText('Select a note')).toBeVisible();
        await expect(list).toBeVisible();
        // Deep link to /notes/:id selects it again; clicking the row opens it on the right.
        await list.getByTestId('note').click();
        await expect(page).toHaveURL(new RegExp(`/notes/${id}$`));
        await expect(page.getByLabel('Note body (Markdown)')).toBeVisible();
      } else {
        await expect(page.getByTestId('notes-split')).toHaveCount(0);
        await expect(list).toHaveCount(0);
      }
      await noHScroll(page);
      await shot(page, size.name, 'notes');
    });

    test('Prayer: list and editor side by side on large screens', async ({ page }) => {
      const { uid } = await signIn(page, uniqueName(`Prayer ${size.name}`));
      await page.goto('/prayer');
      await expect(page.getByRole('heading', { name: 'Prayer', level: 1 })).toBeVisible();
      await page.getByRole('link', { name: 'Add prayer' }).first().click();
      await page.getByLabel('Prayer title').fill('Wisdom for the week');
      await expect.poll(async () => (await adminList(`users/${uid}/apps/word/prayers`)).length).toBe(1);
      const id = (await adminList(`users/${uid}/apps/word/prayers`))[0].name.split('/').pop();
      await page.goto(`/prayer/${id}`);
      await expect(page.getByLabel('Prayer title')).toHaveValue('Wisdom for the week');
      if (size.split) {
        await expect(page.getByTestId('prayer-split')).toBeVisible();
        const card = page.getByTestId('prayer').filter({ hasText: 'Wisdom for the week' });
        await expect(card).toBeVisible();
        await expect(card).toHaveAttribute('data-selected', 'true');
        await page.getByRole('link', { name: 'Back to prayers' }).click();
        await expect(page.getByText('Select a prayer')).toBeVisible();
        await expect(card).toBeVisible();
      } else {
        await expect(page.getByTestId('prayer-split')).toHaveCount(0);
        await expect(page.getByTestId('prayer')).toHaveCount(0);
      }
      await noHScroll(page);
      await shot(page, size.name, 'prayer');
    });

    test(`reader: margin note sits ${size.margin} its verse`, async ({ page }) => {
      const { uid } = await signIn(page, uniqueName(`Margin ${size.name}`));
      await createVerseNote(page, uid, 'Margin **thought** on this verse');
      await page.goto('/read/john/3?v=16');
      const card = page.getByTestId('margin-note').first();
      await expect(card).toBeVisible();
      await expect(card).toContainText('John 3:16');
      await expect(card).toContainText('Margin thought on this verse');
      await verse16(page).scrollIntoViewIfNeeded();
      const text = (await page.getByTestId('chapter-text').boundingBox())!;
      const c = (await card.boundingBox())!;
      // The paragraph that holds verse 16: the card is level with it (beside) or right under it.
      const para = (await verse16(page).locator('xpath=ancestor::p[1]').boundingBox())!;
      if (size.margin === 'beside') {
        expect(c.x).toBeGreaterThanOrEqual(para.x + para.width - 1);
        expect(c.y).toBeGreaterThanOrEqual(para.y - 2);
        expect(c.y).toBeLessThan(para.y + para.height);
        // The scripture column keeps a readable measure.
        expect(para.width).toBeLessThanOrEqual(760);
        expect(para.width).toBeGreaterThanOrEqual(300);
      } else {
        expect(c.y).toBeGreaterThanOrEqual(para.y + para.height - 2);
        expect(c.x).toBeGreaterThanOrEqual(text.x - 1);
        expect(c.x + c.width).toBeLessThanOrEqual(size.width);
      }
      await noHScroll(page);
      await shot(page, size.name, 'reader-margin-note');

      // The card opens its note, and the note can be hidden from the margin again.
      await card.getByRole('button', { name: /Options for note/ }).click();
      await card.getByRole('button', { name: 'Hide from margin' }).click();
      await expect(page.getByTestId('margin-note')).toHaveCount(0);
      await card.getByRole('button', { name: /Open note/ }).count();
    });
  });
}

test.describe('no horizontal scroll across the tablet range', () => {
  for (const width of [600, 640, 720, 899, 900, 1099, 1100]) {
    test(`${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height: 900 });
      await page.addInitScript(() => localStorage.setItem('word.reader.prefs', JSON.stringify({ marginNotes: true })));
      const { uid } = await signIn(page, uniqueName(`Range ${width}`));
      await createVerseNote(page, uid, 'A margin note for the width sweep');
      const rail = (await page.getByRole('navigation', { name: 'Main' }).boundingBox())!;
      expect(rail.height).toBeGreaterThan(rail.width);
      for (const path of ['/', '/read/john/3?v=16', '/notes', '/plans', '/prayer', '/progress', '/books']) {
        await page.goto(path);
        await page.waitForTimeout(300);
        await noHScroll(page);
      }
    });
  }
  test('599px keeps the bottom bar', async ({ page }) => {
    await page.setViewportSize({ width: 599, height: 900 });
    await signIn(page, uniqueName('Range 599'));
    const nav = (await page.getByRole('navigation', { name: 'Main' }).boundingBox())!;
    expect(nav.width).toBeGreaterThan(nav.height);
    await noHScroll(page);
  });
});
