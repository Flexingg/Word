import { expect, test } from '@playwright/test';
import { adminList, signIn, uniqueName } from './helpers';

test.use({ viewport: { width: 390, height: 844 } });

test('create a prayer with a person and a verse, pray, mark answered', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Prayer User'));
  const base = `users/${uid}/apps/word`;
  await page.goto('/prayer');
  await expect(page.getByRole('heading', { name: 'Prayer' })).toBeVisible();

  // a person (with a group)
  await page.getByRole('tab', { name: /People/ }).click();
  await page.getByRole('button', { name: 'Add person' }).click();
  await page.getByLabel('Name', { exact: true }).fill('Anna');
  await page.getByLabel('New group name').fill('Family');
  await page.getByRole('button', { name: 'Add group' }).click();
  await page.getByRole('button', { name: 'Save person' }).click();
  await expect(page.getByTestId('person').filter({ hasText: 'Anna' })).toContainText('Family');
  await expect.poll(async () => (await adminList(`${base}/prayerPeople`)).length).toBe(1);

  // a prayer for her with a verse
  await page.getByRole('link', { name: 'Add prayer' }).click();
  await page.getByLabel('Prayer title').fill('Healing for Anna');
  await page.getByLabel('Praying for').selectOption({ label: 'Anna' });
  await page.getByLabel('Add scripture').fill('Phil 4:6-7');
  await page.getByRole('button', { name: 'Add', exact: true }).click();
  await expect(page.getByTestId('passage')).toContainText('Philippians 4:6-7');
  await expect(page.getByTestId('passage')).toContainText('anxious');
  await expect.poll(async () => (await adminList(`${base}/prayers`)).length).toBe(1);
  let doc = (await adminList(`${base}/prayers`))[0].fields;
  expect(doc.personId.stringValue).toBeTruthy();
  expect(doc.verses.arrayValue.values).toHaveLength(1);

  // reminders are stored (and the limitation is stated)
  await page.getByRole('button', { name: 'Add reminder' }).click();
  await page.getByRole('button', { name: 'Save reminder' }).click();
  await expect(page.getByTestId('reminder')).toContainText('Every day at 7:00 AM');
  await expect(page.getByText(/cannot notify you while it is closed/)).toBeVisible();
  await expect.poll(async () => (await adminList(`${base}/prayers`))[0].fields.reminders?.arrayValue?.values?.length ?? 0).toBe(1);

  // prayed
  await page.getByRole('button', { name: 'Prayed', exact: true }).click();
  await expect(page.getByTestId('prayed-count')).toContainText('Prayed 1 time');
  await expect.poll(async () => (await adminList(`${base}/prayers`))[0].fields.prayedCount.integerValue).toBe('1');
  doc = (await adminList(`${base}/prayers`))[0].fields;
  expect(doc.lastPrayed.integerValue).toBeTruthy();

  // appears in the list under Anna; pray now steps through
  await page.getByRole('link', { name: 'Back to prayers' }).click();
  const section = page.getByRole('region', { name: 'Anna' });
  await expect(section.getByTestId('prayer')).toContainText('Healing for Anna');
  await expect(section.getByTestId('prayer')).toContainText('Phil');

  // mark answered with a note
  await section.getByRole('link', { name: /Healing for Anna/ }).click();
  await page.getByRole('button', { name: 'Mark answered' }).click();
  await page.getByLabel('How was it answered?').fill('She is well');
  await page.getByRole('button', { name: 'Save answer' }).click();
  await expect(page.getByTestId('answer')).toContainText('She is well');
  await expect.poll(async () => (await adminList(`${base}/prayers`))[0].fields.status.stringValue).toBe('answered');
  expect((await adminList(`${base}/prayers`))[0].fields.answeredAt.integerValue).toBeTruthy();

  await page.getByRole('link', { name: 'Back to prayers' }).click();
  await page.getByRole('tab', { name: /Answered/ }).click();
  await expect(page.getByTestId('prayer').filter({ hasText: 'Healing for Anna' })).toContainText('She is well');
});

test('pray now steps through today\'s prayers', async ({ page }) => {
  await signIn(page, uniqueName('Prayer Now'));
  for (const t of ['First request', 'Second request']) {
    await page.goto('/prayer/new');
    await page.getByLabel('Prayer title').fill(t);
    await page.getByRole('link', { name: 'Back to prayers' }).click();
    await expect(page.getByTestId('prayer').filter({ hasText: t })).toBeVisible();
  }
  await page.getByRole('link', { name: /Pray now/ }).click();
  await expect(page.getByTestId('pray-now-card')).toBeVisible();
  await expect(page.getByText('1 of 2')).toBeVisible();
  await page.getByRole('button', { name: 'Prayed', exact: true }).click();
  await expect(page.getByText('2 of 2')).toBeVisible();
  await page.getByRole('button', { name: 'Skip' }).click();
  await expect(page.getByText('Amen')).toBeVisible();
  await expect(page.getByText(/prayed through 1 of 2/)).toBeVisible();
});

test('manage members, edit a person and keep the prayer after removal', async ({ page }) => {
  const { uid } = await signIn(page, uniqueName('Prayer People'));
  const button = (name: string) => page.getByRole('button', { name, exact: true });
  await page.goto('/prayer');
  await page.getByRole('tab', { name: /People/ }).click();
  for (const name of ['Anna', 'Ben']) {
    await button('Add person').click();
    await page.getByLabel('Name', { exact: true }).fill(name);
    if (name === 'Anna') {
      for (const group of ['Family', 'Church']) {
        await page.getByLabel('New group name').fill(group);
        await button('Add group').click();
        await expect(page.getByRole('dialog').getByRole('button', { name: group })).toHaveAttribute('aria-pressed', 'true');
      }
    }
    await button('Save person').click();
  }
  await button('Groups').click();
  await button('Manage members (1)').first().click();
  await page.getByLabel('Anna').uncheck();
  await page.getByLabel('Find members').fill('Ben');
  await page.getByLabel('Ben').check();
  await button('Save members').click();
  await page.keyboard.press('Escape');
  const anna = page.getByTestId('person').filter({ hasText: 'Anna' });
  await expect(anna).toContainText('Church');
  await expect(anna).not.toContainText('Family');
  await expect(page.getByTestId('person').filter({ hasText: 'Ben' })).toContainText('Family');
  await anna.click();
  await page.getByLabel('Name', { exact: true }).fill('Anna B');
  await button('Save person').click();
  await anna.click();
  await page.getByRole('link', { name: 'Add prayer for Anna B' }).click();
  await page.getByLabel('Prayer title').fill('Healing');
  await page.getByRole('link', { name: 'Back to prayers' }).click();
  await expect(page.getByRole('region', { name: 'Anna B' })).toContainText('Healing');
  await page.getByRole('tab', { name: /People/ }).click();
  await anna.click();
  await button('Delete person').click();
  await button('Cancel').click();
  await button('Delete person').click();
  await button('Confirm deletion').click();
  await expect(anna).toHaveCount(0);
  await expect.poll(async () => (await adminList(`users/${uid}/apps/word/prayers`))[0]?.fields.personId).toBeUndefined();
  await page.getByRole('tab', { name: /Praying/ }).click();
  await expect(page.getByRole('region', { name: 'My prayer life' })).toContainText('Healing');
});
