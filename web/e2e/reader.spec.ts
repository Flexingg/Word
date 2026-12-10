import { expect, test, type Page } from '@playwright/test';
import { adminDoc, adminList, signIn, uniqueName } from './helpers';

const verse = (page: Page, v: number) => page.locator(`[data-v="${43003000 + v}"]`).first();
const number = (page: Page, v: number) => page.getByRole('region', { name: 'John 3' }).getByRole('button', { name: `Select verse ${v}`, exact: true });

/**
 * Waits until the reader has stopped moving by itself: John 3 opens at its top, the previous chapter is added above it (the
 * page jumps by that chapter's height to keep John 3 in place) and only then is the page still. Clicking during that jump
 * makes the browser scroll the sticky header link into view, which moves the page and so the chapter in view.
 */
async function settled(page: Page) {
  await expect(page.getByRole('region', { name: 'John 2' })).toBeAttached({ timeout: 30_000 });
  let last = -1;
  await expect
    .poll(async () => {
      const y = await page.evaluate(() => Math.round(window.scrollY));
      const still = y === last;
      last = y;
      return still;
    }, { intervals: [400], timeout: 30_000 })
    .toBe(true);
}

async function openJohn3(page: Page, name: string, query = '') {
  const user = await signIn(page, uniqueName(name));
  await page.goto(`/read/john/3${query}`);
  await expect(page.getByTestId('reader-reference')).toHaveText('John 3');
  await expect(number(page, 16)).toBeVisible();
  return user;
}

test('opens John 3 at verse 16 and shows headings, footnotes and supplied words', async ({ page }) => {
  await openJohn3(page, 'Reader open', '?v=16');
  await expect(number(page, 16)).toBeInViewport();
  await expect(page.getByRole('heading', { name: 'Jesus and Nicodemus' })).toBeAttached();
  await expect(page.getByRole('button', { name: 'Footnote a' }).first()).toBeAttached();
  await expect(page.locator('i').first()).toBeAttached();
  // It starts to flow into the next chapter without a click.
  await expect(page.getByRole('region', { name: 'John 4' })).toBeAttached();
  // A footnote marker opens a small popover.
  const marker = page.getByRole('region', { name: 'John 3' }).getByRole('button', { name: 'Footnote a' }).first();
  await marker.evaluate((el) => el.scrollIntoView({ block: 'center' }));
  await marker.click();
  await expect(page.getByRole('dialog', { name: 'Footnote a' })).toContainText('born from above');
});

