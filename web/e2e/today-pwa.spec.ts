import { expect, test, type Page } from '@playwright/test';
import { ADMIN, FIRESTORE, PROJECT, adminList, emailFor, signIn, uidOf, uniqueName } from './helpers';

/** Today cards, in-app reminders, app badge, share target, shortcuts and car mode (Android parity for Today and PWA surfaces). */

const settingsUrl = (uid: string) => `${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}/apps/word`;
const doc = (uid: string, path: string) => `${settingsUrl(uid)}/${path}`;
const int = (n: number) => ({ integerValue: String(Math.trunc(n)) });
const str = (s: string) => ({ stringValue: s });
const bool = (b: boolean) => ({ booleanValue: b });
const arr = (...values: unknown[]) => ({ arrayValue: { values } });
const map = (fields: Record<string, unknown>) => ({ mapValue: { fields } });

async function seed(uid: string, collection: string, id: string, data: Record<string, unknown>) {
  const now = new Date().toISOString();
  const res = await fetch(`${doc(uid, collection)}?documentId=${encodeURIComponent(id)}`, {
    method: 'POST',
    headers: { ...ADMIN, 'Content-Type': 'application/json' },
    body: JSON.stringify({ fields: { ...data, deleted: bool(false), created: { timestampValue: now }, updated: { timestampValue: now } } }),
  });
  expect(res.ok, await res.clone().text()).toBe(true);
}

/** Writes `habit` fields of the settings document (the Android app reads the same ones). */
async function setHabit(uid: string, habit: Record<string, unknown>) {
  const res = await fetch(`${settingsUrl(uid)}?updateMask.fieldPaths=habit`, {
    method: 'PATCH',
    headers: { ...ADMIN, 'Content-Type': 'application/json' },
    body: JSON.stringify({ fields: { habit: map(habit) } }),
  });
  expect(res.ok, await res.clone().text()).toBe(true);
}

const habit = (over: Record<string, unknown> = {}) => ({
  goalType: str('minutes'),
  goalValue: int(5),
  streakRule: str('any_activity'),
  remindersEnabled: bool(true),
  reminderMode: str('fixed'),
  fixedReminderMinute: int(7 * 60 + 30),
  weeklySummary: bool(false),
  ...over,
});

const todayLocal = (): string => {
  const d = new Date();
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
};

/** A local time today (`h:m`), a little before the real "now" so the page's own timestamps stay in the past. */
const todayAt = (h: number, m = 0) => {
  const d = new Date();
  d.setHours(h, m, 0, 0);
  return d;
};

/** Records every call of the Badging API on window.__badge ("set:N" / "clear"). */
const BADGE_STUB = () => {
  const w = window as unknown as { __badge: string[] };
  w.__badge = [];
  const nav = navigator as unknown as Record<string, unknown>;
  nav.setAppBadge = (n?: number) => {
    w.__badge.push(`set:${n ?? ''}`);
    return Promise.resolve();
  };
  nav.clearAppBadge = () => {
    w.__badge.push('clear');
    return Promise.resolve();
  };
};
const lastBadge = (page: Page) => page.evaluate(() => (window as unknown as { __badge: string[] }).__badge.at(-1) ?? null);

