import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { decodeBackup } from './codec';
import { planRestore, summarize, type WriteOp } from './plan';
import { applyOps, doc, docsOf, ids, liveOf } from './testing';
import { emptyData, type BackupFile } from './types';

const android = (): BackupFile => decodeBackup(readFileSync(resolve(__dirname, '__fixtures__/android-backup-v7.json'), 'utf8')).file;
const file = (data: Partial<BackupFile['data']>, version = 7): BackupFile => ({ format: 'word-backup', version, createdAt: 'x', appVersion: '', data: { ...emptyData(), ...data } });
const puts = (ops: WriteOp[], name: string) => ops.filter((o) => o.op === 'put' && o.name === name);
const removes = (ops: WriteOp[], name: string) => ops.filter((o) => o.op === 'remove' && o.name === name).map((o) => o.id);
const note = (id: string, updated: number, extra: Partial<BackupFile['data']['notes'][number]> = {}) => ({
  id, kind: 'free', title: id, bodyMd: '', anchorStart: null, anchorEnd: null, tags: [], created: 1, updated, deleted: false, day: null, planId: null, planDay: null,
  bookId: null, bookTitle: null, bookSection: null, bookStart: null, bookEnd: null, bookQuote: null, ...extra,
});

describe('notes', () => {
  const have = docsOf({ notes: [doc<'notes'>('a', { kind: 'free', title: 'local', bodyMd: 'x', tags: [] }, { updated: 5_000 })] });

  it('MERGE keeps a present note that is not older than the backup copy, and takes a newer backup copy', () => {
    expect(planRestore(file({ notes: [note('a', 5_000)] }), have, 'merge').ops).toEqual([]); // equal timestamps: local wins
    expect(planRestore(file({ notes: [note('a', 4_999)] }), have, 'merge').ops).toEqual([]);
    const newer = planRestore(file({ notes: [note('a', 5_001)] }), have, 'merge');
    expect(puts(newer.ops, 'notes')).toHaveLength(1);
    expect(newer.counts.find((c) => c.label === 'notes')).toMatchObject({ incoming: 1, written: 1 });
  });

  it('MERGE adds missing notes and revives a tombstoned one regardless of timestamps', () => {
    const gone = docsOf({ notes: [doc<'notes'>('a', { kind: 'free', title: '', bodyMd: '', tags: [] }, { updated: 9_999_999, deleted: true })] });
    const plan = planRestore(file({ notes: [note('a', 1), note('b', 1)] }), gone, 'merge');
    expect(plan.ops.map((o) => o.id).sort()).toEqual(['a', 'b']);
  });

  it('REPLACE writes every backup note and tombstones the others', () => {
    const plan = planRestore(file({ notes: [note('b', 1)] }), have, 'replace');
    expect(puts(plan.ops, 'notes').map((o) => o.id)).toEqual(['b']);
    expect(removes(plan.ops, 'notes')).toEqual(['a']);
    // a present identical note is left alone, even in REPLACE
    const same = docsOf({ notes: [doc<'notes'>('b', { kind: 'free', title: 'b', bodyMd: '', tags: [] })] });
    expect(planRestore(file({ notes: [note('b', 1)] }), same, 'replace').ops).toEqual([]);
  });

  it('maps every note field, clamps to the rules limits and falls back to free for unknown kinds', () => {
    const plan = planRestore(
      file({ notes: [note('x', 1, { kind: 'mystery', title: 't'.repeat(600), tags: ['a', 'a', ...Array.from({ length: 60 }, (_, i) => `t${i}`)], day: '2026-01-02', bookId: 'b', bookSection: 3, bookQuote: 'q' })] }),
      docsOf({}),
      'merge',
    );
    const data = (plan.ops[0] as { data: Record<string, unknown> }).data;
    expect(data.kind).toBe('free');
    expect((data.title as string).length).toBe(500);
    expect((data.tags as string[]).length).toBe(50);
    expect(data).toMatchObject({ day: '2026-01-02', bookId: 'b', bookSection: 3, bookQuote: 'q', anchorStart: undefined });
  });

  it('skips notes with unusable ids', () => {
    const plan = planRestore(file({ notes: [note('a/b', 1), note('', 1)] }), docsOf({}), 'merge');
    expect(plan.ops).toEqual([]);
  });
});