test('tapping a Strong\'s word opens the lexicon sheet with occurrences', async ({ page }) => {
  await openJohn3(page, 'Reader lexicon', '?v=16');
  await verse(page, 16).locator('[data-s="G25"]').first().click();
  const entry = page.getByTestId('lexicon-entry');
  await expect(entry).toBeVisible();
  await expect(entry).toContainText('G25');
  await expect(entry).toContainText('agap');
  await entry.getByRole('button', { name: /See every occurrence/ }).click();
  const list = entry.getByRole('list', { name: 'Occurrences' }).or(page.getByLabel('Occurrences'));
  await expect(list.getByRole('link').first()).toBeVisible();
  await list.getByRole('link').first().click();
  await expect(page).toHaveURL(/\/read\//);
  await expect(page.getByTestId('lexicon-entry')).toHaveCount(0);
});

test('highlighting a verse persists and can be removed', async ({ page }) => {
  const { uid } = await openJohn3(page, 'Reader highlight', '?v=16');
  await number(page, 16).click();
  await expect(page.getByRole('toolbar', { name: 'Verse actions' })).toBeVisible();
  await page.getByRole('button', { name: 'Highlight', exact: true }).click();
  await page.getByRole('button', { name: 'Highlight yellow' }).click();
  await expect(verse(page, 16)).toHaveAttribute('data-hl', 'yellow');
  await expect(page.getByRole('toolbar', { name: 'Verse actions' })).toHaveCount(0);

  await expect
    .poll(async () => {
      const docs = await adminList(`users/${uid}/apps/word/highlights`);
      return docs
        .map((d) => d.fields)
        .filter((f) => !f.deleted?.booleanValue)
        .map((f) => `${f.verseStart.integerValue}-${f.verseEnd.integerValue}-${f.color.stringValue}`);
    })
    .toEqual(['43003016-43003016-yellow']);

  await number(page, 16).click();
  await page.getByRole('button', { name: 'Highlight', exact: true }).click();
  await page.getByRole('button', { name: 'Remove highlight' }).click();
  await expect(verse(page, 16)).not.toHaveAttribute('data-hl', /.+/);
});

test('bookmarks a verse range with shift-click and toggles it off', async ({ page }) => {
  const { uid } = await openJohn3(page, 'Reader bookmark', '?v=16');
  await number(page, 16).click();
  await number(page, 18).click({ modifiers: ['Shift'] });
  await expect(page.getByRole('toolbar', { name: 'Verse actions' })).toContainText('John 3:16-18');
  await page.getByRole('button', { name: 'Bookmark', exact: true }).click();
  for (const v of [16, 17, 18]) {
    await expect.poll(async () => (await adminDoc(`users/${uid}/apps/word/bookmarks/${43003000 + v}`)).status).toBe(200);
  }
  await number(page, 17).click();
  await expect(page.getByRole('button', { name: 'Remove bookmark' })).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(page.getByRole('toolbar', { name: 'Verse actions' })).toHaveCount(0);
});

test('a verse note is created from the selection and opens in the notes editor', async ({ page }) => {
  const { uid } = await openJohn3(page, 'Reader note', '?v=16');
  await number(page, 16).click();
  await page.getByRole('button', { name: 'Add note' }).click();
  await expect(page).toHaveURL(/\/notes\/[\w-]+/);
  await expect
    .poll(async () => {
      const docs = await adminList(`users/${uid}/apps/word/notes`);
      return docs.map((d) => `${d.fields.kind.stringValue}:${d.fields.anchorStart?.integerValue}:${d.fields.anchorEnd?.integerValue}`);
    })
    .toEqual(['verse:43003016:43003016']);
});

test('cross references sheet lists verses with previews', async ({ page }) => {
  await openJohn3(page, 'Reader xrefs', '?v=16');
  await number(page, 16).click();
  await page.getByRole('button', { name: 'More actions' }).click();
  await page.getByRole('button', { name: 'Cross references' }).click();
  const list = page.getByRole('list', { name: 'Cross references' });
  await expect(list.getByRole('link').first()).toBeVisible();
  await expect(list.getByRole('link').first()).not.toContainText('…', { timeout: 10_000 });
});

test('next chapter, the picker and keyboard shortcuts navigate', async ({ page }) => {
  await openJohn3(page, 'Reader nav');
  await settled(page);
  await page.getByRole('link', { name: 'Next chapter' }).click();
  await expect(page.getByTestId('reader-reference')).toHaveText('John 4');
  await expect(page).toHaveURL(/\/read\/john\/4$/);
  await page.keyboard.press('ArrowLeft');
  await expect(page.getByTestId('reader-reference')).toHaveText('John 3');

  await page.getByRole('button', { name: /choose book and chapter/ }).click();
  await page.getByRole('tab', { name: 'Old Testament' }).click();
  await page.getByRole('button', { name: /^Psalms/ }).click();
  await page.getByRole('button', { name: 'Psalms 23', exact: true }).click();
  await expect(page.getByTestId('reader-reference')).toHaveText('Psalms 23');
  await expect(page).toHaveURL(/\/read\/ps\/23$/);
});

test('follow-along highlights the verse being read and scrolls to it', async ({ page }) => {
  await openJohn3(page, 'Reader follow');
  const setPlayer = (verseNo: number) =>
    page.evaluate((v) => {
      const w = window as unknown as { __word: { player: { set(p: object): void } } };
      w.__word.player.set({ status: 'playing', playing: true, chapter: { book: 43, chapter: 3 }, verse: v });
    }, verseNo);
  await setPlayer(5);
  await expect(verse(page, 5)).toHaveAttribute('data-playing', 'true');
  await setPlayer(30);
  await expect(verse(page, 30)).toHaveAttribute('data-playing', 'true');
  await expect(verse(page, 5)).not.toHaveAttribute('data-playing', 'true');
  await expect(number(page, 30)).toBeInViewport({ timeout: 12_000 });
  // Tapping a verse while following along seeks instead of selecting.
  await verse(page, 30).locator('[data-s]').first().click();
  await expect(page.getByTestId('lexicon-entry')).toHaveCount(0);
  await page.evaluate(() => {
    const w = window as unknown as { __word: { player: { set(p: object): void } } };
    w.__word.player.set({ status: 'paused', playing: false });
  });
  await expect(verse(page, 30)).not.toHaveAttribute('data-playing', 'true');
});

test('listen from here starts the player at the selected verse', async ({ page }) => {
  await openJohn3(page, 'Reader listen', '?v=16');
  await number(page, 16).click();
  await page.getByRole('button', { name: 'More actions' }).click();
  await page.getByRole('button', { name: 'Listen from here' }).click();
  // The real audio engine loads the chapter first, then reports the verse it starts from.
  const state = () =>
    page.evaluate(() => {
      const w = window as unknown as { __word: { player: { get(): { chapter: unknown; verse: number | null } } } };
      return w.__word.player.get();
    });
  await expect.poll(async () => (await state()).chapter, { timeout: 15_000 }).toEqual({ book: 43, chapter: 3 });
  await expect.poll(async () => (await state()).verse, { timeout: 15_000 }).toBe(16);
});

// Phone screenshots for docs/: `READER_SHOTS=1 ... playwright test e2e/reader.spec.ts -g screenshots`
test('screenshots', async ({ browser }) => {
  test.skip(!process.env.READER_SHOTS, 'set READER_SHOTS=1 to refresh docs/reader-*.png');
  const name = uniqueName('Reader shots');
  for (const scheme of ['dark', 'light'] as const) {
    const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, colorScheme: scheme, baseURL: test.info().project.use.baseURL });
    const page = await ctx.newPage();
    await signIn(page, name);
    await page.goto('/read/john/3?v=16');
    await expect(number(page, 16)).toBeInViewport();
    await page.waitForTimeout(2200);
    await page.screenshot({ path: `docs/reader-${scheme}.png` });
    if (scheme === 'dark') {
      await verse(page, 16).locator('[data-s="G25"]').first().click();
      await expect(page.getByTestId('lexicon-entry')).toBeVisible();
      await page.waitForTimeout(600);
      await page.screenshot({ path: 'docs/reader-lexicon.png' });
      await page.keyboard.press('Escape');
      await expect(page.getByTestId('lexicon-entry')).toHaveCount(0);
      await number(page, 16).click();
      await number(page, 17).click();
      await page.getByRole('button', { name: 'Highlight', exact: true }).click();
      await page.getByRole('button', { name: 'Highlight yellow' }).click();
      await number(page, 16).click();
      await number(page, 17).click();
      await page.waitForTimeout(500);
      await page.screenshot({ path: 'docs/reader-selection.png' });
    }
    await ctx.close();
  }
});

