import { expect, test, type Browser, type Page } from '@playwright/test';
import { signIn, uniqueName } from './helpers';

async function twoMembers(browser: Browser): Promise<{ a: Page; b: Page; cid: string }> {
  const a = await (await browser.newContext()).newPage();
  await signIn(a, uniqueName('Live Owner'));
  await a.goto('/circles');
  await a.getByRole('button', { name: 'New circle' }).click();
  await a.getByLabel('Name').fill('Live study');
  await a.getByRole('button', { name: 'Create circle' }).click();
  await expect(a.getByRole('heading', { name: 'Live study' })).toBeVisible();
  const cid = new URL(a.url()).pathname.split('/')[2]!;
  await a.getByRole('button', { name: 'Invite' }).click();
  await a.getByRole('button', { name: 'Create invite link' }).click();
  const path = new URL(await a.getByLabel('Invite link').inputValue()).pathname;
  await a.getByRole('button', { name: 'Close' }).click();

  const b = await (await browser.newContext()).newPage();
  await b.goto(path);
  await signIn(b, uniqueName('Live Guest'));
  await b.goto(path);
  await b.getByRole('button', { name: 'Join circle' }).click();
  await expect(b.getByRole('heading', { name: 'Live study' })).toBeVisible();
  return { a, b, cid };
}

test('two members edit the same shared note live and both edits survive', async ({ browser }) => {
  const { a, b, cid } = await twoMembers(browser);
  await a.goto(`/circles/${cid}/notes`);
  await a.getByRole('button', { name: 'New note' }).click();
  await expect(a.getByLabel('Shared note body')).toBeVisible();
  const noteUrl = a.url();
  await a.getByLabel('Shared note body').fill('Psalm 23\n\nThe Lord is my shepherd.\n');
  await expect(a.getByTestId('note-status')).toHaveAttribute('data-state', 'saved');

  await b.goto(noteUrl);
  await expect(b.getByLabel('Shared note body')).toHaveValue(/shepherd/);
  // Presence: each sees that the other is editing.
  await expect(a.getByTestId('presence')).toContainText('is editing', { timeout: 15_000 });

  // Concurrent typing in different places (neither waits for the other's save).
  await a.getByLabel('Shared note body').evaluate((el: HTMLTextAreaElement) => {
    el.focus();
    el.setSelectionRange(0, 0);
  });
  await a.keyboard.type('ALPHA ');
  await b.getByLabel('Shared note body').evaluate((el: HTMLTextAreaElement) => {
    el.focus();
    el.setSelectionRange(el.value.length, el.value.length);
  });
  await b.keyboard.type('OMEGA');

  for (const p of [a, b]) {
    await expect(p.getByLabel('Shared note body')).toHaveValue(/ALPHA[\s\S]*OMEGA/, { timeout: 15_000 });
  }
  await expect(a.getByTestId('note-status')).toHaveAttribute('data-state', 'saved');
});

test('share a verse from the reader, run a study with a question, lead and follow', async ({ browser }) => {
  const { a, b, cid } = await twoMembers(browser);

  // S6: select John 3:16 in the reader and share it with a comment.
  await a.goto('/read/john/3');
  await a.getByTestId('chapter-text').getByRole('button', { name: 'Select verse 16' }).click();
  await a.getByRole('button', { name: 'More actions' }).click();
  await a.getByRole('button', { name: 'Share to circle' }).click();
  await a.getByLabel('Comment (optional)').fill('This one!');
  await a.getByRole('button', { name: /^Share John 3:16/ }).click();
  await expect(a.getByText('Shared with the circle')).toBeVisible();
  await b.goto(`/circles/${cid}`);
  await expect(async () => {
    await b.goto(`/circles/${cid}`);
    await expect(b.getByTestId('verse-card').first()).toContainText('This one!', { timeout: 6000 });
  }).toPass({ timeout: 40_000 });

  // S1/S3: create a study, add a question.
  await a.goto(`/circles/${cid}/studies`);
  await a.getByRole('button', { name: 'New study' }).click();
  await a.getByLabel('Title').fill('John together');
  await a.getByLabel('Add a passage').fill('John 3');
  await a.getByRole('button', { name: 'Add', exact: true }).click();
  await a.getByRole('button', { name: 'Save study' }).click();
  await expect(a.getByRole('heading', { name: 'John together' })).toBeVisible();
  await expect(a.getByTestId('verse-card').first()).toContainText('This one!');
  await a.getByLabel('Add a question').fill('Who is born again?');
  await a.getByRole('button', { name: 'Add', exact: true }).last().click();
  await expect(a.getByTestId('study-question')).toContainText('Who is born again?');

  // S4: A leads from the reader, B follows and is moved to A's passage.
  await a.getByRole('button', { name: 'Lead in the reader' }).click();
  await expect(a.getByTestId('lead-banner')).toBeVisible();
  await b.goto(`/read/genesis/1`);
  await b.goto(`/circles/${cid}/studies`);
  await b.getByTestId('study').click();
  await b.getByRole('button', { name: /^Follow / }).click();
  await expect(b.getByTestId('follow-banner')).toContainText('Following');
  await expect(b).toHaveURL(/\/read\/john\/3/);
});