describe('highlights', () => {
  const hl = (start: number, end: number, color: string, updated: number) => ({ id: 0, verseStart: start, verseEnd: end, color, created: 1, updated });
  const have = docsOf({ highlights: [doc<'highlights'>('h1', { verseStart: 10, verseEnd: 20, color: 'yellow' })] });
  const final = (p: ReturnType<typeof planRestore>, base = have) => liveOf(applyOps(base, p.ops), 'highlights').map((h) => [h.verseStart, h.verseEnd, h.color]).sort((a, b) => (a[0] as number) - (b[0] as number));

  it('paints over overlapping ranges, trimming or splitting them (Android HighlightMath); the left part keeps its id', () => {
    const plan = planRestore(file({ highlights: [hl(14, 15, 'blue', 5)] }), have, 'merge', ids());
    expect(final(plan)).toEqual([[10, 13, 'yellow'], [14, 15, 'blue'], [16, 20, 'yellow']]);
    const left = plan.ops.find((o) => o.op === 'put' && o.id === 'h1');
    expect(left).toMatchObject({ data: { verseStart: 10, verseEnd: 13 } });
  });

  it('later entries win over earlier ones that overlap, whatever the file order', () => {
    const plan = planRestore(file({ highlights: [hl(30, 34, 'red', 9), hl(32, 40, 'green', 3)] }), docsOf({}), 'merge', ids());
    expect(final(plan, docsOf({}))).toEqual([[32, 40, 'green'].length ? [30, 34, 'red'] : [], [35, 40, 'green']]);
  });

  it('replaces a range that is fully covered, and clears an identical one as already there', () => {
    expect(final(planRestore(file({ highlights: [hl(5, 25, 'green', 1)] }), have, 'merge', ids()))).toEqual([[5, 25, 'green']]);
    expect(planRestore(file({ highlights: [hl(10, 20, 'yellow', 1)] }), have, 'merge', ids()).ops).toEqual([]);
  });

  it('REPLACE tombstones highlights that are not in the backup and keeps an identical one without rewriting it', () => {
    const plan = planRestore(file({ highlights: [hl(10, 20, 'yellow', 1), hl(50, 51, 'blue', 2)] }), have, 'replace', ids());
    expect(removes(plan.ops, 'highlights')).toEqual([]);
    expect(final(plan)).toEqual([[10, 20, 'yellow'], [50, 51, 'blue']]);
    expect(removes(planRestore(file({ highlights: [hl(50, 51, 'blue', 2)] }), have, 'replace', ids()).ops, 'highlights')).toEqual(['h1']);
  });

  it('normalises unknown colours to yellow and drops inverted ranges', () => {
    const plan = planRestore(file({ highlights: [hl(1, 2, 'chartreuse', 1), hl(9, 3, 'red', 1)] }), docsOf({}), 'merge', ids());
    expect(final(plan, docsOf({}))).toEqual([[1, 2, 'yellow']]);
  });
});

