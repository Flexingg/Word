import { expect, test, type Page } from '@playwright/test';
import { adminList, goTab, signIn, uniqueName } from './helpers';

// Phone size: the Write / Preview toggle and the one-page wiki layout.
test.use({ viewport: { width: 390, height: 844 } });

async function newNote(page: Page, title: string, body: string) {
  await goTab(page, 'Notes');
  await page.getByRole('link', { name: 'New note' }).first().click();
  await page.getByLabel('Title').fill(title);
  await page.getByLabel('Note body (Markdown)').fill(body);
}

const bodies = async (path: string): Promise<Record<string, string>> =>
  Object.fromEntries((await adminList(path)).map((d) => [d.fields.title.stringValue, d.fields.bodyMd.stringValue]));

test('link two notes with autocomplete, backlink, rename updates links, tag page', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Wiki One'));
  const path = `users/${uid}/apps/word/notes`;

  await newNote(page, 'Grace', 'Unmerited favour. #theme/grace\n\n# Definition\nGod gives freely.');
  await expect.poll(async () => (await bodies(path))['Grace']).toContain('#theme/grace');

  // Second note: `[[` and `#` autocomplete.
  await goTab(page, 'Notes');
  await page.getByRole('link', { name: 'New note' }).first().click();
  await page.getByLabel('Title').fill('Faith');
  const body = page.getByLabel('Note body (Markdown)');
  await body.click();
  await body.pressSequentially('Needs [[Gra');
  const picks = page.getByRole('listbox', { name: 'Link suggestions' });
  await expect(picks.getByRole('option', { name: 'Grace', exact: true })).toBeVisible();
  await picks.getByRole('option', { name: 'Grace', exact: true }).click();
  await expect(body).toHaveValue('Needs [[Grace]]');
  await body.pressSequentially(' and also [[Grace#De');
  await page.getByRole('listbox', { name: 'Link suggestions' }).getByRole('option', { name: 'Grace#Definition' }).click();
  await expect(body).toHaveValue('Needs [[Grace]] and also [[Grace#Definition]]');
  await body.pressSequentially(' ok #the');
  await page.getByRole('listbox', { name: 'Tag suggestions' }).getByRole('option', { name: '#theme/grace' }).click();
  await expect(body).toHaveValue('Needs [[Grace]] and also [[Grace#Definition]] ok #theme/grace ');
  await expect.poll(async () => (await bodies(path))['Faith']).toContain('[[Grace#Definition]]');

  // Preview: the note link navigates, the tag link opens the tag page.
  await page.getByRole('radio', { name: 'Preview' }).click();
  const preview = page.getByTestId('note-preview');
  await expect(preview.getByTestId('note-link').first()).toBeVisible();
  await expect(preview.getByTestId('tag-link')).toHaveText('#theme/grace');

  // Backlink shows on Grace.
  await preview.getByTestId('note-link').first().click();
  await expect(page.getByLabel('Title')).toHaveValue('Grace');
  const back = page.getByTestId('backlinks');
  await expect(back.getByTestId('backlink')).toContainText('Faith');
  await expect(back.getByTestId('backlink')).toContainText('Needs Grace and also Grace#Definition');

  // Rename Grace -> Mercy: offer to update the 2 links.
  await page.getByLabel('Title').fill('Mercy');
  const offer = page.getByTestId('rename-offer');
  await expect(offer).toContainText('1 note links to “Grace”');
  await offer.getByRole('button', { name: 'Update 1 link' }).click();
  await expect.poll(async () => (await bodies(path))['Faith']).toContain('Needs [[Mercy]] and also [[Mercy#Definition]]');
  await expect(offer).toHaveCount(0);

  // Wiki home, tag page with nested tags.
  await page.goto('/notes/wiki');
  await page.getByRole('button', { name: 'Tags' }).click();
  await page.getByRole('link', { name: /#theme\/grace/ }).click();
  await expect(page.getByRole('heading', { name: '#theme/grace' })).toBeVisible();
  await expect(page.getByTestId('tag-notes').getByTestId('wiki-note')).toHaveCount(2);
  await page.getByRole('link', { name: 'Back to #theme' }).click();
  await expect(page).toHaveURL(/\/notes\/wiki\/tag\/theme$/);
  await expect(page.getByRole('heading', { name: '#theme' })).toBeVisible();
  await expect(page.getByRole('group', { name: 'Nested tags' }).getByRole('link', { name: /#theme\/grace/ })).toBeVisible();
  await expect(page.getByTestId('tag-notes').getByTestId('wiki-note')).toHaveCount(2);
});

test('unresolved link becomes a topic, create note, unlinked mention link', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Wiki Two'));
  const path = `users/${uid}/apps/word/notes`;

  await newNote(page, 'Journal', 'Thinking about [[Patience]] and patience again.');
  await expect.poll(async () => (await bodies(path))['Journal']).toContain('[[Patience]]');
  await page.getByRole('radio', { name: 'Preview' }).click();
  await page.getByTestId('note-preview').getByTestId('topic-link').click();
  await expect(page.getByRole('heading', { name: 'Patience' })).toBeVisible();
  await expect(page.getByText('Mentioned 1 time')).toBeVisible();
  await page.getByRole('link', { name: 'Create note' }).click();
  await expect(page.getByLabel('Title')).toHaveValue('Patience');
  await expect.poll(async () => Object.keys(await bodies(path)).sort()).toEqual(['Journal', 'Patience']);

  // The new note's backlinks: Journal links to it (linked) ...
  await page.getByLabel('Note body (Markdown)').fill('Waiting well.');
  await newNote(page, 'Sermon', 'Preached on Patience last week.');
  await expect.poll(async () => (await bodies(path))['Sermon']).toContain('Preached');
  await goTab(page, 'Notes');
  await page.getByTestId('note').filter({ hasText: 'Waiting well' }).click();
  await expect(page.getByTestId('backlink')).toContainText('Journal');
  // ... and Sermon only mentions it in plain text: one tap links it.
  await expect(page.getByTestId('unlinked-mention')).toContainText('Sermon');
  await page.getByRole('button', { name: 'Link Sermon to this note' }).click();
  await expect.poll(async () => (await bodies(path))['Sermon']).toBe('Preached on [[Patience]] last week.');
  await expect(page.getByTestId('unlinked-mention')).toHaveCount(0);
});

test('graph opens, node navigates, local graph, list view', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Wiki Three'));
  const path = `users/${uid}/apps/word/notes`;
  await newNote(page, 'Alpha', 'See [[Beta]] and [[John 3:16]] #t1');
  await expect.poll(async () => (await bodies(path))['Alpha']).toContain('[[Beta]]');
  await newNote(page, 'Beta', 'Back to [[Alpha]]');
  await expect.poll(async () => (await bodies(path))['Beta']).toContain('[[Alpha]]');

  await goTab(page, 'Notes');
  await page.getByRole('link', { name: 'Graph' }).click();
  const box = page.getByTestId('graph-box');
  await expect(box).toHaveAttribute('data-settled', 'true');
  await expect(page.getByTestId('graph-canvas')).toBeVisible();
  const ids = await page.evaluate(() => (window as any).__wikiGraph.ids() as string[]);
  expect(ids.filter((i) => i.startsWith('n:'))).toHaveLength(2);
  expect(ids).toContain('g:t1');

  // Verses by book adds a John node.
  await page.getByRole('button', { name: 'Verses by book' }).click();
  await expect.poll(async () => page.evaluate(() => (window as any).__wikiGraph?.ids().includes('b:43'))).toBe(true);
  await expect(box).toHaveAttribute('data-settled', 'true');

  // Tap a note node: selects it, tap again opens it.
  const alpha = ids.find((i) => i.startsWith('n:'))!;
  const at = await page.evaluate((id) => (window as any).__wikiGraph.client(id) as { x: number; y: number }, alpha);
  await page.mouse.click(at.x, at.y);
  await expect(page.getByTestId('graph-selection')).toBeVisible();
  await page.mouse.click(at.x, at.y);
  await expect(page).toHaveURL(new RegExp(`/notes/${alpha.slice(2)}$`));

  // Local graph from the note.
  await page.getByRole('link', { name: 'Local graph' }).click();
  await expect(page).toHaveURL(/\/notes\/graph\//);
  await expect(page.getByTestId('graph-box')).toHaveAttribute('data-settled', 'true');
  await page.getByRole('button', { name: '2 hops' }).click();
  await expect(page.getByTestId('graph-canvas')).toBeVisible();

  // The accessible list view navigates too.
  await page.getByText(/List view/).click();
  await page.getByRole('list', { name: 'Graph items' }).getByRole('link', { name: '#t1' }).click();
  await expect(page).toHaveURL(/\/notes\/wiki\/tag\/t1$/);
});

test('attach, change and remove a passage', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Wiki Four'));
  const path = `users/${uid}/apps/word/notes`;
  await newNote(page, 'Study', 'Notes on the beginning.');
  await expect.poll(async () => (await adminList(path)).length).toBe(1);
  const fields = async () => (await adminList(path))[0].fields;

  await page.getByRole('button', { name: 'Attach to a passage' }).click();
  await page.getByRole('textbox', { name: 'Passage' }).fill('Genesis 1-9');
  await expect(page.getByText('Shows up in all 9 chapters while you read.')).toBeVisible();
  await page.getByRole('button', { name: 'Attach', exact: true }).click();
  await expect(page.getByTestId('passage')).toContainText('Genesis 1-9 · 9 chapters');
  await expect.poll(async () => (await fields()).anchorEnd?.integerValue).toBe('1009999');
  expect((await fields()).anchorStart.integerValue).toBe('1001000');
  expect((await fields()).kind.stringValue).toBe('chapter');

  await page.getByRole('button', { name: 'Change passage' }).click();
  await page.getByRole('textbox', { name: 'Passage' }).fill('John 3:16-18');
  await page.getByRole('button', { name: 'Attach', exact: true }).click();
  await expect(page.getByTestId('passage')).toContainText('John 3:16-18');
  await expect.poll(async () => (await fields()).kind.stringValue).toBe('verse');
  expect((await fields()).anchorStart.integerValue).toBe('43003016');
  expect((await fields()).anchorEnd.integerValue).toBe('43003018');

  await page.getByRole('button', { name: 'Change passage' }).click();
  await page.getByRole('button', { name: 'Remove passage' }).click();
  await expect(page.getByRole('button', { name: 'Attach to a passage' })).toBeVisible();
  await expect.poll(async () => (await fields()).kind.stringValue).toBe('free');
  expect((await fields()).anchorStart).toBeUndefined();
  expect((await fields()).anchorEnd).toBeUndefined();
});
