import { expect, test } from '@playwright/test';
import { ADMIN, FIRESTORE, PROJECT, adminList, signIn, uniqueName } from './helpers';

const base = (uid: string, collection: string) => `${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}/apps/word/${collection}`;
const int = (n: number) => ({ integerValue: String(Math.trunc(n)) });
const str = (s: string) => ({ stringValue: s });

async function seed(uid: string, collection: string, id: string, data: Record<string, unknown>) {
  const now = new Date().toISOString();
  const res = await fetch(`${base(uid, collection)}?documentId=${encodeURIComponent(id)}`, {
    method: 'POST',
    headers: { ...ADMIN, 'Content-Type': 'application/json' },
    body: JSON.stringify({ fields: { ...data, deleted: { booleanValue: false }, created: { timestampValue: now }, updated: { timestampValue: now } } }),
  });
  expect(res.ok, await res.clone().text()).toBe(true);
}

const DAY = 86_400_000;
async function seedSession(uid: string, daysAgo: number, seconds: number, kind: 'read' | 'listen' = 'read') {
  const start = Date.now() - daysAgo * DAY;
  await seed(uid, 'sessions', `s-${daysAgo}-${kind}-${start}`, {
    start: int(start),
    end: int(start + 1),
    kind: str(kind),
    verseStart: int(43003001),
    verseEnd: int(43003010),
    seconds: int(seconds),
  });
}

const todayLocal = (): string => {
  const d = new Date();
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
};

test('a new account sees an empty ring, a gentle streak start and the verse of the day', async ({ page }) => {
  await signIn(page, uniqueName('Today1'));
  await expect(page.getByTestId('continue-card')).toContainText('John 1');
  await expect(page.getByTestId('goal-ring')).toHaveAttribute('data-met', 'false');
  await expect(page.getByTestId('streak-current')).toHaveText('0');
  await expect(page.getByTestId('streak-card')).toContainText('Starts with today');
  await expect(page.getByTestId('verse-card').locator('p').first()).not.toHaveText('Loading...');
  await expect(page.getByTestId('verse-card').getByRole('button', { name: 'Share' })).toBeVisible();
  await expect(page.getByTestId('plan-readings')).toContainText('Browse plans');
});

test('seeded sessions show the streak, the filled goal ring and read plus listen minutes', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Today2'));
  await seedSession(uid, 2, 360);
  await seedSession(uid, 1, 360);
  await seedSession(uid, 0, 180); // 3 min read today
  await seedSession(uid, 0, 150, 'listen'); // + 2.5 min listened = 5.5 min >= 5 min goal
  await page.goto('/');
  await expect(page.getByTestId('streak-current')).toHaveText('3');
  await expect(page.getByTestId('streak-longest')).toHaveText('3');
  const ring = page.getByTestId('goal-ring');
  await expect(ring).toHaveAttribute('data-met', 'true');
  await expect(ring).toHaveAttribute('data-fraction', '1.000');
  await expect(page.getByRole('list', { name: 'This week' }).locator('li[data-active="true"]')).toHaveCount(3);
});

test('half a goal fills half the ring and keeps the streak open', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Today3'));
  await seedSession(uid, 1, 600);
  await seedSession(uid, 0, 150); // 2.5 of 5 minutes
  await page.goto('/');
  await expect(page.getByTestId('goal-ring')).toHaveAttribute('data-fraction', '0.500');
  await expect(page.getByTestId('goal-ring')).toHaveAttribute('data-met', 'false');
  await expect(page.getByTestId('streak-current')).toHaveText('2');
});