describe('add-if-missing types', () => {
  it('bookmarks and verse flags: an existing one is left alone (Android INSERT IGNORE); REPLACE overwrites', () => {
    const have = docsOf({
      bookmarks: [doc<'bookmarks'>('43003016', { label: 'mine' })],
      verseFlags: [doc<'verseFlags'>('43003016', { positionMs: 1 })],
    });
    const f = file({ bookmarks: [{ id: 1, verseId: 43003016, label: 'theirs', created: 1 }, { id: 2, verseId: 1001001, label: 'n', created: 1 }], verseFlags: [{ verseId: 43003016, positionMs: 9, created: 1 }] });
    const merge = planRestore(f, have, 'merge');
    expect(merge.ops.map((o) => `${o.name}/${o.id}`)).toEqual(['bookmarks/1001001']);
    const replace = planRestore(f, have, 'replace');
    expect(puts(replace.ops, 'bookmarks').map((o) => o.id).sort()).toEqual(['1001001', '43003016']);
    expect(puts(replace.ops, 'verseFlags')).toHaveLength(1);
  });

  it('sessions are matched by (start, kind), accept either case, and are never duplicated', () => {
    const have = docsOf({ sessions: [doc<'sessions'>('s1', { start: 100, end: 200, kind: 'read', verseStart: 1, verseEnd: 2, seconds: 100 })] });
    const f = file({ sessions: [{ start: 100, end: 999, kind: 'READ', verseStart: 1, verseEnd: 2, seconds: 5 }, { start: 100, end: 150, kind: 'listen', verseStart: 1, verseEnd: 2, seconds: 50 }, { start: 7, end: 8, kind: 'weird', verseStart: 1, verseEnd: 2, seconds: 1 }] });
    const merge = planRestore(f, have, 'merge', ids());
    expect(merge.ops).toHaveLength(1);
    expect(merge.ops[0]).toMatchObject({ op: 'put', name: 'sessions', data: { start: 100, kind: 'listen' } });
    const again = planRestore(f, applyOps(have, merge.ops), 'merge', ids());
    expect(again.ops).toEqual([]);
    const replace = planRestore(f, have, 'replace', ids());
    expect(replace.ops.find((o) => o.id === 's1')).toMatchObject({ data: { end: 999, seconds: 5 } }); // same doc reused
  });

  it('prayer groups and people are added when missing and never overwritten; memberships are added', () => {
    const have = docsOf({
      prayerGroups: [doc<'prayerGroups'>('g1', { name: 'Mine', sort: 0 })],
      prayerPeople: [doc<'prayerPeople'>('p1', { name: 'Local name', note: '', groupIds: ['g1'] })],
    });
    const f = file({
      prayerGroups: [{ id: 'g1', name: 'Theirs', sort: 5, created: 1 }, { id: 'g2', name: 'New', sort: 1, created: 1 }],
      prayerPeople: [{ id: 'p1', name: 'Their name', note: 'n', groupIds: ['g2', 'nope'], created: 1, updated: 1 }, { id: 'p2', name: 'P2', note: '', groupIds: ['g1', 'zzz'], created: 1, updated: 1 }],
    });
    const plan = planRestore(f, have, 'merge');
    const after = applyOps(have, plan.ops);
    expect(liveOf(after, 'prayerGroups').map((g) => [g.id, g.name])).toEqual([['g1', 'Mine'], ['g2', 'New']]);
    const people = Object.fromEntries(liveOf(after, 'prayerPeople').map((p) => [p.id, p]));
    expect(people.p1).toMatchObject({ name: 'Local name', groupIds: ['g1', 'g2'] });
    expect(people.p2).toMatchObject({ name: 'P2', groupIds: ['g1'] });
  });

  it('prayers: inserted when missing, replaced when newer (passages added, reminders kept), links to missing rows dropped', () => {
    const base = { title: 'old', details: '', status: 'active' as const, answerNote: '', prayedCount: 0, verses: [{ start: 1, end: 2 }], reminders: [{ minuteOfDay: 1, days: 1, enabled: true }] };
    const have = docsOf({ prayers: [doc<'prayers'>('r1', base, { updated: 5_000 })] });
    const dto = (id: string, updated: number) => ({
      id, title: 'new', details: 'd', personId: 'ghost', groupId: null, status: 'answered', created: 1, updated, answeredAt: 3, answerNote: 'yes', prayedCount: 4, lastPrayed: 2,
      passages: [{ start: 1, end: 2 }, { start: 5, end: 6 }], reminders: [{ minuteOfDay: 9, days: 9, date: null, enabled: true }],
    });
    const older = planRestore(file({ prayers: [dto('r1', 4_000)] }), have, 'merge');
    expect(older.ops).toEqual([]);
    const newer = applyOps(have, planRestore(file({ prayers: [dto('r1', 6_000), dto('r2', 1)] }), have, 'merge').ops);
    const r1 = liveOf(newer, 'prayers').find((p) => p.id === 'r1')!;
    expect(r1).toMatchObject({ title: 'new', status: 'answered', prayedCount: 4 });
    expect(r1.personId).toBeUndefined();
    expect(r1.verses).toEqual([{ start: 1, end: 2 }, { start: 5, end: 6 }]);
    expect(r1.reminders).toEqual(base.reminders);
    const r2 = liveOf(newer, 'prayers').find((p) => p.id === 'r2')!;
    expect(r2.reminders).toEqual([{ minuteOfDay: 9, days: 9, enabled: true }]);
  });
});

