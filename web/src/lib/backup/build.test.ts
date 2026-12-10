import { describe, expect, it } from 'vitest';
import { DEFAULT_SETTINGS, type WordSettings } from '../../data/schema';
import { backupFilename, buildBackup, buildBackupData } from './build';
import { decodeBackup, encodeBackup } from './codec';
import { planRestore } from './plan';
import { applyOps, doc, docsOf, ids } from './testing';
import { BACKUP_FORMAT, BACKUP_VERSION } from './types';

const T = 1_700_000_000_000;
const meta = (created = T, updated = T + 5) => ({ created, updated });

const docs = docsOf({
  notes: [
    doc<'notes'>('n1', { kind: 'verse', title: 'T', bodyMd: 'b', tags: ['a', 'b'], anchorStart: 43003016, anchorEnd: 43003016 }, meta(10, 20)),
    doc<'notes'>('n2', { kind: 'plan', title: 'P', bodyMd: '', tags: [], day: '2026-12-03', planId: 'bible-in-a-year', planDay: 4 }, meta(11, 21)),
    doc<'notes'>('gone', { kind: 'free', title: 'x', bodyMd: '', tags: [] }, { ...meta(12, 22), deleted: true }),
  ],
  highlights: [doc<'highlights'>('h1', { verseStart: 43003016, verseEnd: 43003018, color: 'blue' }, meta(30, 31))],
  bookmarks: [doc<'bookmarks'>('43003016', { label: 'fav' }, meta(40, 41)), doc<'bookmarks'>('bad-id', { label: '' })],
  sessions: [doc<'sessions'>('s1', { start: 100, end: 200, kind: 'listen', verseStart: 1001001, verseEnd: 1001005, seconds: 100 })],
  chapterProgress: [doc<'chapterProgress'>('43003', { readAt: 5, readCount: 2, listenCount: 0 })],
  plans: [
    doc<'plans'>('niv-90', { startDate: '2026-01-01', mode: 'subscription', progress: { '1': { completedAt: 5, via: 'read' }, '2': { completedAt: 9, via: 'listen' } }, override: '{"d":1}' }, meta(50, 51)),
    doc<'plans'>('plain', { startDate: '2026-02-01', mode: 'subscription', progress: {} }),
  ],
  customPlans: [doc<'customPlans'>('cp', { name: 'Gospels', description: 'd', icon: 'menu_book', json: '{}' }, meta(60, 61))],
  milestones: [doc<'milestones'>('first_chapter', { achievedAt: 123, seen: true })],
  verseFlags: [doc<'verseFlags'>('19023000', { positionMs: 4500 }, meta(70, 71)), doc<'verseFlags'>('43003016', {}, meta(72, 73))],
  prayerGroups: [doc<'prayerGroups'>('g1', { name: 'Family', sort: 2 }, meta(80, 81))],
  prayerPeople: [doc<'prayerPeople'>('p1', { name: 'Sam', note: 'n', groupIds: ['g1'] }, meta(82, 83))],
  prayers: [
    doc<'prayers'>(
      'pr1',
      { title: 'Peace', details: 'd', personId: 'p1', status: 'answered', answeredAt: 99, answerNote: 'yes', prayedCount: 3, lastPrayed: 98, verses: [{ start: 19023001, end: 19023006 }], reminders: [{ minuteOfDay: 450, days: 31, enabled: true }, { minuteOfDay: 600, days: 0, date: '2026-12-25', enabled: false }] },
      meta(90, 91),
    ),
  ],
  memoryCards: [
    doc<'memoryCards'>('m1', { verseStart: 43011035, verseEnd: 43011035, due: 5000, stability: 12.5, difficulty: 3.25, reps: 4, lapses: 1, state: 2, step: 0, lastReview: 4000, clozeStage: 2 }, meta(100, 101)),
    doc<'memoryCards'>('m2', { kind: 'catechism', catechismId: 'wsc', itemId: 'q1', verseStart: 0, verseEnd: 0, due: 9, stability: 1, difficulty: 2, reps: 1, lapses: 0, state: 1, step: 1, clozeStage: 0 }, meta(102, 103)),
    doc<'memoryCards'>('m3', { verseStart: 1001001, verseEnd: 1001001, due: 1, stability: 0, difficulty: 0, reps: 0, lapses: 0, state: 0, step: 0, clozeStage: 0 }, { ...meta(104, 105), deleted: true }),
  ],
  memoryReviews: [doc<'memoryReviews'>('m1_4000', { cardId: 'm1', reviewedAt: 4000, rating: 3, state: 1, elapsedDays: 1.5, scheduledDays: 12 })],
  catechisms: [
    doc<'catechisms'>('wsc', { title: 'WSC', description: 'd', items: [{ id: 'q2', n: 2, q: 'Q2?', a: 'A2' }, { id: 'q1', n: 1, q: 'Q1?', a: 'A1' }], source: { circle: 'c', id: 'cc', rev: 2 } }, meta(110, 111)),
  ],
  bookHighlights: [doc<'bookHighlights'>('bh1', { bookId: 'b', section: 2, blockStart: 4, blockEnd: 5, color: 'yellow' }, meta(120, 121))],
  bookBookmarks: [doc<'bookBookmarks'>('b:2:4', { bookId: 'b', section: 2, block: 4, label: 'Key' }, meta(130, 131))],
  bookProgress: [doc<'bookProgress'>('b', { section: 2, block: 4, scrollOffset: 120, readSections: [2, 0, 1] }, meta(140, 141))],
  crossLinks: [
    doc<'crossLinks'>('xl', { sourceKind: 'book', sourceBookId: 'b', sourceSection: 2, sourceStart: 4, sourceEnd: 4, targetKind: 'bible', targetStart: 43003016, targetEnd: 43003016, sourceLabel: 'S', targetLabel: 'T', note: 'n' }, meta(150, 151)),
  ],
});

