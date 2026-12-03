import { expect, test, type Page } from '@playwright/test';
import { adminList, goTab, signIn, uniqueName } from './helpers';

// Phone size: exercises the Write/Preview toggle (side by side from 960px).
test.use({ viewport: { width: 390, height: 844 } });

async function newNote(page: Page, title: string, body: string) {
  await goTab(page, 'Notes');
  await page.getByRole('link', { name: 'New note' }).first().click();
  await page.getByLabel('Title').fill(title);
  await page.getByLabel('Note body (Markdown)').fill(body);
}

test('create, edit, tag, link click navigates to the reader, delete and undo', async ({ page }) => {
  const name = uniqueName('Notes User');
  const { uid } = await signIn(page, name);
  const path = `users/${uid}/apps/word/notes`;

  // create with a typed reference and a checklist
  await newNote(page, 'Gospel notes', 'Remember John 3:16 and [[Romans 8#28]]\n\n- [ ] pray\n- [ ] read');
  await page.getByLabel('Add tag').fill('faith');
  await page.getByLabel('Add tag').press('Enter');
  await expect(page.getByText('faith').first()).toBeVisible();
  await expect.poll(async () => (await adminList(path)).length).toBe(1);

  // preview auto-links references, checklists are tickable
  await page.getByRole('radio', { name: 'Preview' }).click();
  const preview = page.getByTestId('note-preview');
  await expect(preview.getByRole('link', { name: 'John 3:16' })).toBeVisible();
  await expect(preview.getByRole('link', { name: 'Romans 8#28' })).toBeVisible();
  await preview.getByRole('checkbox', { name: /pray/ }).check();
  await expect.poll(async () => JSON.stringify(await adminList(path))).toContain('- [x] pray');

  // edit via the toolbar: bold the title-less selection and see it stored
  await page.getByRole('radio', { name: 'Write' }).click();
  await page.getByLabel('Note body (Markdown)').fill('Edited body with John 11:35');
  await expect.poll(async () => JSON.stringify(await adminList(path))).toContain('Edited body with John 11:35');
  const doc = (await adminList(path))[0].fields;
  expect(doc.tags.arrayValue.values.map((v: any) => v.stringValue)).toEqual(['faith']);
  expect(doc.kind.stringValue).toBe('free');

  // the list shows the note, tag chip with count, and filters
  await page.getByRole('link', { name: 'Back to notes' }).click();
  const row = page.getByTestId('note').filter({ hasText: 'Gospel notes' });
  await expect(row).toBeVisible();
  await expect(page.getByRole('group', { name: 'Filter by tag' }).getByRole('button', { name: /faith/ })).toBeVisible();
  await page.getByLabel('Search notes').fill('zzz-nothing');
  await expect(page.getByText('No matching notes')).toBeVisible();
  await page.getByLabel('Search notes').fill('john 11');
  await expect(row).toBeVisible();

  // a reference link in the preview opens the reader
  await row.click();
  await page.getByRole('radio', { name: 'Preview' }).click();
  await page.getByTestId('note-preview').getByRole('link', { name: 'John 11:35' }).click();
  await expect(page).toHaveURL(/\/read\/john\/11\?v=35/);

  // delete (tombstone) and undo
  await page.goBack();
  await page.getByRole('button', { name: 'Delete note' }).click();
  await expect(page.getByTestId('note').filter({ hasText: 'Gospel notes' })).toHaveCount(0);
  await expect.poll(async () => (await adminList(path))[0].fields.deleted.booleanValue).toBe(true);
  await page.getByRole('button', { name: 'Undo' }).click();
  await expect(page.getByTestId('note').filter({ hasText: 'Gospel notes' })).toBeVisible();
  await expect.poll(async () => (await adminList(path))[0].fields.deleted.booleanValue).toBe(false);
});

test('verse shorthand, verse paste, day note and export', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Notes Two'));
  const path = `users/${uid}/apps/word/notes`;
  await goTab(page, 'Notes');
  await page.getByRole('button', { name: "Today's note" }).click();
  await expect(page).toHaveURL(/\/notes\/new\?kind=day&day=\d{4}-\d{2}-\d{2}/);
  await expect(page.getByLabel('Title')).toHaveValue(/^Journal - /);

  const body = page.getByLabel('Note body (Markdown)');
  await body.click();
  await body.pressSequentially('Read John 3:16');
  // the offer to paste the verse text appears right after a typed reference
  await expect(page.getByRole('button', { name: 'Insert verse' }).last()).toBeVisible();
  await page.getByRole('status').getByRole('button', { name: 'Insert verse' }).click();
  await expect(body).toHaveValue(/\n> .*God so loved the world/);
  await body.press('Control+End');
  await body.pressSequentially('\nv18 ');
  await expect(body).toHaveValue(/John 3:18 /);
  await expect.poll(async () => (await adminList(path)).length).toBe(1);
  const f = (await adminList(path))[0].fields;
  expect(f.kind.stringValue).toBe('day');
  expect(f.day.stringValue).toMatch(/^\d{4}-\d{2}-\d{2}$/);

  // Today's note now opens the same note
  await page.getByRole('link', { name: 'Back to notes' }).click();
  await expect(page.getByTestId('note')).toHaveCount(1);
  await page.getByRole('button', { name: "Today's note" }).click();
  await expect(page).toHaveURL(/\/notes\/[0-9a-f-]{36}$/);

  // export everything downloads a zip
  await page.getByRole('link', { name: 'Back to notes' }).click();
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Export everything' }).click();
  const d = await download;
  expect(d.suggestedFilename()).toMatch(/^word-export-\d{4}-\d{2}-\d{2}\.zip$/);
});