describe('progress, plans, milestones', () => {
  it('chapter progress: MERGE takes the later times and larger counts, REPLACE overwrites', () => {
    const have = docsOf({ chapterProgress: [doc<'chapterProgress'>('43003', { readAt: 100, listenedAt: undefined, readCount: 5, listenCount: 0 })] });
    const f = file({ chapterProgress: [{ chapterId: 43003, readAt: 50, listenedAt: 70, readCount: 2, listenCount: 3 }, { chapterId: 43004, readAt: 1, listenedAt: null, readCount: 1, listenCount: 0 }] });
    const merged = liveOf(applyOps(have, planRestore(f, have, 'merge').ops), 'chapterProgress');
    expect(Object.fromEntries(merged.map((c) => [c.id, [c.readAt, c.listenedAt, c.readCount, c.listenCount]]))).toEqual({ '43003': [100, 70, 5, 3], '43004': [1, undefined, 1, 0] });
    const replaced = liveOf(applyOps(have, planRestore(f, have, 'replace').ops), 'chapterProgress');
    expect(replaced.find((c) => c.id === '43003')).toMatchObject({ readAt: 50, readCount: 2 });
  });

  it('plans: subscription, progress and override are joined per plan; MERGE unions progress days, REPLACE drops absent ones', () => {
    const have = docsOf({
      plans: [
        doc<'plans'>('niv-90', { startDate: '2025-01-01', mode: 'subscription', progress: { '1': { completedAt: 1, via: 'read' }, '9': { completedAt: 9, via: 'read' } }, override: '{"old":1}' }),
        doc<'plans'>('other', { startDate: '2025-02-02', mode: 'subscription', progress: {} }),
      ],
    });
    const f = file({
      plansSubscribed: [{ planId: 'niv-90', startDate: '2026-01-01', mode: 'calendar' }],
      planProgress: [{ planId: 'niv-90', day: 1, completedAt: 99, via: 'listen' }, { planId: 'orphan', day: 1, completedAt: 1, via: 'manual' }],
      planOverrides: [],
    });
    const merge = planRestore(f, have, 'merge');
    const m = liveOf(applyOps(have, merge.ops), 'plans');
    expect(m.find((p) => p.id === 'niv-90')).toMatchObject({ startDate: '2026-01-01', mode: 'calendar', progress: { '1': { completedAt: 99, via: 'listen' }, '9': { completedAt: 9, via: 'read' } }, override: '{"old":1}' });
    expect(m.map((p) => p.id)).toEqual(['niv-90', 'other']);
    expect(merge.warnings.join(' ')).toContain('1 plan with progress but no subscription');
    const replace = planRestore(f, have, 'replace');
    const r = liveOf(applyOps(have, replace.ops), 'plans');
    expect(r.map((p) => p.id)).toEqual(['niv-90']);
    expect(r[0]).toMatchObject({ progress: { '1': { completedAt: 99, via: 'listen' } } });
    expect(r[0]!.override).toBeUndefined();
  });

  it('custom plans and milestones are overwritten by id; REPLACE tombstones the rest', () => {
    const have = docsOf({
      customPlans: [doc<'customPlans'>('cp', { name: 'old', description: '', icon: 'x', json: '{}' }), doc<'customPlans'>('keep', { name: 'k', description: '', icon: 'x', json: '{}' })],
      milestones: [doc<'milestones'>('m', { achievedAt: 1, seen: false })],
    });
    const f = file({
      customPlans: [{ id: 'cp', name: 'new', description: 'd', icon: 'i', json: '{"a":1}', created: 1 }],
      milestones: [{ id: 'm', achievedAt: 5, seen: true }],
    });
    const merge = applyOps(have, planRestore(f, have, 'merge').ops);
    expect(liveOf(merge, 'customPlans').map((p) => [p.id, p.name])).toEqual([['cp', 'new'], ['keep', 'k']]);
    expect(liveOf(merge, 'milestones')[0]).toMatchObject({ achievedAt: 5, seen: true });
    const replace = applyOps(have, planRestore(f, have, 'replace').ops);
    expect(liveOf(replace, 'customPlans').map((p) => p.id)).toEqual(['cp']);
  });
});

