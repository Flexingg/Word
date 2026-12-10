import { IDBFactory, IDBKeyRange } from 'fake-indexeddb';
import { beforeEach, describe, expect, it } from 'vitest';
import { plainTextFromMk } from '../books/markup';
import { libraryStore, refreshModules } from './client';
import { commentaryFor, commentaryForChapter, compare } from './query';
import { exportLibraryZip, importFile, importLibraryZip } from './service';
import { covering, deleteModule, getSection, listModules, resetModulesDb, tableOfContents, textFor } from './store';
import { ImportException, utf8Bytes } from './types';
import { span, swordZip, v, type Span } from './testFixtures';

// Repository-level behaviour of Android ModuleRepositoryTest on the IndexedDB store (fake-indexeddb in node).
beforeEach(async () => {
  await resetModulesDb();
  (globalThis as { indexedDB: IDBFactory }).indexedDB = new IDBFactory();
  (globalThis as { IDBKeyRange: unknown }).IDBKeyRange = IDBKeyRange;
  libraryStore.set({ modules: [], loaded: false });
});

const usfm = (book: string, c: number, verses: string[]) => `\\id ${book} Test Version\n\\c ${c}\n\\p\n${verses.map((t, i) => `\\v ${i + 1} ${t}`).join('\n')}\n`;
const osisBible = (work: string, body: string) =>
  `<?xml version="1.0"?><osis><osisText osisIDWork="${work}"><header><work osisWork="${work}"><title>${work} Bible</title></work></header>${body}</osisText></osis>`;

const comm: Span[] = [
  span(v(43, 3, 1), 'Verses 1-8 of John 3.', v(43, 3, 8)),
  span(v(43, 3, 9), 'Wide: the whole of John 3.', v(43, 3, 36)),
];

