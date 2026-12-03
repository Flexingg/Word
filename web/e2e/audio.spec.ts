import { expect, test, type Page } from '@playwright/test';
import { adminList, goTab, signIn, uniqueName } from './helpers';

/**
 * Audio e2e. Real audio is streamed from R2, so playback is faked: HTMLMediaElement is replaced by a small clock-driven
 * stub (events, currentTime, duration, rate) and the specs assert how the store and the UI react.
 */
const FAKE_MEDIA = () => {
  const w = window as any;
  w.__audioLog = [] as string[];
  w.__fake = { duration: 600, failExt: '' as string, rate: 1, volume: 1 };
  const proto = HTMLMediaElement.prototype as any;
  const state = new WeakMap<object, any>();
  const S = (el: any) => {
    let s = state.get(el);
    if (!s) state.set(el, (s = { src: '', t: 0, paused: true, ready: 0, ended: false, dur: NaN, rate: 1, vol: 1, el }));
    return s;
  };
  const fire = (el: any, type: string) => queueMicrotask(() => el.dispatchEvent(new Event(type)));
  const define = (name: string, get: (s: any) => any, set?: (s: any, v: any) => void) =>
    Object.defineProperty(proto, name, { configurable: true, get(this: any) { return get(S(this)); }, set: set ? function (this: any, v: any) { set(S(this), v); } : undefined });
  const all = new Set<any>();
  define('src', (s) => s.src, (s, v) => { s.src = v; s.t = 0; s.paused = true; s.ready = 0; s.ended = false; s.dur = NaN; all.add(s); });
  define('currentSrc', (s) => s.src);
  define('currentTime', (s) => s.t, (s, v) => { s.t = v; s.ended = false; fire(s.el, 'seeking'); fire(s.el, 'seeked'); fire(s.el, 'timeupdate'); });
  define('duration', (s) => s.dur);
  define('paused', (s) => s.paused);
  define('ended', (s) => s.ended);
  define('readyState', (s) => s.ready);
  define('playbackRate', (s) => s.rate, (s, v) => { s.rate = v; w.__fake.rate = v; });
  define('defaultPlaybackRate', (s) => s.rate, (s, v) => { s.rate = v; });
  define('volume', (s) => s.vol, (s, v) => { s.vol = v; w.__fake.volume = v; });
  proto.canPlayType = () => 'maybe';
  proto.removeAttribute = function (this: any, name: string) { if (name === 'src') { const s = S(this); s.src = ''; s.ready = 0; s.paused = true; } };
  proto.load = function (this: any) {
    const s = S(this);
    if (!s.src) return;
    w.__audioLog.push(s.src);
    s.ready = 0;
    setTimeout(() => {
      if (!s.src) return;
      if (w.__fake.failExt && s.src.endsWith(w.__fake.failExt)) { s.el.dispatchEvent(new Event('error')); return; }
      s.dur = w.__fake.duration;
      s.ready = 4;
      s.el.dispatchEvent(new Event('loadedmetadata'));
      s.el.dispatchEvent(new Event('durationchange'));
      if (!s.paused) s.el.dispatchEvent(new Event('playing'));
    }, 30);
  };
  proto.play = function (this: any) {
    const s = S(this);
    const was = s.paused;
    s.paused = false;
    if (was) fire(this, 'play');
    if (s.ready) fire(this, 'playing');
    return Promise.resolve();
  };
  proto.pause = function (this: any) {
    const s = S(this);
    if (!s.paused) { s.paused = true; fire(this, 'pause'); }
  };
  const step = (s: any, sec: number) => {
    s.t = Math.min(s.dur, s.t + sec);
    s.el.dispatchEvent(new Event('timeupdate'));
    if (s.t >= s.dur) { s.paused = true; s.ended = true; s.el.dispatchEvent(new Event('pause')); s.el.dispatchEvent(new Event('ended')); }
  };
  // Real-time clock: 1 s of audio per second of wall time while playing.
  setInterval(() => { for (const s of all) if (!s.paused && s.ready && !s.ended) step(s, 0.25); }, 250);
  w.__advance = (sec: number) => { for (const s of all) if (!s.paused && s.ready) step(s, sec); };
};

test.use({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true });