describe('memory cards, reviews, catechisms', () => {
  const card = (id: string, updated: number, extra: Partial<BackupFile['data']['memoryCards'][number]> = {}) => ({
    id, verseStart: 1001001, verseEnd: 1001001, created: 1, updated, deleted: false, due: 1, stability: 1, difficulty: 1, reps: 1, lapses: 0, state: 2, step: 0, lastReview: null, clozeStage: 0, kind: 'verse', catechismId: null, itemId: null, ...extra,
  });
  const have = docsOf({
    memoryCards: [
      doc<'memoryCards'>('c1', { verseStart: 1001001, verseEnd: 1001001, due: 9, stability: 5, difficulty: 5, reps: 5, lapses: 0, state: 2, step: 0, clozeStage: 1 }, { updated: 5_000 }),
      doc<'memoryCards'>('c2', { verseStart: 1001001, verseEnd: 1001001, due: 9, stability: 5, difficulty: 5, reps: 5, lapses: 0, state: 2, step: 0, clozeStage: 1 }, { updated: 5_000 }),
    ],
    memoryReviews: [doc<'memoryReviews'>('c1_10', { cardId: 'c1', reviewedAt: 10, rating: 3, state: 0, elapsedDays: 0, scheduledDays: 1 })],
  });

  it('cards merge by id with the later updated winning; a newer deletion tombstones the present card', () => {
    const plan = planRestore(file({ memoryCards: [card('c1', 4_000, { reps: 1 }), card('c2', 6_000, { deleted: true }), card('c3', 1, { clozeStage: 99 })] }), have, 'merge');
    expect(removes(plan.ops, 'memoryCards')).toEqual(['c2']);
    expect(puts(plan.ops, 'memoryCards').map((o) => o.id)).toEqual(['c3']);
    expect((puts(plan.ops, 'memoryCards')[0] as unknown as { data: { clozeStage: number } }).data.clozeStage).toBe(4);
    const newer = planRestore(file({ memoryCards: [card('c1', 7_000, { reps: 9 })] }), have, 'merge');
    expect(puts(newer.ops, 'memoryCards')[0]).toMatchObject({ data: { reps: 9 } });
  });

  it('a catechism card keeps kind/catechismId/itemId; one missing its item stays a verse card', () => {
    const plan = planRestore(file({ memoryCards: [card('k1', 1, { kind: 'catechism', catechismId: 'c', itemId: 'i', verseStart: 0, verseEnd: 0 }), card('k2', 1, { kind: 'catechism', catechismId: 'c' })] }), docsOf({}), 'merge');
    const [k1, k2] = puts(plan.ops, 'memoryCards') as { data: Record<string, unknown> }[];
    expect(k1!.data).toMatchObject({ kind: 'catechism', catechismId: 'c', itemId: 'i' });
    expect('kind' in k2!.data).toBe(false);
  });

  it('reviews are added once, for known cards only', () => {
    const f = file({
      memoryCards: [card('c9', 1)],
      memoryReviews: [
        { cardId: 'c1', reviewedAt: 10, rating: 3, state: 0, elapsedDays: 0, scheduledDays: 1 },
        { cardId: 'c1', reviewedAt: 20, rating: 4, state: 1, elapsedDays: 1, scheduledDays: 2 },
        { cardId: 'c9', reviewedAt: 30, rating: 1, state: 0, elapsedDays: 0, scheduledDays: 0 },
        { cardId: 'ghost', reviewedAt: 40, rating: 1, state: 0, elapsedDays: 0, scheduledDays: 0 },
      ],
    });
    const plan = planRestore(f, have, 'merge');
    expect(puts(plan.ops, 'memoryReviews').map((o) => o.id).sort()).toEqual(['c1_20', 'c9_30']);
    expect(planRestore(f, applyOps(have, plan.ops), 'merge').ops.filter((o) => o.name === 'memoryReviews')).toEqual([]);
  });

  it('REPLACE only empties the deck when the file is version 6 or newer', () => {
    const f = file({ notes: [note('n', 1)] }, 5);
    expect(removes(planRestore(f, have, 'replace').ops, 'memoryCards')).toEqual([]);
    const v7 = file({ notes: [note('n', 1)] }, 7);
    expect(removes(planRestore(v7, have, 'replace').ops, 'memoryCards').sort()).toEqual(['c1', 'c2']);
    expect(removes(planRestore(v7, have, 'replace').ops, 'memoryReviews')).toEqual(['c1_10']);
  });

  it('catechisms merge by updated, bring their items, and a newer deletion tombstones', () => {
    const cat = (id: string, updated: number, extra: Partial<BackupFile['data']['catechisms'][number]> = {}) => ({
      id, title: id, description: '', sourceCircle: null, sourceId: null, sourceRev: null, created: 1, updated, deleted: false, items: [{ id: 'i1', number: 1, question: 'Q', answerMd: 'A' }], ...extra,
    });
    const have2 = docsOf({
      catechisms: [
        doc<'catechisms'>('a', { title: 'a', description: '', items: [] }, { updated: 5_000 }),
        doc<'catechisms'>('b', { title: 'b', description: '', items: [] }, { updated: 5_000 }),
      ],
    });
    const plan = planRestore(file({ catechisms: [cat('a', 4_000), cat('b', 6_000, { deleted: true }), cat('c', 1, { sourceCircle: 'x', sourceId: 'y', sourceRev: 3 })] }), have2, 'merge');
    expect(removes(plan.ops, 'catechisms')).toEqual(['b']);
    expect(puts(plan.ops, 'catechisms')).toHaveLength(1);
    expect(puts(plan.ops, 'catechisms')[0]).toMatchObject({ id: 'c', data: { items: [{ id: 'i1', n: 1, q: 'Q', a: 'A' }], source: { circle: 'x', id: 'y', rev: 3 } } });
  });
});