test.describe('Today cards', () => {
  test("Today's note card starts a day note, then shows what was written", async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('TodayPwa1'));
    await page.goto('/');
    const card = page.getByTestId('day-note-card');
    await expect(card).toContainText("Today's note");
    await expect(card).toContainText('What stood out today?');
    await card.click();
    await expect(page).toHaveURL(new RegExp(`/notes/new\\?kind=day&day=${todayLocal()}`));

    await seed(uid, 'notes', 'day-note-1', { kind: str('day'), title: str('Journal'), bodyMd: str('## Thankful\n\nFor **morning** quiet and a long walk.'), tags: arr(), day: str(todayLocal()) });
    await page.goto('/');
    await expect(page.getByTestId('day-note-card')).toHaveAttribute('data-state', 'written');
    await expect(page.getByTestId('day-note-card')).toContainText('Thankful For morning quiet and a long walk.');
    await page.getByTestId('day-note-card').click();
    await expect(page).toHaveURL(/\/notes\/day-note-1$/);
  });

  test('"Want a gentle daily reminder?" turns the habit reminder on and asks for permission once', async ({ page }) => {
    await page.addInitScript(() => {
      // The permission survives reloads (like the browser's), the ask counter does not matter after one.
      class FakeNotification {
        static get permission() {
          return (sessionStorage.getItem('__perm') ?? 'default') as NotificationPermission;
        }
        static requestPermission() {
          sessionStorage.setItem('__perm', 'granted');
          (window as unknown as { __asked: number }).__asked = ((window as unknown as { __asked?: number }).__asked ?? 0) + 1;
          return Promise.resolve('granted' as NotificationPermission);
        }
      }
      (window as unknown as { Notification: unknown }).Notification = FakeNotification;
    });
    const { uid } = await signIn(page, uniqueName('TodayPwa2'));
    await setHabit(uid, habit({ remindersEnabled: bool(false) }));
    await page.goto('/');
    // Reminders switched off in Settings: no prompt (as on Android).
    await expect(page.getByTestId('continue-card')).toBeVisible();
    await expect(page.getByTestId('reminder-prompt')).toHaveCount(0);

    await setHabit(uid, habit());
    const prompt = page.getByTestId('reminder-prompt');
    await expect(prompt).toContainText('Want a gentle daily reminder?');
    await expect(prompt).toContainText('while Word is open');
    await prompt.getByRole('button', { name: 'Turn on' }).click();
    await expect(prompt).toBeHidden();
    expect(await page.evaluate(() => (window as unknown as { __asked: number }).__asked)).toBe(1);
    const settings = await (await fetch(settingsUrl(uid), { headers: ADMIN })).json();
    expect(settings.fields.habit.mapValue.fields.remindersEnabled.booleanValue).toBe(true);
    await page.reload();
    await expect(page.getByTestId('continue-card')).toBeVisible();
    await expect(page.getByTestId('reminder-prompt')).toHaveCount(0); // permission is granted now
  });

  test('"Not now" hides the prompt for good on this device', async ({ page }) => {
    await page.addInitScript(() => {
      (window as unknown as { Notification: unknown }).Notification = class {
        static permission = 'default';
        static requestPermission() {
          return Promise.resolve('default');
        }
      };
    });
    await signIn(page, uniqueName('TodayPwa3'));
    await page.goto('/');
    await page.getByTestId('reminder-prompt').getByRole('button', { name: 'Not now' }).click();
    await expect(page.getByTestId('reminder-prompt')).toBeHidden();
    await page.reload();
    await expect(page.getByTestId('continue-card')).toBeVisible();
    await expect(page.getByTestId('reminder-prompt')).toHaveCount(0);
  });

  test('"Listen to all" queues the unread chapters of every plan once', async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('TodayPwa4'));
    for (const id of ['gospels-30', 'new-testament-90']) {
      await seed(uid, 'plans', id, { startDate: str(todayLocal()), mode: str('subscription'), progress: map({}) });
    }
    await page.goto('/');
    const readings = page.getByTestId('plan-readings');
    await expect(readings.getByTestId('plan-reading')).toHaveCount(2);
    const names = await readings.getByRole('link').filter({ hasText: /^\s*[1-3]?\s?[A-Z][a-z]+ \d+/ }).allInnerTexts();
    const unique = new Set(names.map((n) => n.replace(/\s+/g, ' ').trim()));
    await readings.getByRole('button', { name: 'Listen to all', exact: true }).click();
    const state = await page.evaluate(() => {
      const p = (window as any).__word.player.get();
      return { chapter: p.chapter, queue: p.queue.length };
    });
    expect(state.chapter).not.toBeNull();
    expect(state.queue + 1).toBe(unique.size);
  });
});