// Regression: scrolling used to jump backwards (the shell reset scroll on the reader's own URL updates) and
// scrolling up raced through chapters. Down must only ever move forward; up must walk back one chapter at a time.
test('continuous scroll moves steadily down and back up across chapters', async ({ page }) => {
  await openJohn3(page, 'Reader scroll');
  await page.waitForTimeout(800);
  const state = () =>
    page.evaluate(() => ({ y: window.scrollY, chapter: Number(location.pathname.split('/').pop()), book: location.pathname.split('/')[2] }));
  await page.mouse.move(200, 400);
  let prev = await state();
  for (let i = 0; i < 24; i++) {
    await page.mouse.wheel(0, 400);
    await page.waitForTimeout(120);
    const s = await state();
    expect(s.y, `scrolling down moved back at step ${i}`).toBeGreaterThanOrEqual(prev.y);
    expect(s.book).toBe('john');
    expect(s.chapter).toBeGreaterThanOrEqual(prev.chapter);
    prev = s;
  }
  expect(prev.chapter).toBeGreaterThan(3);
  const seen: string[] = [];
  for (let i = 0; i < 70; i++) {
    await page.mouse.wheel(0, -400);
    await page.waitForTimeout(120);
    const s = await state();
    const key = `${s.book} ${s.chapter}`;
    if (seen[seen.length - 1] !== key) seen.push(key);
  }
  // Every chapter on the way up is visited in order, none skipped: john N .. john 1, then luke 24.
  const johns = seen.filter((k) => k.startsWith('john')).map((k) => Number(k.split(' ')[1]));
  for (let i = 1; i < johns.length; i++) expect(johns[i]).toBe(johns[i - 1]! - 1);
  expect(seen).toContain('john 1');
  expect(seen).toContain('luke 24');
});