describe('book study', () => {
  it('book highlights are painted per book section', () => {
    const have = docsOf({ bookHighlights: [doc<'bookHighlights'>('u1', { bookId: 'b', section: 1, blockStart: 0, blockEnd: 10, color: 'yellow' }), doc<'bookHighlights'>('u2', { bookId: 'b', section: 2, blockStart: 0, blockEnd: 10, color: 'yellow' })] });
    const f = file({ bookHighlights: [{ id: 1, bookId: 'b', section: 1, blockStart: 4, blockEnd: 5, color: 'blue', created: 1, updated: 1, uuid: 'new-uuid' }] });
    const after = liveOf(applyOps(have, planRestore(f, have, 'merge', ids()).ops), 'bookHighlights');
    expect(after.filter((h) => h.section === 1).map((h) => [h.blockStart, h.blockEnd, h.color]).sort()).toEqual([[0, 3, 'yellow'], [4, 5, 'blue'], [6, 10, 'yellow']]);
    expect(after.find((h) => h.id === 'new-uuid')).toBeDefined();
    expect(after.find((h) => h.id === 'u2')).toMatchObject({ blockStart: 0, blockEnd: 10 });
  });

  it('book bookmarks are added when missing; progress MERGE unions readSections and the newer position wins', () => {
    const have = docsOf({
      bookBookmarks: [doc<'bookBookmarks'>('b:1:1', { bookId: 'b', section: 1, block: 1, label: 'mine' })],
      bookProgress: [doc<'bookProgress'>('b', { section: 5, block: 5, scrollOffset: 5, readSections: [1, 2] }, { updated: 5_000 })],
    });
    const f = file({
      bookBookmarks: [{ id: 1, bookId: 'b', section: 1, block: 1, label: 'theirs', created: 1 }, { id: 2, bookId: 'b', section: 1, block: 2, label: 'x', created: 1 }],
      bookProgress: [{ bookId: 'b', section: 1, block: 1, scrollOffset: 1, readSections: '2,3,x', updated: 4_000 }],
    });
    const merge = applyOps(have, planRestore(f, have, 'merge').ops);
    expect(liveOf(merge, 'bookBookmarks').map((b) => [b.id, b.label])).toEqual([['b:1:1', 'mine'], ['b:1:2', 'x']]);
    expect(liveOf(merge, 'bookProgress')[0]).toMatchObject({ section: 5, readSections: [1, 2, 3] }); // the local position is newer
    const f2 = file({ bookProgress: [{ bookId: 'b', section: 1, block: 1, scrollOffset: 1, readSections: '9', updated: 6_000 }] });
    expect(liveOf(applyOps(have, planRestore(f2, have, 'merge').ops), 'bookProgress')[0]).toMatchObject({ section: 1, readSections: [1, 2, 9] });
    const rep = applyOps(have, planRestore(f2, have, 'replace').ops);
    expect(liveOf(rep, 'bookProgress')[0]).toMatchObject({ readSections: [9] });
  });

  it('cross-links are written when missing or when the backup copy is not older', () => {
    const link = (updated: number, note: string) => ({
      id: 'x', sourceKind: 'bible', sourceBookId: null, sourceSection: null, sourceStart: 1, sourceEnd: 1, targetKind: 'book', targetBookId: 'b', targetSection: 1, targetStart: 1, targetEnd: 1, sourceLabel: '', targetLabel: '', note, created: 1, updated,
    });
    const have = docsOf({ crossLinks: [doc<'crossLinks'>('x', { sourceKind: 'bible', sourceStart: 1, sourceEnd: 1, targetKind: 'book', targetBookId: 'b', targetSection: 1, targetStart: 1, targetEnd: 1, sourceLabel: '', targetLabel: '', note: 'local' }, { updated: 5_000 })] });
    expect(planRestore(file({ crossLinks: [link(4_999, 'old')] }), have, 'merge').ops).toEqual([]);
    expect(puts(planRestore(file({ crossLinks: [link(5_000, 'same age')] }), have, 'merge').ops, 'crossLinks')).toHaveLength(1);
    expect(puts(planRestore(file({ crossLinks: [link(1, 'replace')] }), have, 'replace').ops, 'crossLinks')).toHaveLength(1);
  });

  it('REPLACE leaves book data alone for a version 6 file', () => {
    const have = docsOf({ bookBookmarks: [doc<'bookBookmarks'>('b:1:1', { bookId: 'b', section: 1, block: 1, label: '' })], bookHighlights: [doc<'bookHighlights'>('u', { bookId: 'b', section: 1, blockStart: 0, blockEnd: 1, color: 'red' })] });
    expect(planRestore(file({}, 6), have, 'replace').ops).toEqual([]);
    expect(planRestore(file({}, 7), have, 'replace').ops.map((o) => `${o.op}:${o.name}`).sort()).toEqual(['remove:bookBookmarks', 'remove:bookHighlights']);
  });
});

