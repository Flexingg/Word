import { describe, expect, it } from 'vitest';
import {
  ALL,
  PrayerIndex,
  describeReminder,
  dueToday,
  fromTimeInput,
  nextReminder,
  parsePassage,
  passageFetchRange,
  passageLabel,
  prayNowQueue,
  type Group,
  type Person,
  type Prayer,
} from './model';

const meta = { created: new Date(0), deleted: false, pending: false };
const group = (id: string, name: string, sort: number): Group => ({ id, name, sort, updated: new Date(0), ...meta });
const person = (id: string, name: string, groupIds: string[] = []): Person => ({ id, name, note: '', groupIds, updated: new Date(0), ...meta });
const prayer = (id: string, o: Partial<Prayer> = {}): Prayer => ({
  id,
  title: id,
  details: '',
  status: 'active',
  answerNote: '',
  prayedCount: 0,
  verses: [],
  reminders: [],
  updated: new Date(o.lastPrayed ?? 1000 * Number(id.length)),
  ...meta,
  ...o,
});

const fam = group('fam', 'Family', 0);
const church = group('church', 'Church', 1);
const anna = person('anna', 'Anna', ['fam', 'church']);
const ben = person('ben', 'Ben');
const prayers = [
  prayer('mine', { updated: new Date(5) }),
  prayer('annaJob', { personId: 'anna', updated: new Date(4) }),
  prayer('benHealth', { personId: 'ben', updated: new Date(3), title: 'Healing' }),
  prayer('building', { groupId: 'church', updated: new Date(2) }),
  prayer('annaAnswered', { personId: 'anna', status: 'answered', answeredAt: new Date(2026, 10, 20).getTime() }),
  prayer('oldAnswer', { status: 'answered', answeredAt: new Date(2026, 9, 2).getTime() }),
];
const index = new PrayerIndex(prayers, [anna, ben], [fam, church]);
const ids = (s: { prayers: Prayer[] }[]) => s.flatMap((x) => x.prayers.map((p) => p.id));

describe('PrayerIndex (parity with Android PrayerIndexTest)', () => {
  it('by person: my prayers, people alphabetically, whole groups', () => {
    const s = index.praying('person', ALL, '');
    expect(s.map((x) => x.title)).toEqual(['My prayer life', 'Anna', 'Ben', 'Church']);
    expect(s[1]!.subtitle).toBe('Family · Church');
    expect(ids([s[1]!])).toEqual(['annaJob']);
  });

  it('by group files a person under each of their groups', () => {
    const s = index.praying('group', ALL, '');
    expect(s.map((x) => x.title)).toEqual(['My prayer life', 'Family', 'Church', 'Not in a group']);
    expect(ids([s[1]!])).toEqual(['annaJob']);
    expect(ids([s[2]!])).toEqual(['annaJob', 'building']);
    expect(ids([s[3]!])).toEqual(['benHealth']);
  });

  it('filters by group, me and text', () => {
    expect(ids(index.praying('person', { kind: 'group', id: 'church' }, ''))).toEqual(['annaJob', 'building']);
    expect(ids(index.praying('person', { kind: 'me' }, ''))).toEqual(['mine']);
    expect(ids(index.praying('person', ALL, 'heal'))).toEqual(['benHealth']);
    expect(ids(index.praying('person', ALL, 'anna'))).toEqual(['annaJob']);
  });

  it('answered are newest first by month; people and counts', () => {
    const s = index.answered(ALL, '');
    expect(s.map((x) => x.title)).toEqual(['November 2026', 'October 2026']);
    expect(ids([s[0]!])).toEqual(['annaAnswered']);
    expect(index.peopleIn({ kind: 'group', id: 'fam' }, '').map((p) => p.id)).toEqual(['anna']);
    expect(index.counts('anna')).toEqual([1, 1]);
  });
});