// Regression (flaky "next chapter" test): under load the reader showed John 2 / rendered John 1 after "Next chapter" from John 3.
// Causes: (1) a back-extension that was already loading when the navigation started was committed afterwards and kept
// adding chapters (John 2, John 1 ...) to the stale window; (2) the header kept showing the chapter in the OLD window
// until the new chapter had loaded, so Next/ArrowLeft acted on the wrong chapter; (3) the scroll to the target was dropped
// when React had not rendered it yet. CPU throttling and a slow chapter fetch make all three deterministic.
test.describe("navigation under load", () => {
  async function throttled(page: Page, rate: number) {
    const cdp = await page.context().newCDPSession(page);
    await cdp.send("Emulation.setCPUThrottlingRate", { rate });
  }
  const domClick = (page: Page, name: string) =>
    page
      .getByRole("link", { name })
      .evaluate((el) => (el as HTMLElement).click());
  const regions = (page: Page) =>
    page
      .getByRole("region", { name: /^John \d+$/ })
      .evaluateAll((els) => els.map((e) => e.getAttribute("aria-label")));

  test("Next chapter during a slow load shows the target at once and drops stale extensions", async ({
    page,
  }) => {
    test.setTimeout(120_000);
    await signIn(page, uniqueName("Reader slow"));
    await throttled(page, 4);
    // John 4 is slow; everything else is fast, so the window keeps extending backwards (John 2, John 1) meanwhile.
    await page.route(/\/content\/chapters\/43\/4\.json/, async (route) => {
      await new Promise((r) => setTimeout(r, 2500));
      await route.continue();
    });
    await page.goto("/read/john/3");
    await expect(page.getByTestId("reader-reference")).toHaveText("John 3", {
      timeout: 30_000,
    });
    await domClick(page, "Next chapter"); // deliberately while the first back-extension is still in flight
    // The header follows the navigation immediately, long before John 4 can have loaded.
    await expect(page.getByTestId("reader-reference")).toHaveText("John 4", {
      timeout: 2000,
    });
    await expect(page).toHaveURL(/\/read\/john\/4$/);
    await expect(page.getByRole("region", { name: "John 4" })).toBeAttached({
      timeout: 30_000,
    });
    await page.waitForTimeout(2000);
    await expect(page.getByTestId("reader-reference")).toHaveText("John 4");
    // The old window (John 1-3) must not have been extended or kept: only chapters around John 4 remain.
    const labels = await regions(page);
    expect(labels).not.toContain("John 1");
    expect(labels).not.toContain("John 2");
    // ArrowLeft goes to the chapter before the one shown.
    await page.keyboard.press("ArrowLeft");
    await expect(page.getByTestId("reader-reference")).toHaveText("John 3");
    await page.waitForTimeout(1500);
    await expect(page.getByTestId("reader-reference")).toHaveText("John 3");
    await expect(page).toHaveURL(/\/read\/john\/3$/);
  });

  for (const margins of [false, true]) {
    test(`6x CPU throttle${margins ? " with the margin-notes column on" : ""}: Next chapter then ArrowLeft land on John 4 then John 3`, async ({
      page,
    }) => {
      test.setTimeout(120_000);
      if (margins)
        await page.addInitScript(() =>
          localStorage.setItem(
            "word.reader.prefs",
            JSON.stringify({ marginNotes: true }),
          ),
        );
      await signIn(page, uniqueName("Reader cpu"));
      await throttled(page, 6);
      await page.goto("/read/john/3");
      await expect(page.getByTestId("reader-reference")).toHaveText("John 3", {
        timeout: 30_000,
      });
      await settled(page);
      await page.getByRole("link", { name: "Next chapter" }).click();
      await expect(page.getByTestId("reader-reference")).toHaveText("John 4", {
        timeout: 30_000,
      });
      await expect(page.getByRole("region", { name: "John 4" })).toBeAttached({
        timeout: 30_000,
      });
      await page.keyboard.press("ArrowLeft");
      await expect(page.getByTestId("reader-reference")).toHaveText("John 3", {
        timeout: 30_000,
      });
      await page.waitForTimeout(1500);
      await expect(page.getByTestId("reader-reference")).toHaveText("John 3");
      expect((await regions(page)).length).toBeLessThanOrEqual(7);
    });
  }
});

