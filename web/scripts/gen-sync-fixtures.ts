/**
 * Generates JSON fixtures for the Android sync parity test from the REAL web codecs.
 * Run from web/:  npx vite-node scripts/gen-sync-fixtures.ts
 * Output: ../core/sync/src/test/resources/fixtures/<collection>.json and settings.json
 */
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { deepStrictEqual } from 'node:assert';
import { codecs } from '../src/data/codec';
import { parseSettings } from '../src/data/settingsModel';
import type { CollectionMap, CollectionName } from '../src/data/schema';

const here = dirname(fileURLToPath(import.meta.url));
const outDir = resolve(here, '../../core/sync/src/test/resources/fixtures');
mkdirSync(outDir, { recursive: true });

const T0 = 1_700_000_000_000; // 2023-11-14T22:13:20Z
const DAY = 86_400_000;
const ts = (ms: number) => ({ __ts: ms });

type Entry<N extends CollectionName> = { id: string; data: CollectionMap[N]; created?: number; updated?: number; deleted?: boolean };
const uuid = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;

const sets: { [N in CollectionName]: Entry<N>[] } = {
  notes: [
    { id: uuid(1), data: { kind: 'free', title: 'Quiet thoughts ✨', bodyMd: '# Heading\n\nLine two with emoji 🙏 and unicode: café, שלום, 你好\n\n- a\n- b\n\ttabbed "quotes" \\ backslash', tags: ['prayer', 'café', '📖'] } },
    { id: uuid(2), data: { kind: 'verse', title: '', bodyMd: 'Born again.', tags: [], anchorStart: 43003003, anchorEnd: 43003005 }, created: T0 + 1000, updated: T0 + 5000 },
    { id: uuid(3), data: { kind: 'chapter', title: 'John 3', bodyMd: 'Chapter-level note', tags: ['john'], anchorStart: 43003000, anchorEnd: 43003999 }, created: T0 + 2000 },
    { id: uuid(4), data: { kind: 'chapter', title: 'Run of chapters', bodyMd: 'Spans John 3-4', tags: [], anchorStart: 43003000, anchorEnd: 43004999 }, created: T0 + 2500 },
    { id: uuid(5), data: { kind: 'plan', title: 'Plan day', bodyMd: 'Reflection', tags: ['plan'], planId: 'bible-in-a-year', planDay: 12, day: '2024-01-12' }, created: T0 + 3000 },
    { id: uuid(6), data: { kind: 'day', title: '2024-01-12', bodyMd: 'Journal for the day\nsecond line', tags: [], day: '2024-01-12' }, created: T0 + 4000 },
    { id: uuid(7), data: { kind: 'verse', title: 'Every optional', bodyMd: 'x', tags: ['a'], anchorStart: 1001001, anchorEnd: 1001001, day: '2024-02-01', planId: 'p', planDay: 1 }, created: T0 + 4500 },
    { id: uuid(8), data: { kind: 'free', title: 'Deleted note', bodyMd: 'gone', tags: [] }, created: T0 + 5000, deleted: true },
    { id: uuid(9), data: { kind: 'book', title: 'Restless heart', bodyMd: 'Compare [[Psalm 42#1]]', tags: ['augustine'], bookId: 'confessions-1', bookTitle: 'Confessions', bookSection: 0, bookStart: 2, bookEnd: 3, bookQuote: 'You have made us for yourself' }, created: T0 + 5500 },
  ],
  highlights: [
    ...(['yellow', 'green', 'blue', 'red', 'purple', 'orange'] as const).map((color, i): Entry<'highlights'> => ({
      id: uuid(100 + i), data: { verseStart: 43003016 + i, verseEnd: 43003016 + i + (i % 2), color }, created: T0 + i,
    })),
    { id: uuid(110), data: { verseStart: 19119105, verseEnd: 19119105, color: 'blue' }, created: T0 + 50, deleted: true },
  ],
  bookmarks: [
    { id: '43003016', data: { label: 'God so loved' }, created: T0 },
    { id: '1001001', data: { label: '' }, created: T0 + 1 },
    { id: '19023001', data: { label: 'Shepherd 🐑\nline2' }, created: T0 + 2 },
    { id: '66022021', data: { label: 'old' }, created: T0 + 3, deleted: true },
  ],
  sessions: [
    { id: uuid(200), data: { start: T0, end: T0 + 600_000, kind: 'read', verseStart: 43003001, verseEnd: 43003036, seconds: 600 } },
    { id: uuid(201), data: { start: T0 + DAY, end: T0 + DAY + 1_200_000, kind: 'listen', verseStart: 19023001, verseEnd: 19023006, seconds: 1200 } },
    { id: uuid(202), data: { start: T0 + 2 * DAY, end: T0 + 2 * DAY, kind: 'read', verseStart: 0, verseEnd: 0, seconds: 0 } },
  ],
  chapterProgress: [
    { id: '43003', data: { readAt: T0, listenedAt: T0 + DAY, readCount: 3, listenCount: 1 } },
    { id: '1001', data: { readCount: 1, listenCount: 0, readAt: T0 } },
    { id: '19023', data: { listenedAt: T0 + 2 * DAY, readCount: 0, listenCount: 2 } },
    { id: '66022', data: { readCount: 0, listenCount: 0 } },
  ],
  plans: [
    { id: 'bible-in-a-year', data: { startDate: '2024-01-01', mode: 'subscription', progress: { '1': { completedAt: T0, via: 'read' }, '2': { completedAt: T0 + DAY, via: 'listen' }, '3': { completedAt: T0 + 2 * DAY, via: 'manual' } } } },
    { id: uuid(300), data: { startDate: '2024-03-10', mode: 'subscription', progress: {}, override: '{"name":"Catch-up","days":[{"readings":["John 1"]}]}' } },
    { id: 'gospels-30', data: { startDate: '2023-12-01', mode: 'subscription', progress: { '10': { completedAt: T0, via: 'read' } } }, deleted: true },
  ],
  customPlans: [
    { id: uuid(400), data: { name: 'My plan', description: 'A custom plan', icon: 'star', json: '{"id":"x","name":"My plan","days":[{"readings":[{"book":43,"chapter":1}]}]}' } },
    { id: uuid(401), data: { name: 'Minimal', description: '', icon: 'menu_book', json: '{}' } },
  ],
  milestones: [
    { id: 'first_chapter', data: { achievedAt: T0, seen: true } },
    { id: 'streak_7', data: { achievedAt: T0 + 7 * DAY, seen: false } },
  ],
  verseFlags: [
    { id: '43003016', data: {} },
    { id: '43003000', data: { positionMs: 123456 } },
    { id: '1001000', data: { positionMs: 0 } },
  ],
  prayers: [
    { id: uuid(500), data: { title: 'Wisdom', details: 'For the new job 🙏\nline2', status: 'active', answerNote: '', prayedCount: 4, lastPrayed: T0 + DAY, verses: [{ start: 59001005, end: 59001005 }, { start: 20003005, end: 20003006 }], reminders: [{ minuteOfDay: 450, days: 0b0011111, enabled: true }, { minuteOfDay: 1260, days: 0b1100000, enabled: false }] }, created: T0 },
    { id: uuid(501), data: { title: 'Healing for Sam', details: '', personId: uuid(600), status: 'answered', answeredAt: T0 + 5 * DAY, answerNote: 'Fully recovered', prayedCount: 12, lastPrayed: T0 + 4 * DAY, verses: [], reminders: [{ minuteOfDay: 480, days: 0, date: '2024-02-14', enabled: true }, { minuteOfDay: 600, days: 0, date: '2024-02-15', enabled: false }] }, created: T0 + 1 },
    { id: uuid(502), data: { title: 'Small group', details: 'Group prayer', groupId: uuid(700), status: 'active', answerNote: '', prayedCount: 0, verses: [], reminders: [] }, created: T0 + 2 },
    { id: uuid(503), data: { title: 'Both', details: '', personId: uuid(601), groupId: uuid(700), status: 'active', answerNote: '', prayedCount: 1, verses: [], reminders: [] }, created: T0 + 3 },
    { id: uuid(504), data: { title: 'Deleted prayer', details: '', status: 'active', answerNote: '', prayedCount: 0, verses: [], reminders: [] }, created: T0 + 4, deleted: true },
  ],
  prayerPeople: [
    { id: uuid(600), data: { name: 'Sam', note: 'Friend from church', groupIds: [uuid(700), uuid(701)] } },
    { id: uuid(601), data: { name: 'María 💛', note: '', groupIds: [] } },
  ],
  prayerGroups: [
    { id: uuid(700), data: { name: 'Family', sort: 0 } },
    { id: uuid(701), data: { name: 'Church', sort: 1 } },
    { id: uuid(702), data: { name: 'Work', sort: 10 } },
  ],
  bookHighlights: [
    { id: uuid(800), data: { bookId: 'confessions-1', section: 0, blockStart: 2, blockEnd: 3, color: 'yellow' }, created: T0 },
    { id: uuid(801), data: { bookId: 'confessions-1', section: 1, blockStart: 1, blockEnd: 1, color: 'blue' }, created: T0 + 1, deleted: true },
  ],
  bookBookmarks: [
    { id: 'confessions-1:0:2', data: { bookId: 'confessions-1', section: 0, block: 2, label: 'Opening prayer' }, created: T0 },
    { id: 'confessions-1:1:0', data: { bookId: 'confessions-1', section: 1, block: 0, label: '' }, created: T0 + 1, deleted: true },
  ],
  bookProgress: [
    { id: 'confessions-1', data: { section: 1, block: 4, scrollOffset: 120, readSections: [0, 1] }, created: T0 },
  ],
  crossLinks: [
    { id: uuid(900), data: { sourceKind: 'book', sourceBookId: 'confessions-1', sourceSection: 0, sourceStart: 2, sourceEnd: 3, targetKind: 'bible', targetStart: 19042001, targetEnd: 19042002, sourceLabel: 'Confessions I.2', targetLabel: 'Psalm 42:1-2', note: 'Longing for God' }, created: T0 },
    { id: uuid(901), data: { sourceKind: 'bible', sourceStart: 43003016, sourceEnd: 43003016, targetKind: 'book', targetBookId: 'mere-1', targetSection: 3, targetStart: 5, targetEnd: 5, sourceLabel: 'John 3:16', targetLabel: 'Mere Christianity III.5', note: '' }, created: T0 + 1, deleted: true },
  ],
};