describe('module store', () => {
  it('imports, lists and reads verses of a Bible', async () => {
    const info = await importFile('web.usfm', utf8Bytes(usfm('JHN', 3, ['In the beginning', 'Nicodemus came', 'Born again'])));
    expect(info).toMatchObject({ id: 'web', name: 'Test Version', type: 'BIBLE', entryCount: 3, format: 'usfm', sourceFile: 'web.usfm' });
    expect(info.sizeBytes).toBeGreaterThan(10);
    const list = await listModules();
    expect(list.map((m) => m.id)).toEqual(['web']);
    expect(plainTextFromMk((await textFor(list[0]!, v(43, 3, 2)))!)).toBe('Nicodemus came');
    expect(await textFor(list[0]!, v(43, 3, 9))).toBeUndefined();
  });

  it('the narrowest entry covering a verse wins and wide ones are found by span', async () => {
    const info = await importFile('comm.zip', swordZip('Comm', 'zCom', comm));
    // 3:16 sits only in the wide entry; 3:5 sits in the first (stretched to 3:8) one, widest last.
    expect((await covering(info, v(43, 3, 16))).map((e) => [e.start, e.end])).toEqual([[v(43, 3, 9), v(43, 3, 36)]]);
    expect((await covering(info, v(43, 3, 5))).map((e) => [e.start, e.end])).toEqual([[v(43, 3, 1), v(43, 3, 8)]]);
    expect(info.maxSpan).toBe(v(43, 3, 36) - v(43, 3, 9));
  });

  it('commentary and compare answer for every installed module of the type', async () => {
    await importFile('comm.zip', swordZip('Comm', 'zCom', comm));
    await importFile('kjv.zip', swordZip('Kjv', 'zText', [span(v(43, 3, 16), 'For God so loved the world.')]));
    await importFile('web.usfm', utf8Bytes(usfm('JHN', 3, Array.from({ length: 16 }, (_, i) => (i === 15 ? 'God so loved' : `x${i}`)))));
    await refreshModules();
    const hits = await commentaryFor(v(43, 3, 16));
    expect(hits.map((h) => [h.module.id, plainTextFromMk(h.entry.text)])).toEqual([['comm', 'Wide: the whole of John 3.']]);
    expect(await commentaryFor(v(43, 4, 1))).toEqual([]);
    const rows = await compare(v(43, 3, 16));
    expect(rows.map((r) => [r.module.id, plainTextFromMk(r.text)])).toEqual([
      ['kjv', 'For God so loved the world.'],
      ['web', 'God so loved'],
    ]);
  });

  it('chapter commentary returns the introduction and the entries for verse 1', async () => {
    const xml = osisBible(
      'Intro',
      '<div annotateRef="John.3"><p>Chapter intro text.</p></div><div annotateRef="John.3.1-John.3.5"><p>First five.</p></div><div annotateRef="John.3.6-John.3.9"><p>Later.</p></div>',
    );
    await importFile('intro.osis', utf8Bytes(xml));
    await refreshModules();
    const hits = await commentaryForChapter(43, 3);
    expect(hits.map((h) => plainTextFromMk(h.entry.text))).toEqual(['Chapter intro text.', 'First five.']);
    // The whole-chapter entry (3:0..3:999) also covers verse 1: it is reported once.
  });

  it('re-importing replaces a module and drops the old data; a failed import changes nothing', async () => {
    await importFile('web.usfm', utf8Bytes(usfm('JHN', 3, ['old one', 'old two'])));
    const second = await importFile('web.usfm', utf8Bytes(usfm('JHN', 3, ['new one'])));
    expect(second.entryCount).toBe(1);
    const list = await listModules();
    expect(list).toHaveLength(1);
    expect(plainTextFromMk((await textFor(list[0]!, v(43, 3, 1)))!)).toBe('new one');
    expect(await textFor(list[0]!, v(43, 3, 2))).toBeUndefined();

    await expect(importFile('web.usfm', utf8Bytes('nothing to see'))).rejects.toBeInstanceOf(ImportException);
    const after = await listModules();
    expect(plainTextFromMk((await textFor(after[0]!, v(43, 3, 1)))!)).toBe('new one');
  });

  it('the registry survives a restart (a new connection)', async () => {
    await importFile('web.usfm', utf8Bytes(usfm('JHN', 3, ['a'])));
    await resetModulesDb();
    expect((await listModules()).map((m) => m.id)).toEqual(['web']);
  });

  it('removing a module deletes its data and kept original', async () => {
    const info = await importFile('web.usfm', utf8Bytes(usfm('JHN', 3, ['a', 'b'])));
    await deleteModule('web');
    expect(await listModules()).toEqual([]);
    expect(await covering(info, v(43, 3, 1))).toEqual([]);
    expect((await exportLibraryZip()).count).toBe(0);
  });

  it('books keep their sections', async () => {
    const info = await importFile('creed.md', utf8Bytes('# Creed\n\nIntro.\n\n## One\n\nI believe.\n\n## Two\n\nIn Christ.\n'));
    expect(info.type).toBe('BOOK');
    expect(info.entryCount).toBe(3);
    expect((await tableOfContents(info)).map((s) => [s.level, s.title])).toEqual([[1, 'Creed'], [2, 'One'], [2, 'Two']]);
    expect(plainTextFromMk((await getSection(info, 1))!.text)).toBe('I believe.');
  });

  it('export then import restores every module from the kept originals', async () => {
    await importFile('web.usfm', utf8Bytes(usfm('JHN', 3, ['a', 'b'])));
    await importFile('comm.zip', swordZip('Comm', 'zCom', comm));
    const { bytes, count } = await exportLibraryZip();
    expect(count).toBe(2);
    await deleteModule('web');
    await deleteModule('comm');
    const restored = await importLibraryZip(bytes);
    expect(restored.map((m) => m.id).sort()).toEqual(['comm', 'web']);
    expect((await listModules()).map((m) => m.id).sort()).toEqual(['comm', 'web']);
    await expect(importLibraryZip(swordZip('X', 'zText', [span(v(1, 1, 1), 'x')]))).rejects.toThrow(/not a library export/);
  });

  it('imports a Bible-sized OSIS file in reasonable time and reports increasing progress', async () => {
    const parts: string[] = [];
    for (const book of [1, 19, 43]) {
      const osis = ['Gen', 'Ps', 'John'][[1, 19, 43].indexOf(book)]!;
      const chapters = book === 19 ? 150 : 50;
      for (let c = 1; c <= chapters; c++) {
        for (let n = 1; n <= 40; n++) parts.push(`<verse osisID="${osis}.${c}.${n}">Verse ${n} of chapter ${c}, with some words &amp; <w lemma="strong:G1">padding</w> to make it long enough.</verse>`);
      }
    }
    const data = utf8Bytes(osisBible('Big', parts.join('\n')));
    const fractions: number[] = [];
    const t0 = Date.now();
    const info = await importFile('big.xml', data, (f) => fractions.push(f));
    expect(info.entryCount).toBe(250 * 40);
    expect(fractions.at(-1)).toBe(1);
    expect([...fractions].sort((a, b) => a - b)).toEqual(fractions);
    expect(Date.now() - t0).toBeLessThan(20_000);
    expect(plainTextFromMk((await textFor(info, v(19, 150, 40)))!)).toContain('Verse 40 of chapter 150');
  });
});