test('today plan readings show chips with checkmarks and listen-to-all queues the chapters', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Today4'));
  await seed(uid, 'plans', 'gospels-30', { startDate: str(todayLocal()), mode: str('subscription'), progress: { mapValue: { fields: {} } } });
  await page.goto('/');
  const readings = page.getByTestId('plan-readings');
  await expect(readings.getByTestId('plan-reading')).toHaveCount(1);
  const chips = readings.getByRole('link').filter({ hasText: /Matthew \d+/ });
  await expect(chips.first()).toBeVisible();
  const n = await chips.count();
  await readings.getByRole('button', { name: 'Listen to all' }).click();
  const state = await page.evaluate(() => {
    const p = (window as any).__word.player.get();
    return { chapter: p.chapter, queue: p.queue.length };
  });
  expect(state.chapter).toEqual({ book: 40, chapter: 1 });
  expect(state.queue).toBe(n - 1);
});

test('unseen milestones are celebrated once and marked seen', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Today5'));
  await seed(uid, 'chapterProgress', '43003', { readAt: int(Date.now()), readCount: int(1), listenCount: int(0) });
  await page.goto('/');
  const sheet = page.getByTestId('milestone-sheet');
  await expect(sheet).toContainText('First chapter');
  await sheet.getByRole('button', { name: 'Thanks be to God' }).click();
  await expect(sheet).toBeHidden();
  await expect
    .poll(async () => {
      const docs = await adminList(`users/${uid}/apps/word/milestones`);
      return docs.map((d) => `${d.name.split('/').pop()}:${d.fields?.seen?.booleanValue}`).join(',');
    })
    .toContain('first_chapter:true');
  await page.reload();
  await expect(page.getByTestId('goal-ring')).toBeVisible();
  await expect(page.getByTestId('milestone-sheet')).toHaveCount(0);
});

// Phone screenshots for docs: HABIT_SHOTS=1 EMU_PORT_BASE=... npm run e2e:full -- e2e/today.spec.ts -g screenshots
test('habit screenshots (390x844 @2x)', async ({ browser }) => {
  test.skip(!process.env.HABIT_SHOTS, 'set HABIT_SHOTS=1');
  const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  const { uid } = await signIn(page, uniqueName('Shots'));
  for (const id of ['first_chapter', 'first_book', 'streak_7', 'streak_30']) await seed(uid, 'milestones', id, { achievedAt: int(Date.now()), seen: { booleanValue: true } });
  for (const d of [0, 1, 2, 3, 4, 5, 6, 9, 10, 20, 35, 60, 90]) await seedSession(uid, d, d === 0 ? 420 : 300 + ((d * 97) % 900), d % 3 === 0 ? 'listen' : 'read');
  for (let c = 1; c <= 21; c++) await seed(uid, 'chapterProgress', String(43000 + c), { readAt: int(Date.now() - c * DAY), ...(c % 2 ? { listenedAt: int(Date.now() - c * DAY) } : {}), readCount: int(1), listenCount: int(c % 2) });
  for (let c = 1; c <= 31; c++) await seed(uid, 'chapterProgress', String(19000 + c), { listenedAt: int(Date.now() - c * DAY), readCount: int(0), listenCount: int(1) });
  const start = new Date(Date.now() - 3 * DAY);
  const p = (n: number) => String(n).padStart(2, '0');
  await seed(uid, 'plans', 'gospels-30', {
    startDate: str(`${start.getFullYear()}-${p(start.getMonth() + 1)}-${p(start.getDate())}`),
    mode: str('subscription'),
    progress: { mapValue: { fields: { '1': { mapValue: { fields: { completedAt: int(Date.now() - 2 * DAY), via: str('read') } } } } } },
  });
  await page.goto('/');
  await expect(page.getByTestId('goal-ring')).toBeVisible();
  await expect(page.getByTestId('plan-reading')).toBeVisible();
  await page.waitForTimeout(1200);
  await page.screenshot({ path: 'docs/habit-today.png', fullPage: true });
  await page.goto('/plans/gospels-30');
  await expect(page.getByTestId('plan-day')).toBeVisible();
  await page.waitForTimeout(800);
  await page.screenshot({ path: 'docs/habit-plan.png', fullPage: true });
  await page.goto('/progress');
  await expect(page.getByTestId('cov-43-3')).toBeVisible();
  await page.waitForTimeout(800);
  await page.screenshot({ path: 'docs/habit-progress.png' });
  await ctx.close();
});