const strip = (o: Record<string, unknown>) => Object.fromEntries(Object.entries(o).filter(([, v]) => v !== undefined));
const counts: Record<string, number> = {};
const write = (name: string, value: unknown) => writeFileSync(resolve(outDir, `${name}.json`), JSON.stringify(value, null, 2) + '\n');

for (const name of Object.keys(sets) as CollectionName[]) {
  const codec = codecs[name] as { encode(d: unknown): Record<string, unknown>; parse(r: Record<string, unknown>): unknown };
  const out = (sets[name] as Entry<CollectionName>[]).map((e, i) => {
    const encoded = strip(codec.encode(e.data));
    // round-trip: parsing the written fields must give back exactly the typed data
    deepStrictEqual(codec.parse(encoded), e.data, `${name}/${e.id} does not round-trip`);
    const created = e.created ?? T0 + i * 10;
    const fields = { ...encoded, created: ts(created), updated: ts(e.updated ?? created + 100), deleted: e.deleted ?? false };
    return { id: e.id, fields };
  });
  counts[name] = out.length;
  write(name, out);
}

// ---- settings ----
const fullRaw = {
  appearance: { theme: 'amoled', reduceTransparency: true, reduceMotion: true },
  reader: { fontSize: 22, lineHeight: 1.8, fontFamily: 'sans', showVerseNumbers: false, showHeadings: false, strongsTap: false, followAlong: false, paragraphs: false },
  audio: { continuous: false, speed: 1.5 },
  habit: { goalType: 'chapters', goalValue: 3, streakRule: 'goal_met', remindersEnabled: false, reminderMode: 'fixed', fixedReminderMinute: 1260, weeklySummary: false },
  readerPosition: { book: 43, chapter: 3, verse: 16, scrollOffset: 240, updatedAt: T0 },
  lastMode: 'listen',
  updated: ts(T0 + 1000),
};
const clampRaw = {
  appearance: { theme: 'neon', reduceTransparency: 'yes' },
  reader: { fontSize: 99, lineHeight: 0.5, fontFamily: 'comic' },
  audio: { speed: 9 },
  habit: { goalType: 'steps', goalValue: 5000.6, fixedReminderMinute: 5000 },
  readerPosition: { book: 99, chapter: 0, verse: 5000, scrollOffset: -5 },
  lastMode: 'sleep',
  futureField: { nested: [1, 2, 3], note: 'must be preserved by Android merge writes' },
};
const lowRaw = { reader: { fontSize: 1, lineHeight: 9 }, audio: { speed: 0.1 }, habit: { goalValue: 0, fixedReminderMinute: -10 }, readerPosition: { book: 0, chapter: 5.9, verse: -3, scrollOffset: 2e9 } };
const cases = [
  { name: 'full', raw: fullRaw },
  { name: 'empty', raw: {} },
  { name: 'out_of_range_with_future_field', raw: clampRaw },
  { name: 'clamp_low', raw: lowRaw },
  { name: 'wrong_types', raw: { appearance: 'x', reader: [1], audio: null, habit: 5, readerPosition: { book: 'a' } } },
].map((c) => ({ name: c.name, raw: c.raw, parsed: JSON.parse(JSON.stringify(parseSettings(c.raw))) }));
write('settings', { cases });

for (const [n, c] of Object.entries(counts)) console.log(`${n}.json: ${c} docs`);
console.log(`settings.json: ${cases.length} cases\n-> ${outDir}`);
