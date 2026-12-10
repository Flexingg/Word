import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { expect, test, type Browser, type Page } from '@playwright/test';
import { ADMIN, FIRESTORE, PROJECT, adminDoc, adminList, signIn, uniqueName } from './helpers';

const base = (uid: string, collection: string) => `${FIRESTORE}/v1/projects/${PROJECT}/databases/(default)/documents/users/${uid}/apps/word/${collection}`;
const path = (uid: string, collection: string) => `users/${uid}/apps/word/${collection}`;

const str = (s: string) => ({ stringValue: s });
const int = (n: number) => ({ integerValue: String(Math.trunc(n)) });
const bool = (b: boolean) => ({ booleanValue: b });
const arr = (...v: unknown[]) => ({ arrayValue: { values: v } });
const map = (fields: Record<string, unknown>) => ({ mapValue: { fields } });

/** Writes one doc through the emulator REST API as admin, with the sync fields the app expects. */
async function seed(uid: string, collection: string, id: string, data: Record<string, unknown>) {
  const now = new Date().toISOString();
  const res = await fetch(`${base(uid, collection)}?documentId=${encodeURIComponent(id)}`, {
    method: 'POST',
    headers: { ...ADMIN, 'Content-Type': 'application/json' },
    body: JSON.stringify({ fields: { ...data, deleted: bool(false), created: { timestampValue: now }, updated: { timestampValue: now } } }),
  });
  expect(res.ok, await res.clone().text()).toBe(true);
}

const idsOf = async (uid: string, collection: string, live = true) =>
  (await adminList(path(uid, collection)))
    .filter((d) => !live || d.fields?.deleted?.booleanValue !== true)
    .map((d) => String(d.name).split('/').pop() as string)
    .sort();

async function seedAccount(uid: string) {
  await seed(uid, 'notes', 'note-1', { kind: str('verse'), title: str('Born again'), bodyMd: str('Nicodemus by night'), tags: arr(str('john'), str('night')), anchorStart: int(43003003), anchorEnd: int(43003003) });
  await seed(uid, 'notes', 'note-2', { kind: str('free'), title: str('Prayer list'), bodyMd: str('line one\nline two'), tags: arr() });
  await seed(uid, 'highlights', 'hl-1', { verseStart: int(43003016), verseEnd: int(43003018), color: str('blue') });
  await seed(uid, 'bookmarks', '19023001', { label: str('The Lord is my shepherd') });
  await seed(uid, 'plans', 'bible-in-a-year', {
    startDate: str('2026-01-01'),
    mode: str('subscription'),
    progress: map({ '1': map({ completedAt: int(1_700_000_000_000), via: str('read') }), '2': map({ completedAt: int(1_700_000_100_000), via: str('listen') }) }),
  });
  await seed(uid, 'customPlans', 'cp-1', { name: str('Gospels'), description: str('Four in a month'), icon: str('menu_book'), json: str('{"days":[]}') });
  await seed(uid, 'prayers', 'pr-1', {
    title: str('Peace for Anna'),
    details: str(''),
    status: str('active'),
    answerNote: str(''),
    prayedCount: int(2),
    verses: arr(map({ start: int(50004006), end: int(50004007) })),
    reminders: arr(),
  });
  await seed(uid, 'memoryCards', 'mc-1', { verseStart: int(43003016), verseEnd: int(43003016), due: int(1_700_000_000_000), stability: { doubleValue: 2.5 }, difficulty: { doubleValue: 4.5 }, reps: int(2), lapses: int(0), state: int(2), step: int(0), clozeStage: int(1) });
  await seed(uid, 'chapterProgress', '43003', { readAt: int(1_700_000_000_000), readCount: int(1), listenCount: int(0) });
}

async function download(page: Page): Promise<{ file: string; backup: any }> {
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Back up (.json)' }).click()]);
  expect(dl.suggestedFilename()).toMatch(/^word-backup-\d{4}-\d{2}-\d{2}\.json$/);
  // Playwright deletes its copy when the browser context closes, so keep one in the test's output folder.
  const file = test.info().outputPath(`${dl.suggestedFilename()}-${Math.random().toString(36).slice(2, 6)}`);
  await dl.saveAs(file);
  return { file, backup: JSON.parse(readFileSync(file, 'utf8')) };
}

async function freshUser(browser: Browser, name: string) {
  const context = await browser.newContext({ baseURL: test.info().project.use.baseURL as string, acceptDownloads: true });
  const page = await context.newPage();
  const { uid } = await signIn(page, uniqueName(name));
  await page.goto('/settings');
  await expect(page.getByRole('heading', { name: 'Backup and restore' })).toBeVisible();
  return { context, page, uid };
}