test.describe('in-app reminders', () => {
  test('the daily reminder shows once per day when its time has passed, never again after it was shown', async ({ page }) => {
    await page.addInitScript(BADGE_STUB);
    const { uid } = await signIn(page, uniqueName('TodayPwa5'));
    await setHabit(uid, habit());
    await page.clock.install({ time: todayAt(6, 0) });
    await page.goto('/');
    await expect(page.getByTestId('continue-card')).toBeVisible();
    await expect(page.getByTestId('reminder-banner')).toHaveCount(0);

    await page.clock.fastForward('01:35:00'); // 07:35
    const banner = page.getByTestId('reminder-banner');
    await expect(banner).toHaveCount(1);
    await expect(banner).toHaveAttribute('data-kind', 'daily');
    await expect(banner).toContainText(/quiet moment|Ready when you are|little time in the Word|Good to see you/);
    await banner.getByRole('button', { name: 'Dismiss reminder' }).click();
    await expect(banner).toHaveCount(0);

    await page.clock.fastForward('00:10:00');
    await page.reload();
    await expect(page.getByTestId('continue-card')).toBeVisible();
    await page.clock.fastForward('00:02:00');
    await expect(banner).toHaveCount(0); // same occurrence: shown once

    await page.clock.fastForward('24:00:00'); // tomorrow 08:00, within the 3 hour window
    await expect(banner).toHaveCount(1);
    await banner.getByRole('button', { name: 'Open' }).click();
    await expect(page).toHaveURL(/\/$/);
  });

  test('a reminder that is more than 3 hours late is skipped', async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('TodayPwa6'));
    await setHabit(uid, habit());
    await page.clock.install({ time: todayAt(6, 0) });
    await page.goto('/');
    await expect(page.getByTestId('continue-card')).toBeVisible();
    await page.clock.fastForward('06:00:00'); // 12:00, the 07:30 reminder is 4.5 hours old
    await page.clock.fastForward('00:01:00');
    await expect(page.getByTestId('reminder-banner')).toHaveCount(0);
  });

  test('a prayer reminder shows on its day and time, sets the app badge, and "Prayed" clears both', async ({ page }) => {
    await page.addInitScript(BADGE_STUB);
    const { uid } = await signIn(page, uniqueName('TodayPwa7'));
    await setHabit(uid, habit({ remindersEnabled: bool(false) }));
    await seed(uid, 'prayerPeople', 'anna', { name: str('Anna'), note: str(''), groupIds: arr() });
    await seed(uid, 'prayers', 'pr1', {
      title: str('Healing for Anna'),
      details: str('Her surgery'),
      personId: str('anna'),
      status: str('active'),
      answerNote: str(''),
      prayedCount: int(0),
      verses: arr(),
      reminders: arr(map({ minuteOfDay: int(8 * 60), days: int(0b1111111), enabled: bool(true) })),
    });
    await page.clock.install({ time: todayAt(7, 30) });
    await page.goto('/');
    await expect(page.getByTestId('continue-card')).toBeVisible();
    await expect(page.getByTestId('reminder-banner')).toHaveCount(0);
    expect(await lastBadge(page)).not.toBe('set:1');

    await page.clock.fastForward('00:35:00'); // 08:05
    const banner = page.getByTestId('reminder-banner');
    await expect(banner).toHaveAttribute('data-kind', 'prayer');
    await expect(banner).toContainText('Pray for Anna');
    await expect(banner).toContainText('Healing for Anna');
    await expect.poll(() => lastBadge(page)).toBe('set:1');

    await banner.getByRole('button', { name: 'Prayed' }).click();
    await expect(banner).toHaveCount(0);
    await expect.poll(() => lastBadge(page)).toBe('clear');
    await expect.poll(async () => (await adminList(`users/${uid}/apps/word/prayers`))[0]?.fields.prayedCount.integerValue).toBe('1');
  });

  test('memory cards waiting for review count towards the app badge', async ({ page }) => {
    await page.addInitScript(BADGE_STUB);
    await signIn(page, uniqueName('TodayPwa8'));
    await page.goto('/memory');
    await page.getByRole('button', { name: 'Add', exact: true }).click();
    await page.getByLabel('Reference').fill('jn 3:16');
    await page.getByRole('button', { name: 'Find verse' }).click();
    await page.getByTestId('memory-add').click();
    await expect(page.getByTestId('memory-card')).toHaveCount(1);
    await expect.poll(() => lastBadge(page)).toBe('set:1');
  });

  test('Settings says reminders only appear while Word is open', async ({ page }) => {
    await signIn(page, uniqueName('TodayPwa9'));
    await page.goto('/settings');
    await expect(page.getByText(/only appear while Word is open/)).toBeVisible();
    await expect(page.getByText(/Nothing is sent while Word is closed/)).toBeVisible();
  });
});