const settings: WordSettings = {
  ...DEFAULT_SETTINGS,
  appearance: { theme: 'amoled', reduceTransparency: true, reduceMotion: false },
  reader: { ...DEFAULT_SETTINGS.reader, fontSize: 22, fontFamily: 'sans' },
  readerPosition: { book: 43, chapter: 3, verse: 16, scrollOffset: 10, updatedAt: T },
  lastMode: 'listen',
};

describe('buildBackup (web data -> word-backup)', () => {
  const data = buildBackupData(docs, settings);

  it('writes the envelope Android expects', () => {
    const f = buildBackup(docs, settings, new Date('2026-12-10T08:00:00Z'), 'word-web 0.1.0');
    expect(f).toMatchObject({ format: BACKUP_FORMAT, version: BACKUP_VERSION, createdAt: '2026-12-10T08:00:00.000Z', appVersion: 'word-web 0.1.0' });
    expect(backupFilename(new Date('2026-12-10T08:00:00Z'))).toBe('word-backup-2026-12-10.json');
  });

  it('maps notes (live only) with explicit nulls like Kotlin encodeDefaults', () => {
    expect(data.notes.map((n) => n.id)).toEqual(['n1', 'n2']);
    expect(data.notes[0]).toEqual({
      id: 'n1', kind: 'verse', title: 'T', bodyMd: 'b', anchorStart: 43003016, anchorEnd: 43003016, tags: ['a', 'b'], created: 10, updated: 20, deleted: false,
      day: null, planId: null, planDay: null, bookId: null, bookTitle: null, bookSection: null, bookStart: null, bookEnd: null, bookQuote: null,
    });
    expect(data.notes[1]).toMatchObject({ kind: 'plan', day: '2026-12-03', planId: 'bible-in-a-year', planDay: 4 });
  });

  it('maps ids, kinds and the one-doc plans collection', () => {
    expect(data.highlights).toEqual([{ id: 1, verseStart: 43003016, verseEnd: 43003018, color: 'blue', created: 30, updated: 31 }]);
    expect(data.bookmarks).toEqual([{ id: 1, verseId: 43003016, label: 'fav', created: 40 }]); // the non-numeric id is dropped
    expect(data.sessions[0]!.kind).toBe('LISTEN');
    expect(data.chapterProgress).toEqual([{ chapterId: 43003, readAt: 5, listenedAt: null, readCount: 2, listenCount: 0 }]);
    expect(data.plansSubscribed).toEqual([
      { planId: 'niv-90', startDate: '2026-01-01', mode: 'subscription' },
      { planId: 'plain', startDate: '2026-02-01', mode: 'subscription' },
    ]);
    expect(data.planProgress).toEqual([
      { planId: 'niv-90', day: 1, completedAt: 5, via: 'read' },
      { planId: 'niv-90', day: 2, completedAt: 9, via: 'listen' },
    ]);
    expect(data.planOverrides).toEqual([{ planId: 'niv-90', json: '{"d":1}', updated: 51 }]);
    expect(data.verseFlags).toEqual([
      { verseId: 19023000, positionMs: 4500, created: 70 },
      { verseId: 43003016, positionMs: null, created: 72 },
    ]);
    expect(data.partners).toEqual([]);
  });

  it('maps prayers, memory, catechisms and book study', () => {
    expect(data.prayers[0]).toMatchObject({
      id: 'pr1', personId: 'p1', groupId: null, status: 'answered', answeredAt: 99, passages: [{ start: 19023001, end: 19023006 }],
      reminders: [{ minuteOfDay: 450, days: 31, date: null, enabled: true }, { minuteOfDay: 600, days: 0, date: '2026-12-25', enabled: false }],
    });
    expect(data.prayerPeople[0]).toEqual({ id: 'p1', name: 'Sam', note: 'n', groupIds: ['g1'], created: 82, updated: 83 });
    expect(data.memoryCards.map((c) => [c.id, c.kind, c.deleted])).toEqual([['m1', 'verse', false], ['m2', 'catechism', false], ['m3', 'verse', true]]);
    expect(data.memoryCards[1]).toMatchObject({ catechismId: 'wsc', itemId: 'q1' });
    expect(data.memoryCards[0]).toMatchObject({ catechismId: null, itemId: null, lastReview: 4000 });
    expect(data.memoryReviews).toEqual([{ cardId: 'm1', reviewedAt: 4000, rating: 3, state: 1, elapsedDays: 1.5, scheduledDays: 12 }]);
    expect(data.catechisms[0]).toMatchObject({ id: 'wsc', sourceCircle: 'c', sourceId: 'cc', sourceRev: 2, deleted: false });
    expect(data.catechisms[0]!.items).toEqual([{ id: 'q2', number: 2, question: 'Q2?', answerMd: 'A2' }, { id: 'q1', number: 1, question: 'Q1?', answerMd: 'A1' }]);
    expect(data.bookHighlights[0]).toMatchObject({ bookId: 'b', section: 2, blockStart: 4, color: 'yellow', uuid: 'bh1' });
    expect(data.bookBookmarks[0]).toMatchObject({ bookId: 'b', section: 2, block: 4, label: 'Key' });
    expect(data.bookProgress[0]).toEqual({ bookId: 'b', section: 2, block: 4, scrollOffset: 120, readSections: '0,1,2', updated: 141 });
    expect(data.crossLinks[0]).toMatchObject({ id: 'xl', sourceKind: 'book', sourceBookId: 'b', targetKind: 'bible', targetBookId: null });
  });

  it('maps settings to the Android DataStores (+ a web store Android ignores)', () => {
    const s = data.settings;
    expect(s.reader!.font_size_sp).toEqual({ type: 'float', value: '22.0', values: [] });
    expect(s.reader!.pos_book).toEqual({ type: 'int', value: '43', values: [] });
    expect(s.reader!.pos_updated).toEqual({ type: 'long', value: String(T), values: [] });
    expect(s.audio!.continuous_play).toEqual({ type: 'boolean', value: 'true', values: [] });
    expect(s.habit!.goal_type).toEqual({ type: 'string', value: 'MINUTES', values: [] });
    expect(s.habit!.last_mode!.value).toBe('LISTEN');
    expect(s.habit!.reminder_minutes!.value).toBe('450');
    expect(s.web).toMatchObject({ theme: { value: 'amoled' }, reduce_transparency: { value: 'true' }, font_family: { value: 'sans' } });
  });

  it('produces a file the codec reads back unchanged', () => {
    const f = buildBackup(docs, settings, new Date(T), 'x');
    expect(decodeBackup(encodeBackup(f))).toEqual({ file: f, skipped: {} });
  });
});