const playerState = (page: Page) => page.evaluate(() => {
  const s = (window as any).__word.player.get();
  return { status: s.status, chapter: s.chapter, verse: s.verse, speed: s.speed, positionMs: s.positionMs, durationMs: s.durationMs, queue: s.queue, error: s.error };
});
const play = (page: Page, book: number, chapter: number, verse?: number) =>
  page.evaluate(([b, c, v]) => (window as any).__word.player.play({ book: b, chapter: c }, v), [book, chapter, verse] as const);

async function start(page: Page, name: string) {
  await page.addInitScript(FAKE_MEDIA);
  return signIn(page, uniqueName(name));
}

test('mini player follows playback and opens the full player', async ({ page }) => {
  await start(page, 'Audio Mini');
  await expect(page.getByTestId('mini-player')).toHaveCount(0);
  await play(page, 43, 3);
  const mini = page.getByTestId('mini-player');
  await expect(mini).toBeVisible();
  await expect(mini).toContainText('John 3');
  await expect.poll(async () => (await playerState(page)).status).toBe('playing');
  await mini.getByRole('button', { name: 'Pause' }).click();
  await expect.poll(async () => (await playerState(page)).status).toBe('paused');
  await mini.getByRole('button', { name: 'Play', exact: true }).click();
  await expect.poll(async () => (await playerState(page)).status).toBe('playing');
  await mini.getByRole('button', { name: /Open player/ }).click();
  await expect(page).toHaveURL(/\/listen$/);
  await expect(page.getByTestId('full-player')).toBeVisible();
  await expect(page.getByTestId('mini-player')).toHaveCount(0);
  await page.getByRole('button', { name: 'Stop and close player' }).click();
  await expect.poll(async () => (await playerState(page)).status).toBe('idle');
  await expect(page.getByRole('heading', { name: 'Choose a chapter' })).toBeVisible();
});

test('mini player can be dismissed', async ({ page }) => {
  await start(page, 'Audio Dismiss');
  await play(page, 43, 1);
  await page.getByTestId('mini-player').getByRole('button', { name: 'Stop and close player' }).click();
  await expect(page.getByTestId('mini-player')).toHaveCount(0);
  expect((await playerState(page)).chapter).toBeNull();
});

test('full player: verses, seeking, speed, skip and the sleep timer', async ({ page }) => {
  await start(page, 'Audio Full');
  await page.goto('/listen');
  await page.getByRole('button', { name: 'John 3', exact: true }).click();
  await expect(page.getByTestId('full-player')).toBeVisible();
  await expect(page.getByTestId('player-title')).toHaveText('John 3');
  await expect.poll(async () => (await playerState(page)).durationMs).toBeGreaterThan(0);

  // follow-along: tapping a verse seeks to it and highlights it
  await page.getByTestId('follow-along').locator('[data-verse="16"]').click();
  await expect.poll(async () => (await playerState(page)).verse).toBe(16);
  await expect(page.getByTestId('follow-along').locator('[data-verse="16"]')).toHaveAttribute('aria-current', 'true');
  await page.getByRole('button', { name: 'Next verse' }).click();
  await expect.poll(async () => (await playerState(page)).verse).toBe(17);
  await page.getByRole('button', { name: 'Previous verse' }).click();
  await expect.poll(async () => (await playerState(page)).verse).toBe(16);

  // skip +-15 s
  const p0 = (await playerState(page)).positionMs;
  await page.getByRole('button', { name: 'Forward 15 seconds' }).click();
  await expect.poll(async () => (await playerState(page)).positionMs).toBeGreaterThanOrEqual(p0 + 14_000);
  await page.getByRole('button', { name: 'Back 15 seconds' }).click();
  await expect.poll(async () => (await playerState(page)).positionMs).toBeLessThan(p0 + 5_000);

  // speed
  await page.getByRole('button', { name: /Speed/ }).click();
  await page.getByRole('button', { name: '1.5×' }).click();
  await expect.poll(async () => (await playerState(page)).speed).toBe(1.5);
  expect(await page.evaluate(() => (window as any).__fake.rate)).toBe(1.5);
  await page.keyboard.press('Escape');

  // sleep timer: end of chapter stops the next chapter from starting
  await page.getByRole('button', { name: /Sleep timer/ }).click();
  await page.getByRole('button', { name: 'End of chapter' }).click();
  await expect(page.getByRole('button', { name: /Sleep: End of chapter/ })).toBeVisible();
  await page.evaluate(() => (window as any).__advance(10_000));
  await expect.poll(async () => (await playerState(page)).status).toBe('ended');
  expect((await playerState(page)).chapter).toEqual({ book: 43, chapter: 3 });
  await expect(page.getByRole('button', { name: /Sleep timer/ })).toBeVisible();
});

