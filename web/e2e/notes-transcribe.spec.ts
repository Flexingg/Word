import { expect, test, type Page } from '@playwright/test';
import { adminList, goTab, signIn, uniqueName } from './helpers';

test.use({ viewport: { width: 390, height: 844 } });

/** A fake Web Speech API the test drives through `window.__speech`. */
const FAKE_SPEECH = () => {
  const w = window as any;
  w.__speech = { instances: [] as any[] };
  w.SpeechRecognition = class {
    continuous = false;
    interimResults = false;
    lang = '';
    onresult: any = null;
    onerror: any = null;
    onend: any = null;
    constructor() {
      w.__speech.instances.push(this);
    }
    start() {}
    stop() {
      setTimeout(() => this.onend?.(), 0);
    }
    abort() {}
  };
  w.__speech.say = (parts: [string, boolean][]) => {
    const r = w.__speech.instances.at(-1);
    r.onresult({ resultIndex: 0, results: parts.map(([t, f]) => Object.assign([{ transcript: t }], { isFinal: f })) });
  };
};

async function newNote(page: Page) {
  await goTab(page, 'Notes');
  await page.getByRole('link', { name: 'New note' }).first().click();
  await page.getByLabel('Title').fill('Sermon');
}

test('live transcript: pause/resume, restart on end, insert sentence and all', async ({ page }) => {
  await page.addInitScript(FAKE_SPEECH);
  const { uid } = await signIn(page, uniqueName('Speech'));
  await newNote(page);
  await page.getByLabel('Note body (Markdown)').fill('Intro\n');
  await page.getByLabel('Note body (Markdown)').press('Control+End');

  await page.getByRole('button', { name: 'Live sermon transcript' }).click();
  const drawer = page.getByTestId('transcript-drawer');
  await expect(drawer).toContainText('sends the microphone audio to its speech service');
  await expect(drawer.getByText('Live sermon transcript', { exact: true })).toBeVisible();

  await page.evaluate(() => (window as any).__speech.say([['Grace is a gift', true], ['from God', false]]));
  await expect(drawer.getByRole('button', { name: /Insert into note: Grace is a gift/ })).toBeVisible();
  await expect(drawer).toContainText('from God…');

  // the browser ends the session after silence: a new recognizer starts by itself
  await page.evaluate(() => (window as any).__speech.instances.at(-1).onend());
  await expect.poll(() => page.evaluate(() => (window as any).__speech.instances.length)).toBe(2);
  await page.evaluate(() => (window as any).__speech.say([['Faith comes by hearing', true]]));

  await drawer.getByRole('button', { name: /Insert into note: Grace is a gift/ }).click();
  await drawer.getByRole('button', { name: 'Insert all' }).click();
  await expect(page.getByLabel('Note body (Markdown)')).toHaveValue('Intro\nGrace is a gift\nGrace is a gift Faith comes by hearing\n');

  // pause stops restarts
  await drawer.getByRole('button', { name: 'Pause transcription' }).click();
  await expect(drawer.getByText('Transcript paused')).toBeVisible();
  await page.waitForTimeout(1500);
  expect(await page.evaluate(() => (window as any).__speech.instances.length)).toBe(2);
  await drawer.getByRole('button', { name: 'Resume transcription' }).click();
  await expect.poll(() => page.evaluate(() => (window as any).__speech.instances.length)).toBe(3);

  await drawer.getByRole('button', { name: 'Close transcript' }).click();
  await expect(drawer).toHaveCount(0);
  await expect.poll(async () => JSON.stringify(await adminList(`users/${uid}/apps/word/notes`))).toContain('Faith comes by hearing');
});