// ---- parity extras: selection toolbar at 390px, verse image, chapter / book notes sheets ----------------------------------

test.describe("phone width", () => {
  test.use({ viewport: { width: 390, height: 844 } });

  test("the selection toolbar fits at 390px and keeps secondary actions in More", async ({
    page,
  }) => {
    await openJohn3(page, "Reader toolbar", "?v=16");
    await number(page, 16).click();
    const bar = page.getByRole("toolbar", { name: "Verse actions" });
    await expect(bar).toBeVisible();
    const fits = await bar.evaluate((el) => {
      const r = el.getBoundingClientRect();
      const buttons = Array.from(el.querySelectorAll("button")).map((b) =>
        b.getBoundingClientRect(),
      );
      return {
        pageScroll: document.documentElement.scrollWidth <= window.innerWidth,
        inside: r.left >= 0 && r.right <= window.innerWidth,
        buttonsInside: buttons.every(
          (b) => b.left >= r.left - 1 && b.right <= r.right + 1,
        ),
        tall: buttons.every((b) => b.height >= 40 && b.width >= 40),
      };
    });
    expect(fits).toEqual({
      pageScroll: true,
      inside: true,
      buttonsInside: true,
      tall: true,
    });
    // The primary actions are on the bar, the rest sit behind More.
    for (const name of [
      "Highlight",
      "Bookmark",
      "Add note",
      "Copy",
      "Share",
      "More actions",
      "Clear selection",
    ]) {
      await expect(
        bar.getByRole("button", { name, exact: true }),
      ).toBeVisible();
    }
    await expect(
      page.getByRole("button", { name: "Cross references" }),
    ).toHaveCount(0);
    await bar.getByRole("button", { name: "More actions" }).click();
    const more = page.getByRole("group", { name: "More verse actions" });
    for (const name of [
      "Listen from here",
      "Cross references",
      "Share as image",
      "Memorize",
    ])
      await expect(more.getByRole("button", { name })).toBeVisible();
    const inside = await more.evaluate((el) => {
      const r = el.getBoundingClientRect();
      return r.left >= 0 && r.right <= window.innerWidth;
    });
    expect(inside).toBe(true);
  });
});