test.describe('manifest, shortcuts and share target', () => {
  test('the manifest declares the shortcuts and the share target', async ({ page, baseURL }) => {
    await page.goto('/');
    const href = await page.locator('link[rel="manifest"]').getAttribute('href');
    const manifest = await (await page.request.get(new URL(href!, baseURL).toString())).json();
    const shortcuts = manifest.shortcuts as { name: string; url: string; icons: { src: string }[] }[];
    expect(shortcuts.map((s) => s.name)).toEqual(['Read', 'Listen', 'New note', "Today's note", 'Prayer']);
    expect(shortcuts.map((s) => s.url)).toEqual(['/read', '/listen', '/notes/new', '/today-note', '/prayer']);
    for (const s of shortcuts) expect((await page.request.get(new URL(s.icons[0]!.src, baseURL).toString())).ok()).toBe(true);
    expect(manifest.share_target).toEqual({ action: '/share', method: 'GET', enctype: 'application/x-www-form-urlencoded', params: { title: 'title', text: 'text', url: 'url' } });
  });

  test('every shortcut opens its screen, and "Today\'s note" starts the day note', async ({ page }) => {
    await signIn(page, uniqueName('TodayPwa10'));
    for (const [url, expected] of [
      ['/read', /\/read/],
      ['/listen', /\/listen$/],
      ['/notes/new', /\/notes\/new/],
      ['/prayer', /\/prayer$/],
      ['/today-note', new RegExp(`/notes/new\\?kind=day&day=${todayLocal()}`)],
    ] as const) {
      await page.goto(url);
      await expect(page).toHaveURL(expected);
    }
  });

  test('sharing to Word creates a note with the shared title, text and link and opens it', async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('TodayPwa11'));
    await page.goto('/share?title=A%20good%20sermon&text=Worth%20hearing%20again&url=https%3A%2F%2Fexample.com%2Fsermon');
    await expect(page).toHaveURL(/\/notes\/[0-9a-f-]{36}$/);
    await expect.poll(async () => (await adminList(`users/${uid}/apps/word/notes`)).length).toBe(1);
    const note = (await adminList(`users/${uid}/apps/word/notes`))[0].fields;
    expect(note.title.stringValue).toBe('A good sermon');
    expect(note.bodyMd.stringValue).toBe('Worth hearing again\n\nhttps://example.com/sermon');
    expect(note.kind.stringValue).toBe('free');
    await expect(page.getByLabel('Title')).toHaveValue('A good sermon');
  });

  test('a link shared inside the text (Android style) is not repeated', async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('TodayPwa12'));
    await page.goto('/share?text=' + encodeURIComponent('Read this https://example.com/a'));
    await expect(page).toHaveURL(/\/notes\/[0-9a-f-]{36}$/);
    await expect.poll(async () => (await adminList(`users/${uid}/apps/word/notes`)).length).toBe(1);
    const note = (await adminList(`users/${uid}/apps/word/notes`))[0].fields;
    expect(note.title.stringValue).toBe('Read this');
    expect(note.bodyMd.stringValue).toBe('Read this https://example.com/a');
  });

  test('an empty share just opens a new note', async ({ page }) => {
    await signIn(page, uniqueName('TodayPwa13'));
    await page.goto('/share');
    await expect(page).toHaveURL(/\/notes\/new$/);
  });

  test('a share that arrives while signed out is kept and saved after sign-in', async ({ page }) => {
    const name = uniqueName('TodayPwa14');
    await page.goto('/share?title=Kept&text=Shared%20while%20signed%20out');
    const popupPromise = page.waitForEvent('popup');
    await page.getByRole('button', { name: 'Sign in with Google' }).click();
    const popup = await popupPromise;
    await popup.waitForLoadState('domcontentloaded');
    await popup.locator('#add-account-button').waitFor();
    await popup.locator('#add-account-button').click();
    await popup.locator('#email-input').fill(emailFor(name));
    await popup.locator('#display-name-input').fill(name);
    await popup.getByRole('button', { name: /Sign in with Google\.com/i }).click();
    await expect(page).toHaveURL(/\/notes\/[0-9a-f-]{36}$/);
    const uid = await uidOf(emailFor(name));
    await expect.poll(async () => (await adminList(`users/${uid}/apps/word/notes`)).length).toBe(1);
    const note = (await adminList(`users/${uid}/apps/word/notes`))[0].fields;
    expect(note.title.stringValue).toBe('Kept');
    expect(note.bodyMd.stringValue).toBe('Shared while signed out');
    // Saved once: reloading the note does not create another.
    await page.reload();
    await expect(page.getByLabel('Title')).toHaveValue('Kept');
    expect((await adminList(`users/${uid}/apps/word/notes`)).length).toBe(1);
  });
});