describe('pray now', () => {
  const now = new Date(2026, 11, 3, 12).getTime();
  const today = new Date(2026, 11, 3, 8).getTime();
  const yesterday = new Date(2026, 11, 2, 8).getTime();
  it('skips prayers already prayed today, never-prayed before stale, reminders first', () => {
    const list = [
      prayer('prayedToday', { lastPrayed: today }),
      prayer('stale', { lastPrayed: yesterday }),
      prayer('fresh'),
      prayer('rem', { lastPrayed: yesterday, reminders: [{ minuteOfDay: 480, days: 0b1111111, enabled: true }] }),
      prayer('done', { status: 'answered' }),
    ];
    const idx = new PrayerIndex(list, [], []);
    expect(prayNowQueue(idx, now).map((p) => p.id)).toEqual(['rem', 'fresh', 'stale']);
    expect(prayNowQueue(idx, now, true).map((p) => p.id)).toEqual(['rem', 'fresh', 'stale', 'prayedToday']);
  });
});

describe('reminders', () => {
  it('describes', () => {
    expect(describeReminder({ minuteOfDay: 420, days: 127, enabled: true })).toBe('Every day at 7:00 AM');
    expect(describeReminder({ minuteOfDay: 390, days: 31, enabled: true })).toBe('Weekdays at 6:30 AM');
    expect(describeReminder({ minuteOfDay: 1260, days: 0b0010101, enabled: true })).toBe('Mon, Wed, Fri at 9:00 PM');
    expect(describeReminder({ minuteOfDay: 480, days: 0, date: '2026-12-03', enabled: true })).toBe('Once, Thu Dec 3 at 8:00 AM');
    expect(describeReminder({ minuteOfDay: 0, days: 0, enabled: true })).toBe('Once at 12:00 AM');
  });

  it('computes the next fire time and due-today', () => {
    const now = new Date(2026, 11, 3, 9).getTime(); // Thursday
    const daily = { minuteOfDay: 8 * 60, days: 127, enabled: true };
    expect(new Date(nextReminder(daily, now)!).getDate()).toBe(4);
    const mon = { minuteOfDay: 600, days: 1, enabled: true };
    expect(new Date(nextReminder(mon, now)!).getDay()).toBe(1);
    expect(nextReminder({ minuteOfDay: 480, days: 0, date: '2026-12-03', enabled: true }, now)).toBeUndefined();
    expect(nextReminder({ minuteOfDay: 480, days: 0, enabled: true }, now)).toBeUndefined();
    expect(dueToday(daily, now)).toBe(true);
    expect(dueToday({ ...daily, enabled: false }, now)).toBe(false);
    expect(dueToday(mon, now)).toBe(false);
    expect(dueToday({ minuteOfDay: 0, days: 0, date: '2026-12-03', enabled: true }, now)).toBe(true);
    expect(fromTimeInput('07:30')).toBe(450);
    expect(fromTimeInput('25:00')).toBeUndefined();
  });
});

describe('passages', () => {
  it('parses verses, ranges and chapters', () => {
    expect(parsePassage('Phil 4:6-7')).toEqual({ start: 50004006, end: 50004007 });
    expect(parsePassage('John 3:16')).toEqual({ start: 43003016, end: 43003016 });
    expect(parsePassage('Psalm 23')).toEqual({ start: 19023000, end: 19023000 });
    expect(parsePassage('Genesis 1-9')).toEqual({ start: 1001000, end: 1009999 });
    expect(parsePassage('nonsense')).toBeUndefined();
    expect(passageLabel({ start: 50004006, end: 50004007 })).toBe('Philippians 4:6-7');
    expect(passageFetchRange({ start: 19023000, end: 19023000 })).toEqual({ start: 19023001, end: 19023999 });
    expect(passageFetchRange({ start: 50004006, end: 50004007 })).toEqual({ start: 50004006, end: 50004007 });
  });
});

it('searches notes within the selected group without exposing matches outside it', () => {
  const anna = { ...person('a', 'Anna', ['church']), note: 'Check in' };
  const ben = { ...person('b', 'Ben'), note: 'Check in' };
  const index = new PrayerIndex([], [ben, anna], [group('church', 'Church', 0)]);
  expect(index.peopleIn({ kind: 'group', id: 'church' }, ' CHECK ')).toEqual([anna]);
  expect(index.peopleIn(ALL, 'check')).toEqual([anna, ben]);
});

it('keeps requests visible while person and group deletions sync', () => {
  const requests = [prayer('a', { personId: 'gone' }), prayer('b', { groupId: 'gone' })];
  const index = new PrayerIndex(requests, [], []);
  expect(index.praying('person', ALL, '').flatMap((s) => s.prayers)).toEqual(requests);
});
