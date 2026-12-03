import { readFileSync } from 'node:fs';
import { expect, test } from '@playwright/test';
import { ADMIN, FIRESTORE, PROJECT, adminDoc, signIn, uniqueName } from './helpers';

const word = (uid: string) => `users/${uid}/apps/word`;

test.describe('settings', () => {
  test('font size persists in Firestore and drives the scripture CSS; theme switches', async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('Settings Tester'));
    await page.goto('/settings');
    await expect(page.getByRole('heading', { name: 'Settings', level: 1 })).toBeVisible();

    // Reader typography with a live preview.
    const preview = page.getByTestId('reader-preview');
    await expect(preview).toContainText('For God so loved the world');
    await expect(preview).toHaveCSS('font-size', '19px');
    await page.getByLabel('Text size').fill('26');
    await expect(preview).toHaveCSS('font-size', '26px');
    await page.getByLabel('Line spacing').fill('1.9');
    await expect(preview).toHaveCSS('--scripture-leading', '1.9');
    await expect
      .poll(async () => {
        const f = (await adminDoc(word(uid))).fields?.reader?.mapValue?.fields;
        return [Number(f?.fontSize?.integerValue ?? f?.fontSize?.doubleValue), f?.lineHeight?.doubleValue];
      })
      .toEqual([26, 1.9]);

    // Survives a reload (read back from Firestore, not component state).
    await page.reload();
    await expect(page.getByLabel('Text size')).toHaveValue('26');
    await expect(page.getByTestId('reader-preview')).toHaveCSS('font-size', '26px');

    // Font, verse numbers, paragraph mode change the preview.
    await page.getByRole('radio', { name: 'Sans' }).click();
    await expect(page.getByTestId('reader-preview')).toHaveCSS('font-family', /Inter|system-ui/);
    await page.getByRole('switch', { name: 'Verse numbers' }).uncheck();
    await expect(page.getByTestId('reader-preview').locator('sup')).toHaveCount(0);
    // Paragraph mode on: heading + one paragraph; off: heading + one line per verse.
    await expect(page.getByTestId('reader-preview').locator('p')).toHaveCount(2);
    await page.getByRole('switch', { name: 'Paragraph mode' }).uncheck();
    await expect(page.getByTestId('reader-preview').locator('p')).toHaveCount(3);
    await expect
      .poll(async () => (await adminDoc(word(uid))).fields?.reader?.mapValue?.fields?.fontFamily?.stringValue)
      .toBe('sans');

    // Theme: the shell applies it to <html>, and it is stored.
    await page.getByRole('radio', { name: 'AMOLED' }).click();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'amoled');
    await page.getByRole('radio', { name: 'Light' }).click();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'light');
    await expect.poll(async () => (await adminDoc(word(uid))).fields?.appearance?.mapValue?.fields?.theme?.stringValue).toBe('light');

    // Reset puts the reader back to the defaults.
    await page.getByRole('button', { name: 'Reset reader settings' }).click();
    await expect(page.getByLabel('Text size')).toHaveValue('19');
    await expect(page.getByTestId('reader-preview')).toHaveCSS('font-size', '19px');
  });

  test('audio and habit settings, honest reminder note', async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('Habit Tester'));
    await page.goto('/settings');

    await page.getByRole('button', { name: '1.5×' }).click();
    await page.getByRole('switch', { name: 'Continuous play' }).uncheck();
    await page.getByRole('radio', { name: 'Chapters' }).click();
    await page.getByRole('button', { name: '3 chapters' }).click();
    await page.getByRole('radio', { name: 'Fixed time' }).click();
    await page.getByLabel(/Reminder time, currently/).fill('06:15');
    await expect(page.getByText(/Web reminders are best effort/)).toBeVisible();
    await expect(page.getByText(/reliable reminders, use the Android app/)).toBeVisible();

    await expect
      .poll(async () => {
        const f = (await adminDoc(word(uid))).fields;
        const au = f?.audio?.mapValue?.fields;
        const h = f?.habit?.mapValue?.fields;
        return [au?.speed?.doubleValue, au?.continuous?.booleanValue, h?.goalType?.stringValue, h?.goalValue?.integerValue, h?.reminderMode?.stringValue, h?.fixedReminderMinute?.integerValue];
      })
      .toEqual([1.5, false, 'chapters', '3', 'fixed', '375']);
  });

  test('account, export my data, about', async ({ page }) => {
    const name = uniqueName('Export Tester');
    const { uid, email } = await signIn(page, name);
    // Seed one note (as admin) so the export has content.
    const stamp = new Date().toISOString();
    const seeded = await fetch(`${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/${word(uid)}/notes/seed-1`, {
      method: 'PATCH',
      headers: { ...ADMIN, 'content-type': 'application/json' },
      body: JSON.stringify({
        fields: {
          kind: { stringValue: 'free' }, title: { stringValue: 'Exported note' }, bodyMd: { stringValue: 'hello' },
          tags: { arrayValue: { values: [] } }, created: { timestampValue: stamp }, updated: { timestampValue: stamp }, deleted: { booleanValue: false },
        },
      }),
    });
    expect(seeded.status).toBe(200);
    await page.goto('/settings');
    await expect(page.getByTestId('account-name')).toHaveText(name);
    await expect(page.getByRole('link', { name: 'Delete account' })).toHaveAttribute('href', 'https://cor925.com/delete-account');

    const download = page.waitForEvent('download');
    await page.getByRole('button', { name: 'Export my data' }).click();
    const file = await download;
    expect(file.suggestedFilename()).toMatch(/^word-export-\d{4}-\d{2}-\d{2}\.json$/);
    const data = JSON.parse(readFileSync((await file.path())!, 'utf8'));
    expect(data).toMatchObject({ app: 'word', account: { uid, email } });
    expect(Object.keys(data.collections)).toEqual(
      expect.arrayContaining(['notes', 'highlights', 'bookmarks', 'sessions', 'chapterProgress', 'plans', 'customPlans', 'milestones', 'verseFlags', 'prayers', 'prayerPeople', 'prayerGroups']),
    );
    expect(data.settings.reader.fontSize).toBe(19);
    expect(data.collections.notes).toEqual([expect.objectContaining({ id: 'seed-1', title: 'Exported note' })]);

    // About: versions and licences from the content meta.
    const about = page.getByRole('region', { name: 'About' });
    await expect(about).toContainText('Berean Bible (BSB), public domain');
    await expect(about).toContainText('CC-BY 4.0');
    await expect(about.getByRole('link', { name: 'Privacy policy' })).toHaveAttribute('href', 'https://cor925.com/privacy');

    // Sign out returns to the sign-in screen.
    await page.getByRole('button', { name: 'Sign out' }).click();
    await expect(page.getByRole('button', { name: 'Sign in with Google' })).toBeVisible();
  });

  // Phone screenshots for docs: `SHOTS=1 npm run e2e:full -- e2e/settings.spec.ts -g screenshots`
  test('screenshots (phone)', async ({ browser }) => {
    test.skip(!process.env.SHOTS, 'set SHOTS=1 to write web/docs/settings-*.png');
    const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true });
    const page = await ctx.newPage();
    await signIn(page, uniqueName('Shots'));
    await page.goto('/settings');
    await expect(page.getByTestId('reader-preview')).toBeVisible();
    const shot = (n: string) => page.screenshot({ path: `docs/settings-${n}.png` });
    await shot('top');
    await page.getByRole('heading', { name: 'Reader', level: 2 }).scrollIntoViewIfNeeded();
    await page.getByRole('heading', { name: 'Reader', level: 2 }).evaluate((e) => e.scrollIntoView({ block: 'start' }));
    await shot('reader');
    await page.getByRole('heading', { name: 'Daily habit', level: 2 }).evaluate((e) => e.scrollIntoView({ block: 'start' }));
    await page.getByRole('radio', { name: 'Fixed time' }).click();
    await shot('habit');
    await page.getByRole('heading', { name: 'Account', level: 2 }).evaluate((e) => e.scrollIntoView({ block: 'start' }));
    await shot('account');
    await page.getByRole('heading', { name: 'About', level: 2 }).evaluate((e) => e.scrollIntoView({ block: 'start' }));
    await shot('about');
    await page.getByRole('heading', { name: 'Appearance', level: 2 }).evaluate((e) => e.scrollIntoView({ block: 'start' }));
    await page.getByRole('radio', { name: 'AMOLED' }).click();
    await shot('amoled');
    await ctx.close();
  });
});