test.describe('car mode', () => {
  test.use({ viewport: { width: 844, height: 390 } });

  test('shows the verse being read, big controls, hold to flag and exit', async ({ page }) => {
    const { uid } = await signIn(page, uniqueName('TodayPwa15'));
    await page.goto('/listen/car');
    const car = page.getByTestId('car-mode');
    await expect(car).toBeVisible();
    await expect(car).toContainText('Nothing playing');

    // Fake a chapter loaded by the player (real audio is streamed; this tests the screen, not the engine).
    await page.evaluate(() => (window as any).__word.player.set({ chapter: { book: 43, chapter: 3 }, verse: 16, status: 'paused', durationMs: 600000, positionMs: 150000 }));
    await expect(page.getByTestId('car-ref')).toHaveText('John 3 · 16');
    await expect(page.getByTestId('car-verse')).toContainText('loved the world');
    const size = Number(await page.getByTestId('car-verse').getAttribute('data-size'));
    expect(size).toBeGreaterThanOrEqual(22);
    expect(size).toBeLessThanOrEqual(96);
    // Every control is a big touch target.
    for (const name of ['Previous chapter', 'Previous verse', 'Play', 'Flag this verse', 'Next verse', 'Next chapter']) {
      const box = await car.getByRole('button', { name, exact: true }).boundingBox();
      expect(box!.height, name).toBeGreaterThanOrEqual(64);
      expect(box!.width, name).toBeGreaterThanOrEqual(64);
    }

    await page.evaluate(() => (window as any).__word.player.set({ verse: 17 }));
    await expect(page.getByTestId('car-ref')).toHaveText('John 3 · 17');
    await page.evaluate(() => (window as any).__word.player.set({ verse: 16 }));

    // Holding the verse flags it (no aiming while driving).
    const stage = page.getByTestId('car-stage');
    const b = (await stage.boundingBox())!;
    await page.mouse.move(b.x + b.width / 2, b.y + b.height / 2);
    await page.mouse.down();
    await page.waitForTimeout(800);
    await page.mouse.up();
    await expect(car.getByRole('button', { name: 'Remove flag' })).toHaveAttribute('aria-pressed', 'true');
    await expect.poll(async () => (await adminList(`users/${uid}/apps/word/verseFlags`)).map((d) => d.name.split('/').pop())).toEqual(['43003016']);

    await car.getByRole('button', { name: 'Remove flag' }).click();
    await expect(car.getByRole('button', { name: 'Flag this verse' })).toHaveAttribute('aria-pressed', 'false');

    await car.getByRole('link', { name: 'Exit car mode' }).click();
    await expect(page).toHaveURL(/\/listen$/);
    await expect(page.getByTestId('car-mode')).toHaveCount(0);
  });

  test('the Listen page links to car mode once something is loaded', async ({ page }) => {
    await signIn(page, uniqueName('TodayPwa16'));
    await page.goto('/listen');
    await expect(page.getByRole('link', { name: 'Car mode' })).toHaveCount(0);
    await page.evaluate(() => (window as any).__word.player.set({ chapter: { book: 43, chapter: 3 }, status: 'paused' }));
    await page.getByRole('link', { name: 'Car mode' }).click();
    await expect(page).toHaveURL(/\/listen\/car$/);
  });
});
