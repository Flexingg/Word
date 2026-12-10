import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { inspectBackupText } from './inspect';
import { legacyNoteId, legacyRanges, mapLegacyColor, nameUuid, parseLegacyWebBackup, planLegacyImport } from './legacy';
import { applyOps, doc, docsOf, ids, liveOf } from './testing';

const text = readFileSync(resolve(__dirname, '__fixtures__/wordwideweb-backup.json'), 'utf8');
const parsed = () => parseLegacyWebBackup(JSON.parse(text) as Record<string, unknown>);

describe('name-based UUID (java.util.UUID.nameUUIDFromBytes)', () => {
  it('matches the values Android derives (computed with Python hashlib.md5 + uuid version 3)', () => {
    expect(legacyNoteId('John 3')).toBe('35946ca0-abbe-3982-b64e-c6a4797789ac');
    expect(legacyNoteId('Psalms 23')).toBe('0fb78420-c615-35d5-9c8e-940e975fd544');
    expect(legacyNoteId('1 John 2')).toBe('8f4a09ba-f57d-3c1a-a02d-01175947b478');
  });
  it('handles empty input, block boundaries and non-ASCII', () => {
    expect(nameUuid('')).toBe('d41d8cd9-8f00-3204-a980-0998ecf8427e'); // md5("") with version/variant bits set
    expect(nameUuid('a'.repeat(55))).toBe('ef1772b6-dff9-3122-b585-52954ad0df65');
    expect(nameUuid('a'.repeat(56))).toBe('3b0c8ac7-03f8-38b0-8c6c-197006d17218');
    expect(nameUuid('a'.repeat(64))).toBe('014842d4-80b5-3149-9a4a-0363793f7367');
    expect(nameUuid('a'.repeat(120))).toBe('5f61c0cc-ad4c-3c44-875f-f505e1f1e537');
    expect(nameUuid('wordwideweb:Jud\u00e9e 3')).toBe('71e4bf54-a34d-3bdb-a20e-0e1169670264');
  });
});

describe('parseLegacyWebBackup', () => {
  it('reads verse highlights, skips word-level ones and unresolvable chapters', () => {
    const p = parsed();
    expect(p.highlights).toEqual([
      { verse: 43003016, color: 'yellow' },
      { verse: 43003017, color: 'yellow' },
      { verse: 43003018, color: 'blue' },
      { verse: 62002001, color: 'purple' },
    ]);
    expect(p.skippedWordHighlights).toBe(1);
    expect(p.unresolved).toBe(2); // "Nowhere 1" highlights and the "Bogus 9" note
  });

  it('reads chapter notes (blank ones skipped) with stable ids', () => {
    const p = parsed();
    expect(p.notes).toEqual([
      { id: '35946ca0-abbe-3982-b64e-c6a4797789ac', book: 43, chapter: 3, text: 'Born again' },
      { id: legacyNoteId('Romans 8'), book: 45, chapter: 8, text: 'No condemnation' },
    ]);
  });

  it('maps colours like Android: hl- prefix stripped, unknown is yellow', () => {
    expect(mapLegacyColor('hl-red')).toBe('red');
    expect(mapLegacyColor('hl-PURPLE')).toBe('purple');
    expect(mapLegacyColor('hl-unknown')).toBe('yellow');
  });

  it('never throws on odd content', () => {
    expect(parseLegacyWebBackup({})).toEqual({ highlights: [], notes: [], skippedWordHighlights: 0, unresolved: 0 });
    expect(parseLegacyWebBackup({ data: { highlights: [1], notes: 5 } }).highlights).toEqual([]);
    expect(parseLegacyWebBackup({ data: { highlights: { 'John 3': 7, 'John 3.md.json': { 'v-1': 5, 'v-x': 'hl-red', 'v-2': 'hl-green' } }, notes: { 'John 3:16': 'verse ref is not a chapter' } } }).highlights).toEqual([{ verse: 43003002, color: 'green' }]);
  });
});

describe('legacyRanges', () => {
  it('merges consecutive verses of one colour', () => {
    expect(legacyRanges(parsed().highlights)).toEqual([
      { start: 43003016, end: 43003017, color: 'yellow' },
      { start: 43003018, end: 43003018, color: 'blue' },
      { start: 62002001, end: 62002001, color: 'purple' },
    ]);
  });
});

describe('planLegacyImport', () => {
  it('adds highlights over the present ones and chapter notes tagged imported', () => {
    const have = docsOf({ highlights: [doc<'highlights'>('h', { verseStart: 43003010, verseEnd: 43003030, color: 'green' })] });
    const plan = planLegacyImport(parsed(), have, ids());
    const after = applyOps(have, plan.ops);
    expect(liveOf(after, 'highlights').map((h) => [h.verseStart, h.verseEnd, h.color]).sort()).toEqual([
      [43003010, 43003015, 'green'],
      [43003016, 43003017, 'yellow'],
      [43003018, 43003018, 'blue'],
      [43003019, 43003030, 'green'],
      [62002001, 62002001, 'purple'],
    ]);
    const notes = liveOf(after, 'notes');
    expect(notes).toHaveLength(2);
    expect(notes[0]).toMatchObject({ kind: 'chapter', title: '', bodyMd: 'Born again', tags: ['imported'], anchorStart: 43003000, anchorEnd: 43003000 });
    expect(plan.warnings.join(' ')).toContain('1 word-level highlights were skipped');
    expect(plan.warnings.join(' ')).toContain('2 chapter labels');
  });

  it('importing twice changes nothing the second time', () => {
    const first = planLegacyImport(parsed(), docsOf({}), ids());
    const after = applyOps(docsOf({}), first.ops);
    const second = planLegacyImport(parsed(), after, ids('b'));
    expect(second.ops).toEqual([]);
    expect(second.counts.find((c) => c.label === 'chapter notes')).toMatchObject({ skipped: 2, written: 0 });
  });

  it('does not recreate a note the user already deleted', () => {
    const have = docsOf({ notes: [doc<'notes'>(legacyNoteId('John 3'), { kind: 'chapter', title: '', bodyMd: '', tags: [] }, { deleted: true })] });
    const plan = planLegacyImport(parsed(), have, ids());
    expect(plan.ops.filter((o) => o.name === 'notes').map((o) => o.id)).toEqual([legacyNoteId('Romans 8')]);
  });

  it('is detected and previewed through inspectBackupText', () => {
    const i = inspectBackupText(text);
    expect(i.kind).toBe('legacy');
    expect(i.notes.join(' ')).toContain('1 word-level highlights will be skipped');
  });
});