test.describe('backup and restore', () => {
  test('a web backup restores into a new account (merge), and restoring it again leaves it unchanged', async ({ browser }) => {
    const a = await freshUser(browser, 'Backup Source');
    await seedAccount(a.uid);
    await a.page.reload();
    const { file, backup } = await download(a.page);

    // The file is a word-backup (Android's format, version 7) with everything we seeded.
    expect(backup).toMatchObject({ format: 'word-backup', version: 7 });
    expect(backup.data.notes.map((n: any) => n.id).sort()).toEqual(['note-1', 'note-2']);
    expect(backup.data.notes.find((n: any) => n.id === 'note-1')).toMatchObject({ kind: 'verse', title: 'Born again', tags: ['john', 'night'], anchorStart: 43003003 });
    expect(backup.data.highlights).toMatchObject([{ verseStart: 43003016, verseEnd: 43003018, color: 'blue' }]);
    expect(backup.data.bookmarks).toMatchObject([{ verseId: 19023001, label: 'The Lord is my shepherd' }]);
    expect(backup.data.plansSubscribed).toEqual([{ planId: 'bible-in-a-year', startDate: '2026-01-01', mode: 'subscription' }]);
    expect(backup.data.planProgress.map((p: any) => [p.day, p.via])).toEqual([[1, 'read'], [2, 'listen']]);
    expect(backup.data.customPlans[0]).toMatchObject({ id: 'cp-1', name: 'Gospels' });
    expect(backup.data.prayers[0]).toMatchObject({ id: 'pr-1', passages: [{ start: 50004006, end: 50004007 }], prayedCount: 2 });
    expect(backup.data.memoryCards[0]).toMatchObject({ id: 'mc-1', stability: 2.5, kind: 'verse', deleted: false });
    expect(backup.data.chapterProgress[0]).toMatchObject({ chapterId: 43003, readCount: 1 });
    expect(backup.data.settings.reader.font_size_sp.type).toBe('float');
    await a.context.close();

    // A different account restores it.
    const b = await freshUser(browser, 'Backup Target');
    await b.page.getByTestId('restore-file').setInputFiles(file);
    const preview = b.page.getByTestId('restore-preview');
    await expect(preview).toBeVisible();
    await expect(preview.getByRole('listitem').filter({ hasText: 'Notes' })).toContainText('2');
    await expect(preview.getByRole('listitem').filter({ hasText: 'Highlights' })).toContainText('1');
    await expect(preview.getByRole('listitem').filter({ hasText: 'Memory cards' })).toContainText('1');
    await preview.getByRole('button', { name: 'Merge' }).click();
    const summary = b.page.getByTestId('restore-summary');
    await expect(summary).toContainText('Restore finished');
    await expect(summary).toContainText('Merged backup: 2 notes, 1 highlights');

    expect(await idsOf(b.uid, 'notes')).toEqual(['note-1', 'note-2']);
    expect(await idsOf(b.uid, 'highlights')).toHaveLength(1);
    const hl = (await adminList(path(b.uid, 'highlights')))[0].fields;
    expect([hl.verseStart.integerValue, hl.verseEnd.integerValue, hl.color.stringValue]).toEqual(['43003016', '43003018', 'blue']);
    expect(await idsOf(b.uid, 'bookmarks')).toEqual(['19023001']);
    const plan = (await adminDoc(`${path(b.uid, 'plans')}/bible-in-a-year`)).fields!;
    expect(Object.keys(plan.progress.mapValue.fields).sort()).toEqual(['1', '2']);
    expect(plan.progress.mapValue.fields['2'].mapValue.fields.via.stringValue).toBe('listen');
    expect(await idsOf(b.uid, 'customPlans')).toEqual(['cp-1']);
    expect(await idsOf(b.uid, 'prayers')).toEqual(['pr-1']);
    expect(await idsOf(b.uid, 'memoryCards')).toEqual(['mc-1']);
    expect(await idsOf(b.uid, 'chapterProgress')).toEqual(['43003']);
    const note = (await adminDoc(`${path(b.uid, 'notes')}/note-1`)).fields!;
    expect(note.bodyMd.stringValue).toBe('Nicodemus by night');
    expect(note.tags.arrayValue.values.map((v: any) => v.stringValue)).toEqual(['john', 'night']);

    // The restored notes show up in the app (written through the synced data layer).
    await summary.getByRole('button', { name: 'Done' }).click();
    await b.page.goto('/notes');
    await expect(b.page.getByText('Born again').first()).toBeVisible();

    // Restoring the same file again finds everything already there.
    await b.page.goto('/settings');
    await b.page.getByTestId('restore-file').setInputFiles(file);
    await b.page.getByTestId('restore-preview').getByRole('button', { name: 'Merge' }).click();
    const details = b.page.getByTestId('restore-details');
    await expect(details).toBeVisible();
    // (milestones are the one exception: the app awards its own when it sees the restored progress, and a backup overwrites by id)
    for (const label of ['notes', 'highlights', 'bookmarks', 'plans', 'custom plans', 'prayers', 'memory cards', 'chapter progress']) {
      const row = details.getByRole('listitem').filter({ hasText: new RegExp(`^${label}`) });
      await expect(row).toContainText('unchanged');
      await expect(row).not.toContainText('written');
    }
    expect(await idsOf(b.uid, 'highlights', false)).toHaveLength(1);
    await b.context.close();
  });

  test('merge keeps newer local edits; replace removes what the backup does not have', async ({ browser }) => {
    const a = await freshUser(browser, 'Replace Source');
    await seed(a.uid, 'notes', 'keep', { kind: str('free'), title: str('From backup'), bodyMd: str('backup text'), tags: arr() });
    await seed(a.uid, 'highlights', 'h', { verseStart: int(1001001), verseEnd: int(1001003), color: str('green') });
    await a.page.reload();
    const { file } = await download(a.page);
    await a.context.close();

    const b = await freshUser(browser, 'Replace Target');
    // Local state: the same note id edited later than the backup, one extra note, one extra highlight overlapping the backup's.
    await seed(b.uid, 'notes', 'keep', { kind: str('free'), title: str('Edited here later'), bodyMd: str('local text'), tags: arr() });
    await seed(b.uid, 'notes', 'extra', { kind: str('free'), title: str('Only here'), bodyMd: str(''), tags: arr() });
    await seed(b.uid, 'highlights', 'mine', { verseStart: int(1001002), verseEnd: int(1001010), color: str('red') });
    await b.page.reload();

    await b.page.getByTestId('restore-file').setInputFiles(file);
    await b.page.getByTestId('restore-preview').getByRole('button', { name: 'Merge' }).click();
    await expect(b.page.getByTestId('restore-summary')).toContainText('Restore finished');
    // The local note was written after the backup was made, so it wins; the extra note stays.
    expect((await adminDoc(`${path(b.uid, 'notes')}/keep`)).fields!.title.stringValue).toBe('Edited here later');
    expect(await idsOf(b.uid, 'notes')).toEqual(['extra', 'keep']);
    // The backup's highlight is painted over the local one: green 1-3, red 4-10.
    const ranges = (await adminList(path(b.uid, 'highlights')))
      .filter((d) => !d.fields.deleted.booleanValue)
      .map((d) => [Number(d.fields.verseStart.integerValue), Number(d.fields.verseEnd.integerValue), d.fields.color.stringValue])
      .sort((x, y) => (x[0] as number) - (y[0] as number));
    expect(ranges).toEqual([[1001001, 1001003, 'green'], [1001004, 1001010, 'red']]);

    // Replace needs a second click to confirm.
    await b.page.getByRole('button', { name: 'Done' }).click();
    await b.page.getByTestId('restore-file').setInputFiles(file);
    const preview = b.page.getByTestId('restore-preview');
    await preview.getByRole('button', { name: 'Replace everything' }).click();
    await expect(preview.getByRole('button', { name: 'Yes, replace everything' })).toBeVisible();
    await preview.getByRole('button', { name: 'Back' }).click();
    await preview.getByRole('button', { name: 'Replace everything' }).click();
    await preview.getByRole('button', { name: 'Yes, replace everything' }).click();
    await expect(b.page.getByTestId('restore-summary')).toContainText('Replaced with backup');
    expect((await adminDoc(`${path(b.uid, 'notes')}/keep`)).fields!.title.stringValue).toBe('From backup');
    expect(await idsOf(b.uid, 'notes')).toEqual(['keep']); // "extra" is tombstoned, not deleted
    expect((await adminDoc(`${path(b.uid, 'notes')}/extra`)).fields!.deleted.booleanValue).toBe(true);
    const after = (await adminList(path(b.uid, 'highlights'))).filter((d) => !d.fields.deleted.booleanValue);
    expect(after.map((d) => d.fields.color.stringValue)).toEqual(['green']);
    await b.context.close();
  });

  test('restores a backup made by the Android app (fixture) including settings', async ({ browser }) => {
    const c = await freshUser(browser, 'Android Restore');
    await c.page.getByTestId('restore-file').setInputFiles(resolve(process.cwd(), 'src/lib/backup/__fixtures__/android-backup-v7.json'));
    const preview = c.page.getByTestId('restore-preview');
    await expect(preview).toContainText('Restore backup');
    await expect(preview.getByRole('listitem').filter({ hasText: 'Notes' })).toContainText('5');
    await expect(preview.getByRole('listitem').filter({ hasText: 'Reading partners' })).toBeVisible();
    await preview.getByRole('button', { name: 'Merge' }).click();
    await expect(c.page.getByTestId('restore-summary')).toContainText('Restore finished');
    await expect(c.page.getByTestId('restore-summary')).toContainText('reading partner');
    expect(await idsOf(c.uid, 'notes')).toEqual(['n-book', 'n-gone', 'n1', 'n2', 'n3', 'n4']);
    const n4 = (await adminDoc(`${path(c.uid, 'notes')}/n4`)).fields!;
    expect([n4.kind.stringValue, n4.planId.stringValue, n4.planDay.integerValue]).toEqual(['plan', 'bible-in-a-year', '5']);
    expect(await idsOf(c.uid, 'bookmarks')).toEqual(['19023001', '43003016']);
    expect(await idsOf(c.uid, 'sessions')).toHaveLength(2);
    expect(await idsOf(c.uid, 'memoryCards')).toEqual(['m1', 'm3']);
    expect(await idsOf(c.uid, 'catechisms')).toEqual(['wsc']);
    // Settings land in the document the settings screen reads.
    await expect
      .poll(async () => {
        const f = (await adminDoc(`users/${c.uid}/apps/word`)).fields;
        return [Number(f?.reader?.mapValue?.fields?.fontSize?.doubleValue ?? f?.reader?.mapValue?.fields?.fontSize?.integerValue), f?.habit?.mapValue?.fields?.goalType?.stringValue, f?.lastMode?.stringValue];
      })
      .toEqual([21.5, 'chapters', 'listen']);
    await c.page.reload();
    await expect(c.page.getByLabel('Text size')).toHaveValue('22'); // 21.5 shown on the integer slider
    await c.context.close();
  });

  test('imports the legacy WordWideWeb backup, and rejects bad files with a message', async ({ browser }, testInfo) => {
    const d = await freshUser(browser, 'Legacy Import');
    const input = d.page.getByTestId('restore-file');
    const bad = (name: string, text: string) => {
      const p = testInfo.outputPath(name);
      writeFileSync(p, text);
      return p;
    };
    await input.setInputFiles(bad('junk.json', 'this is not json'));
    await expect(d.page.getByTestId('backup-error')).toContainText('not valid JSON');
    await input.setInputFiles(bad('other.json', '{"hello":"world"}'));
    await expect(d.page.getByTestId('backup-error')).toContainText('not a Word backup');
    await input.setInputFiles(bad('newer.json', '{"format":"word-backup","version":99,"createdAt":"x","data":{}}'));
    await expect(d.page.getByTestId('backup-error')).toContainText('newer version of Word');
    await expect(d.page.getByTestId('restore-preview')).toHaveCount(0);

    await input.setInputFiles(resolve(process.cwd(), 'src/lib/backup/__fixtures__/wordwideweb-backup.json'));
    const preview = d.page.getByTestId('restore-preview');
    await expect(preview).toContainText('Import WordWideWeb backup');
    await expect(preview.getByRole('listitem').filter({ hasText: 'Highlighted verses' })).toContainText('4');
    await expect(preview.getByRole('button', { name: 'Replace everything' })).toHaveCount(0);
    await preview.getByRole('button', { name: 'Import' }).click();
    await expect(d.page.getByTestId('restore-summary')).toContainText('Imported');
    // Chapter notes with Android's stable name-based ids, tagged imported, anchored to verse 0 of the chapter.
    expect(await idsOf(d.uid, 'notes')).toEqual(['35946ca0-abbe-3982-b64e-c6a4797789ac', expect.any(String)].sort());
    const n = (await adminDoc(`${path(d.uid, 'notes')}/35946ca0-abbe-3982-b64e-c6a4797789ac`)).fields!;
    expect([n.kind.stringValue, n.bodyMd.stringValue, n.anchorStart.integerValue, n.tags.arrayValue.values[0].stringValue]).toEqual(['chapter', 'Born again', '43003000', 'imported']);
    const ranges = (await adminList(path(d.uid, 'highlights')))
      .map((x) => [Number(x.fields.verseStart.integerValue), Number(x.fields.verseEnd.integerValue), x.fields.color.stringValue])
      .sort((x, y) => (x[0] as number) - (y[0] as number));
    expect(ranges).toEqual([[43003016, 43003017, 'yellow'], [43003018, 43003018, 'blue'], [62002001, 62002001, 'purple']]);
    await d.context.close();
  });
});