describe('web -> backup -> restore into an empty account -> backup', () => {
  it('round-trips every type (modulo the server-assigned timestamps and Room row ids)', () => {
    const first = buildBackup(docs, settings, new Date(T), 'x');
    // a tombstoned card that this account never had needs no tombstone: it is not written
    first.data.memoryCards = first.data.memoryCards.filter((c) => !c.deleted);
    const plan = planRestore(first, docsOf({}), 'replace', ids());
    const restored = applyOps(docsOf({}), plan.ops, T + 999);
    const second = buildBackup(restored, settings, new Date(T), 'x');
    // `created` / `updated` are stamped by the server on write, so compare everything else.
    const strip = (v: unknown): unknown => JSON.parse(JSON.stringify(v, (k, x) => (k === 'created' || k === 'updated' || k === 'id' && typeof x === 'number' ? undefined : x)));
    const withoutBookUuid = (d: typeof second.data) => ({ ...d, bookHighlights: d.bookHighlights.map((h) => ({ ...h, uuid: '' })), highlights: d.highlights });
    const a = strip(withoutBookUuid(first.data)) as typeof first.data;
    const b = strip(withoutBookUuid(second.data)) as typeof first.data;
    // highlight ids are regenerated; every other collection keeps its doc ids
    expect(b).toEqual(a);
    // the book highlight keeps its cloud id because the backup carried it as uuid
    expect(second.data.bookHighlights[0]!.uuid).toBe('bh1');
  });
});