describe('whole Android backup', () => {
  it('restores into an empty account, and a second MERGE of the same file changes nothing but highlights ids', () => {
    const f = android();
    const first = planRestore(f, docsOf({}), 'merge', ids());
    expect(first.ops.length).toBeGreaterThan(30);
    expect(first.warnings.join(' ')).toContain('1 reading partner check-in were not restored');
    expect(first.warnings.join(' ')).toContain('1 plan with progress but no subscription');
    const after = applyOps(docsOf({}), first.ops);
    expect(liveOf(after, 'notes').map((n) => n.id)).toEqual(['n1', 'n2', 'n3', 'n4', 'n-book', 'n-gone']); // Android restores a note flagged deleted as live (copy(deleted = false))
    expect(liveOf(after, 'highlights').map((h) => [h.verseStart, h.verseEnd, h.color]).sort()).toEqual([[43003016, 43003016, 'yellow'], [43003017, 43003017, 'blue'], [43003018, 43003018, 'yellow']]);
    expect(liveOf(after, 'sessions').map((s) => s.kind)).toEqual(['read', 'listen']);
    expect(liveOf(after, 'memoryCards').map((c) => c.id)).toEqual(['m1', 'm3']);
    expect(liveOf(after, 'memoryReviews').map((c) => c.id)).toEqual(['m1_4000']);
    expect(liveOf(after, 'prayers').find((p) => p.id === 'r2')!.personId).toBeUndefined(); // "ghost" person
    expect(liveOf(after, 'prayerPeople')[0]!.groupIds).toEqual(['fam']); // "missing" group dropped
    expect(liveOf(after, 'plans').find((p) => p.id === 'niv-90')).toMatchObject({ mode: 'calendar', override: '{"days":[1]}', progress: { '1': { via: 'listen' }, '2': { via: 'read' } } });
    expect(first.settings).toMatchObject({ reader: { fontSize: 21.5, lineHeight: 1.8, showHeadings: false }, audio: { continuous: false, speed: 1.25 }, habit: { goalType: 'chapters', goalValue: 2, streakRule: 'goal_met', reminderMode: 'fixed', fixedReminderMinute: 480, weeklySummary: false }, lastMode: 'listen', readerPosition: { book: 43, chapter: 3, verse: 16, scrollOffset: 40, updatedAt: 1700000000000 } });
    // idempotent: everything is now present, so only the (re-painted) highlights ranges are identical and nothing else is written
    const second = planRestore(f, after, 'merge', ids('again'));
    expect(second.ops).toEqual([]);
    const replaced = planRestore(f, after, 'replace', ids('again'));
    expect(replaced.ops).toEqual([]);
  });

  it('summarises like Android', () => {
    const plan = planRestore(android(), docsOf({}), 'replace', ids());
    expect(summarize(plan.counts, 'replace')).toMatch(/^Replaced with backup: 6 notes, 2 highlights, 2 bookmarks,/);
    expect(summarize(plan.counts, 'merge')).toMatch(/^Merged backup:/);
  });
});