test('sleep timer in minutes counts down and loop repeats a verse', async ({ page }) => {
  await start(page, 'Audio Loop');
  await play(page, 43, 3);
  await goTab(page, 'Listen');
  await expect(page.getByTestId('full-player')).toBeVisible();
  await page.getByRole('button', { name: /Sleep timer/ }).click();
  await page.getByRole('button', { name: '15 min' }).click();
  await expect(page.getByRole('button', { name: /Sleep: 1[45]:\d\d left/ })).toBeVisible();
  await page.getByRole('button', { name: /Sleep: / }).click();
  await page.getByRole('button', { name: 'Turn timer off' }).click();

  await page.getByTestId('follow-along').locator('[data-verse="3"]').click();
  await expect.poll(async () => (await playerState(page)).verse).toBe(3);
  await page.getByRole('button', { name: 'Repeat verses' }).click();
  await page.getByRole('radio', { name: '3×' }).click();
  await page.getByRole('button', { name: 'Start loop' }).click();
  await expect(page.getByRole('button', { name: /Loop v\. 3/ })).toBeVisible();
  // run past the end of verse 3: playback must jump back into it
  await page.evaluate(() => (window as any).__advance(30));
  await expect.poll(async () => (await playerState(page)).verse).toBe(3);
});

test('chapter end advances through the queue, then continues; Galatians is skipped', async ({ page }) => {
  await start(page, 'Audio Queue');
  await page.evaluate(() => (window as any).__word.player.setQueue([{ book: 19, chapter: 23 }]));
  await play(page, 43, 3);
  await expect.poll(async () => (await playerState(page)).status).toBe('playing');
  await page.evaluate(() => (window as any).__advance(10_000));
  await expect.poll(async () => (await playerState(page)).chapter).toEqual({ book: 19, chapter: 23 });
  expect((await playerState(page)).queue).toEqual([]);
  // no queue left: continuous play moves on to Psalm 24
  await expect.poll(async () => (await playerState(page)).status).toBe('playing');
  await page.evaluate(() => (window as any).__advance(10_000));
  await expect.poll(async () => (await playerState(page)).chapter).toEqual({ book: 19, chapter: 24 });

  // Galatians has no audio: a clear message, what plays now is left alone
  await play(page, 48, 3);
  await expect(page.getByText('Galatians 3 has no audio yet.').first()).toBeVisible();
  expect((await playerState(page)).chapter).toEqual({ book: 19, chapter: 24 });
  // when nothing is playing it moves on to the next chapter that has audio (Ephesians 1)
  await page.evaluate(() => (window as any).__word.player.stop());
  await play(page, 48, 3);
  await expect.poll(async () => (await playerState(page)).chapter).toEqual({ book: 49, chapter: 1 });
  await expect(page.getByText(/Skipped Galatians .*no audio yet/).first()).toBeVisible();
});

test('falls back to MP3 when Opus fails', async ({ page }) => {
  await start(page, 'Audio Fallback');
  await page.evaluate(() => ((window as any).__fake.failExt = '.opus'));
  await play(page, 43, 3);
  await expect.poll(async () => (await playerState(page)).status).toBe('playing');
  const log = await page.evaluate(() => (window as any).__audioLog as string[]);
  expect(log[0]).toMatch(/\.opus$/);
  expect(log[log.length - 1]).toMatch(/\.mp3$/);
});

