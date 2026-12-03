import { expect, test, type Page } from '@playwright/test';
import { ADMIN, FIRESTORE, PROJECT, signIn, uniqueName } from './helpers';

const base = (uid: string, collection: string) => `${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}/apps/word/${collection}`;

const int = (n: number) => ({ integerValue: String(Math.trunc(n)) });

/** Writes one doc through the emulator REST API as admin, with the sync fields the app expects. */
async function seed(uid: string, collection: string, id: string, data: Record<string, unknown>) {
  const now = new Date().toISOString();
  const res = await fetch(`${base(uid, collection)}?documentId=${encodeURIComponent(id)}`, {
    method: 'POST',
    headers: { ...ADMIN, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      fields: { ...data, deleted: { booleanValue: false }, created: { timestampValue: now }, updated: { timestampValue: now } },
    }),
  });
  expect(res.ok, await res.clone().text()).toBe(true);
}

const todayLocal = (): string => {
  const d = new Date();
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
};

/** John 3 read + listened, John 1 read, Genesis 1 listened, and one 20 minute reading session starting now. */
async function seedProgress(uid: string) {
  const now = Date.now();
  await seed(uid, 'chapterProgress', '43003', { readAt: int(now), listenedAt: int(now), readCount: int(1), listenCount: int(1) });
  await seed(uid, 'chapterProgress', '43001', { readAt: int(now), readCount: int(1), listenCount: int(0) });
  await seed(uid, 'chapterProgress', '1001', { listenedAt: int(now), readCount: int(0), listenCount: int(1) });
  await seed(uid, 'sessions', `s-${now}`, {
    start: int(now),
    end: int(now + 1),
    kind: { stringValue: 'read' },
    verseStart: int(43003001),
    verseEnd: int(43003036),
    seconds: int(1200),
  });
}

async function openProgress(page: Page) {
  await page.goto('/progress');
  await expect(page.getByRole('heading', { name: 'Progress', level: 1 })).toBeVisible();
}

test('coverage map shows read, listened and both chapters and the book count', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Progress1'));
  await seedProgress(uid);
  await openProgress(page);

  await expect(page.getByTestId('cov-43-3')).toHaveAttribute('data-state', 'both');
  await expect(page.getByTestId('cov-43-1')).toHaveAttribute('data-state', 'read');
  await expect(page.getByTestId('cov-1-1')).toHaveAttribute('data-state', 'listened');
  await expect(page.getByTestId('cov-43-2')).toHaveAttribute('data-state', 'none');
  await expect(page.getByRole('link', { name: 'John 3, read and listened' })).toBeVisible();
  await expect(page.getByTestId('book-43-count')).toHaveText('2/21');
  await expect(page.getByTestId('book-1-count')).toHaveText('1/50');
});

test('a seeded session lights up today in the heatmap and the stats', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Progress2'));
  await seedProgress(uid);
  await openProgress(page);

  const cell = page.getByTestId(`heat-${todayLocal()}`);
  await expect(cell).toHaveAttribute('data-level', /^[1-4]$/);
  await expect(cell).toHaveAttribute('aria-label', /20 minutes/);
  await expect(page.getByTestId('heat-summary')).toContainText('20 minutes across 1 day');
  await expect(page.getByTestId('stat-minutes-value')).toHaveText('20 min');
  await expect(page.getByTestId('stat-chapters-value')).toHaveText('3');
  await expect(page.getByTestId('stat-week-value')).toHaveText('20 min');
});

test('tapping a coverage cell opens the reader', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Progress3'));
  await seedProgress(uid);
  await openProgress(page);

  await page.getByTestId('cov-43-3').click();
  await expect(page).toHaveURL(/\/read\/john\/3/);
});

test('Year in Review shows the seeded numbers', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Progress4'));
  await seedProgress(uid);
  await openProgress(page);

  await page.getByRole('link', { name: 'Year in Review' }).click();
  await expect(page).toHaveURL(/\/progress\/year/);
  await expect(page.getByRole('heading', { name: 'Year in Review', level: 1 })).toBeVisible();

  await expect(page.getByTestId('year-select')).toHaveValue(String(new Date().getFullYear()));
  await expect(page.getByTestId('year-minutes-value')).toHaveText('20 min');
  await expect(page.getByTestId('year-days-value')).toHaveText('1');
  await expect(page.getByTestId('year-chapters-value')).toHaveText('4');
  await expect(page.getByTestId('year-chapters')).toContainText('2 read, 2 listened');
  await expect(page.getByTestId('year-book-value')).toHaveText('John');
  await expect(page.getByRole('button', { name: 'Share' })).toBeVisible();

  await page.getByRole('link', { name: 'Progress' }).click();
  await expect(page).toHaveURL(/\/progress$/);
});

test('a brand new account sees an encouraging empty year', async ({ page }) => {
  await signIn(page, uniqueName('Progress5'));
  await page.goto('/progress/year');
  await expect(page.getByText(/is a fresh page/)).toBeVisible();
});
