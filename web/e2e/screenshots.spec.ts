import { test } from '@playwright/test';
import { signIn, uniqueName } from './helpers';

// `SHOTS=1 npm run e2e:full -- e2e/screenshots.spec.ts` writes phone screenshots into docs/ (skipped otherwise).
test.skip(!process.env.SHOTS, 'set SHOTS=1 to refresh docs screenshots');

test.use({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true });

test('phone screenshots of the shell', async ({ page }) => {
  await signIn(page, uniqueName('Screenshot Reader'));
  await page.goto('/settings');
  await page.getByRole('radio', { name: 'Dark' }).click();
  await page.goto('/');
  await page.waitForTimeout(800);
  await page.screenshot({ path: 'docs/screenshot-today.png' });
  await page.goto('/read/john/3');
  await page.getByTestId('chapter-text').waitFor();
  await page.waitForTimeout(800);
  await page.screenshot({ path: 'docs/screenshot-read.png' });
  await page.goto('/settings');
  await page.getByRole('radio', { name: 'Light' }).click();
  await page.goto('/');
  await page.waitForTimeout(800);
  await page.screenshot({ path: 'docs/screenshot-today-light.png' });
});