test('shows an error when no source plays', async ({ page }) => {
  await start(page, 'Audio Error');
  await page.evaluate(() => {
    // every source fails
    const fake = (window as any).__fake;
    Object.defineProperty(fake, 'failExt', { get: () => '', configurable: true });
    HTMLMediaElement.prototype.load = function (this: HTMLMediaElement) { setTimeout(() => this.dispatchEvent(new Event('error')), 20); };
  });
  await play(page, 43, 3);
  await expect.poll(async () => (await playerState(page)).status).toBe('error');
  await goTab(page, 'Listen');
  await expect(page.getByRole('alert')).toContainText(/Couldn't play/);
});

test('flagging a verse writes verseFlags and lists it', async ({ page }) => {
  const { uid } = await start(page, 'Audio Flag');
  await play(page, 43, 3, 16);
  await goTab(page, 'Listen');
  await expect.poll(async () => (await playerState(page)).verse).toBe(16);
  await page.getByRole('button', { name: 'Flag this verse for study' }).click();
  await expect(page.getByRole('button', { name: 'Remove flag from this verse' })).toBeVisible();
  await expect.poll(async () => (await adminList(`users/${uid}/apps/word/verseFlags`)).length).toBe(1);
  const doc = (await adminList(`users/${uid}/apps/word/verseFlags`))[0];
  expect(doc.name).toMatch(/\/43003016$/);
  const list = page.getByTestId('flag-list');
  await expect(list).toContainText('John 3:16');
  await expect(list.getByRole('link', { name: 'Read', exact: true })).toHaveAttribute('href', /\/read\/john\/3/);
});

test('listening is recorded as a session and chapterProgress', async ({ page }) => {
  const { uid } = await start(page, 'Audio Track');
  await page.evaluate(() => ((window as any).__fake.duration = 8));
  await play(page, 43, 3);
  await expect.poll(async () => (await playerState(page)).chapter, { timeout: 20_000 }).toEqual({ book: 43, chapter: 4 });
  await expect.poll(async () => (await adminList(`users/${uid}/apps/word/chapterProgress`)).length, { timeout: 15_000 }).toBeGreaterThan(0);
  const progress = (await adminList(`users/${uid}/apps/word/chapterProgress`)).find((d) => d.name.endsWith('/43003'));
  expect(progress.fields.listenCount.integerValue).toBe('1');
  // Finishing the first chapter earns a milestone; on Today its celebration sheet appears over the mini player.
  const celebration = page.getByTestId('milestone-sheet');
  await celebration.waitFor({ timeout: 5_000 }).catch(() => undefined);
  if (await celebration.isVisible()) await celebration.getByRole('button', { name: 'Thanks be to God' }).click();
  await page.getByTestId('mini-player').getByRole('button', { name: 'Pause' }).click();
  await expect.poll(async () => (await adminList(`users/${uid}/apps/word/sessions`)).length, { timeout: 15_000 }).toBeGreaterThan(0);
  const s = (await adminList(`users/${uid}/apps/word/sessions`))[0].fields;
  expect(s.kind.stringValue).toBe('listen');
  expect(Number(s.seconds.integerValue)).toBeGreaterThanOrEqual(5);
  expect(s.verseStart.integerValue).toBe('43003001');
});

test('continue listening resumes the last chapter', async ({ page }) => {
  await start(page, 'Audio Continue');
  await play(page, 43, 3, 10);
  await expect.poll(async () => (await playerState(page)).verse).toBe(10);
  await page.getByTestId('mini-player').getByRole('button', { name: 'Stop and close player' }).click();
  await page.goto('/listen');
  await expect(page.getByText('Continue listening')).toBeVisible();
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect.poll(async () => (await playerState(page)).chapter).toEqual({ book: 43, chapter: 3 });
  await expect.poll(async () => (await playerState(page)).verse).toBe(10);
});

const SHOTS = !!process.env.SHOTS;
test('phone screenshots', async ({ page }) => {
  test.skip(!SHOTS, 'set SHOTS=1 to refresh docs screenshots');
  await start(page, 'Audio Shots');
  await page.goto('/settings');
  await page.getByRole('radio', { name: 'Dark' }).click();
  await page.goto('/');
  await play(page, 43, 3, 16);
  await expect(page.getByTestId('mini-player')).toBeVisible();
  await page.waitForTimeout(1200);
  await page.screenshot({ path: 'docs/audio-mini-today.png' });
  await goTab(page, 'Listen');
  await page.getByTestId('follow-along').locator('[data-verse="16"]').waitFor();
  await page.waitForTimeout(1500);
  await page.screenshot({ path: 'docs/audio-full-player.png' });
  await page.getByRole('button', { name: 'Stop and close player' }).click();
  await page.waitForTimeout(500);
  await page.screenshot({ path: 'docs/audio-chooser.png' });
});
