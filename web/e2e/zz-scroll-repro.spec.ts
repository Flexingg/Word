import { expect, test } from '@playwright/test';
import { signIn, uniqueName } from './helpers';

test.use({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true });

test('scroll down then up through chapters', async ({ page }) => {
  await signIn(page, uniqueName('Scroll'));
  await page.goto('/read/john/3');
  await expect(page.getByTestId('chapter-text')).toContainText('For God so loved');
  await page.waitForTimeout(1500);
  const log: string[] = [];
  const snap = async (tag: string) => {
    const s = await page.evaluate(() => ({ y: Math.round(scrollY), url: location.pathname, secs: [...document.querySelectorAll('[data-chapter]')].map((e) => (e as HTMLElement).dataset.chapter).join(',') }));
    log.push(`${tag} y=${s.y} ${s.url} [${s.secs}]`);
    return s;
  };
  await snap('start');
  await page.mouse.move(200, 400);
  let prevY = -1; let backwards = 0;
  for (let i = 0; i < 40; i++) {
    await page.mouse.wheel(0, 400);
    await page.waitForTimeout(120);
    const s = await snap(`down${i}`);
    if (s.y < prevY) backwards++;
    prevY = s.y;
  }
  for (let i = 0; i < 40; i++) {
    await page.mouse.wheel(0, -400);
    await page.waitForTimeout(120);
    await snap(`up${i}`);
  }
  console.log(log.join('\n'));
  console.log('BACKWARDS while scrolling down:', backwards);
});