test('live transcript: blocked microphone shows a message and stops', async ({ page }) => {
  await page.addInitScript(FAKE_SPEECH);
  await signIn(page, uniqueName('Speech'));
  await newNote(page);
  await page.getByRole('button', { name: 'Live sermon transcript' }).click();
  await page.evaluate(() => {
    const r = (window as any).__speech.instances.at(-1);
    r.onerror({ error: 'not-allowed' });
    r.onend();
  });
  await expect(page.getByTestId('transcript-drawer').getByRole('alert')).toContainText('Microphone access is blocked');
  await expect(page.getByTestId('transcript-drawer').getByText('Transcript paused')).toBeVisible();
});

test('no speech API: the transcript button is hidden', async ({ page }) => {
  await page.addInitScript(() => {
    delete (window as any).SpeechRecognition;
    delete (window as any).webkitSpeechRecognition;
  });
  await signIn(page, uniqueName('Speech'));
  await newNote(page);
  await expect(page.getByRole('button', { name: 'Scan slide text' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Live sermon transcript' })).toHaveCount(0);
});

const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==', 'base64');

test('slide scan: confirm download, edit recognized text, insert as quote and as text', async ({ page }) => {
  await page.addInitScript(() => {
    (window as any).__wordOcr = { recognize: async () => 'GRACE ALONE\r\n|\r\n\r\n\r\nEphesians 2:8-9  \r\n' };
  });
  const { uid } = await signIn(page, uniqueName('Ocr'));
  await newNote(page);
  await page.getByLabel('Note body (Markdown)').fill('Notes:\n');

  await page.getByRole('button', { name: 'Scan slide text' }).click();
  await page.getByLabel('Slide photo').setInputFiles({ name: 'slide.png', mimeType: 'image/png', buffer: PNG });
  // first use: tell the user about the download before anything is fetched
  await expect(page.getByText(/downloads about 10 MB/)).toBeVisible();
  await page.getByRole('button', { name: 'Download and scan' }).click();
  const box = page.getByRole('textbox', { name: 'Recognized slide text' });
  await expect(box).toHaveValue('GRACE ALONE\n\nEphesians 2:8-9');
  await box.fill('GRACE ALONE\n\nEphesians 2:8-9 (edited)');
  await page.getByRole('dialog').getByRole('button', { name: 'Quote' }).click();
  await expect(page.getByLabel('Note body (Markdown)')).toHaveValue('Notes:\n> GRACE ALONE\n>\n> Ephesians 2:8-9 (edited)\n');

  // second scan: no confirmation any more, plain paste
  await page.getByRole('button', { name: 'Scan slide text' }).click();
  await page.getByLabel('Slide photo').setInputFiles({ name: 'slide.png', mimeType: 'image/png', buffer: PNG });
  await expect(page.getByRole('textbox', { name: 'Recognized slide text' })).toHaveValue('GRACE ALONE\n\nEphesians 2:8-9');
  await page.getByRole('dialog').getByRole('button', { name: 'Paste' }).click();
  await expect(page.getByLabel('Note body (Markdown)')).toHaveValue(/Ephesians 2:8-9\n$/);
  await expect.poll(async () => JSON.stringify(await adminList(`users/${uid}/apps/word/notes`))).toContain('Ephesians 2:8-9 (edited)');
});

test('slide scan: engine failure and empty result show a message', async ({ page }) => {
  await page.addInitScript(() => {
    localStorage.setItem('word.ocr.ready', '1');
    let n = 0;
    (window as any).__wordOcr = {
      recognize: async () => {
        if (n++ === 0) return ' | \n';
        throw new Error('boom');
      },
    };
  });
  await signIn(page, uniqueName('Ocr'));
  await newNote(page);
  await page.getByRole('button', { name: 'Scan slide text' }).click();
  const input = page.getByLabel('Slide photo');
  await input.setInputFiles({ name: 'a.png', mimeType: 'image/png', buffer: PNG });
  await expect(page.getByRole('alert')).toContainText('No text was found');
  await input.setInputFiles({ name: 'a.png', mimeType: 'image/png', buffer: PNG });
  await expect(page.getByRole('alert')).toContainText('Could not read the photo: boom');
});