test("share as image renders a PNG and downloads it when the browser cannot share files", async ({
  page,
}) => {
  await openJohn3(page, "Reader image", "?v=16");
  await number(page, 16).click();
  await number(page, 17).click();
  await page.getByRole("button", { name: "More actions" }).click();
  const [download] = await Promise.all([
    page.waitForEvent("download"),
    page.getByRole("button", { name: "Share as image" }).click(),
  ]);
  expect(download.suggestedFilename()).toBe("john-3-16-17.png");
  const path = await download.path();
  const { readFileSync } = await import("node:fs");
  const bytes = readFileSync(path);
  expect([...bytes.subarray(0, 8)]).toEqual([
    0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
  ]);
  expect(bytes.readUInt32BE(16)).toBe(1080); // IHDR width
  expect(bytes.readUInt32BE(20)).toBe(1080);
  expect(bytes.length).toBeGreaterThan(10_000); // text was actually drawn, not a flat colour
  await expect(
    page.getByRole("toolbar", { name: "Verse actions" }),
  ).toHaveCount(0);
});

test("share as image hands a PNG file to navigator.share when available", async ({
  page,
}) => {
  await openJohn3(page, "Reader image share", "?v=16");
  await page.evaluate(() => {
    const w = window as unknown as {
      __shared?: { type: string; name: string; size: number; title?: string }[];
    };
    w.__shared = [];
    Object.defineProperty(navigator, "canShare", {
      configurable: true,
      value: (d: ShareData) => !!d.files?.length,
    });
    Object.defineProperty(navigator, "share", {
      configurable: true,
      value: async (d: ShareData) => {
        for (const f of d.files ?? [])
          w.__shared!.push({
            type: f.type,
            name: f.name,
            size: f.size,
            ...(d.title ? { title: d.title } : {}),
          });
      },
    });
  });
  await number(page, 16).click();
  await page.getByRole("button", { name: "More actions" }).click();
  await page.getByRole("button", { name: "Share as image" }).click();
  await expect
    .poll(() =>
      page.evaluate(
        () => (window as unknown as { __shared: unknown[] }).__shared.length,
      ),
    )
    .toBe(1);
  const [f] = await page.evaluate(
    () =>
      (
        window as unknown as {
          __shared: {
            type: string;
            name: string;
            size: number;
            title: string;
          }[];
        }
      ).__shared,
  );
  expect(f).toMatchObject({
    type: "image/png",
    name: "john-3-16.png",
    title: "John 3:16",
  });
  expect(f!.size).toBeGreaterThan(10_000);
});

test("chapter notes and notes in this book are reachable from the reader menu", async ({
  page,
}) => {
  const { uid } = await openJohn3(page, "Reader notes sheets");
  // Empty state first.
  await page.getByRole("button", { name: "More", exact: true }).click();
  await expect(
    page.getByRole("button", { name: /^Chapter notes/ }),
  ).toHaveCount(0);
  await page.getByRole("button", { name: "Notes in this book" }).click();
  const sheet = page.getByTestId("reader-notes-sheet");
  await expect(sheet).toContainText("No notes in John yet.");
  await sheet.getByRole("button", { name: "Add a chapter note" }).click();
  await expect(page).toHaveURL(/\/notes\/[\w-]+/);
  await expect
    .poll(async () =>
      (await adminList(`users/${uid}/apps/word/notes`)).map(
        (d) =>
          `${d.fields.kind.stringValue}:${d.fields.anchorStart?.integerValue}`,
      ),
    )
    .toEqual(["chapter:43003000"]);
  await page.goto("/read/john/3");
  await expect(page.getByTestId("reader-reference")).toHaveText("John 3");
  await page.getByRole("button", { name: "More", exact: true }).click();
  await page.getByRole("button", { name: "Chapter notes (1)" }).click();
  await expect(
    sheet.getByRole("radio", { name: /This chapter \(1\)/ }),
  ).toBeChecked();
  await expect(
    sheet.getByRole("list", { name: "Notes on John 3" }),
  ).toContainText("Attached");
  await sheet.getByRole("radio", { name: /Whole book \(1\)/ }).click();
  const list = sheet.getByRole("list", { name: "Notes in John" });
  await expect(list).toContainText("Chapter 3");
  await list.getByRole("button").first().click();
  await expect(page).toHaveURL(/\/notes\/[\w-]+/);
});
