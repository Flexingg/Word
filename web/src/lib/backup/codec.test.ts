import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { decodeBackup, encodeBackup, pref, prefValue } from './codec';
import { inspectBackupText } from './inspect';
import { BACKUP_VERSION, BackupError, MAX_BACKUP_BYTES } from './types';

const fixture = (name: string) => readFileSync(resolve(__dirname, '__fixtures__', name), 'utf8');
const bad = (text: string): string => {
  try {
    decodeBackup(text);
  } catch (e) {
    expect(e).toBeInstanceOf(BackupError);
    return (e as Error).message;
  }
  throw new Error('expected a BackupError');
};

describe('decodeBackup', () => {
  it('reads an Android version 7 backup completely', () => {
    const { file, skipped } = decodeBackup(fixture('android-backup-v7.json'));
    expect(skipped).toEqual({});
    expect(file.version).toBe(BACKUP_VERSION);
    expect(file.data.notes.map((n) => n.id)).toEqual(['n1', 'n2', 'n3', 'n4', 'n-book', 'n-gone']);
    expect(file.data.notes[0]).toMatchObject({ kind: 'verse', anchorStart: 43011035, tags: ['grief', 'two words'], deleted: false, day: null, bookId: null });
    expect(file.data.notes[3]).toMatchObject({ planId: 'bible-in-a-year', planDay: 5, day: '2026-11-09' });
    expect(file.data.notes[4]).toMatchObject({ bookId: 'book-1', bookSection: 2, bookQuote: 'Our heart is restless' });
    expect(file.data.bookmarks[0]!.label).toBe('Gospel "in" a verse — “quote”');
    expect(file.data.sessions[1]).toMatchObject({ kind: 'LISTEN', seconds: 600 });
    expect(file.data.memoryCards[2]).toMatchObject({ kind: 'catechism', catechismId: 'wsc', itemId: 'q1', state: 1 });
    expect(file.data.catechisms[0]!.items.map((i) => i.id)).toEqual(['q2', 'q1']);
    expect(file.data.prayers[0]!.reminders[1]).toEqual({ minuteOfDay: 540, days: 0, date: '2026-12-24', enabled: false });
    expect(file.data.settings.habit!.goal_type).toEqual({ type: 'string', value: 'CHAPTERS', values: [] });
    expect(file.data.settings.audio!.listened).toEqual({ type: 'stringSet', value: '', values: ['a', 'b'] });
  });

  it('is stable: decode(encode(x)) equals x', () => {
    const { file } = decodeBackup(fixture('android-backup-v7.json'));
    expect(decodeBackup(encodeBackup(file)).file).toEqual(file);
  });

  it('accepts older versions and fills missing lists and defaults', () => {
    const v5 = decodeBackup('{"format":"word-backup","version":5,"createdAt":"x","data":{"bookmarks":[{"id":1,"verseId":43003016,"created":5}]}}').file;
    expect(v5.data.bookmarks).toEqual([{ id: 1, verseId: 43003016, label: '', created: 5 }]);
    expect(v5.data.memoryCards).toEqual([]);
    const v6 = decodeBackup('{"format":"word-backup","version":6,"createdAt":"x","data":{"notes":[{"id":"n1","kind":"free","title":"t","bodyMd":"b","created":1,"updated":1}]}}').file;
    expect(v6.data.notes[0]).toMatchObject({ bookId: null, tags: [], deleted: false });
    expect(v6.data.bookHighlights).toEqual([]);
    const card = decodeBackup('{"format":"word-backup","version":6,"createdAt":"x","data":{"memoryCards":[{"id":"a","verseStart":1001001,"verseEnd":1001001,"created":1,"updated":1,"due":1,"clozeStage":99}]}}').file.data.memoryCards[0]!;
    expect(card).toMatchObject({ state: 0, deleted: false, kind: 'verse', stability: 0, lastReview: null, clozeStage: 99 });
  });

  it('ignores unknown fields everywhere and tolerates a missing appVersion', () => {
    const { file } = decodeBackup(
      '{"format":"word-backup","version":1,"createdAt":"x","future":{"a":1},"data":{"future":[1],"bookmarks":[{"id":1,"verseId":1001001,"created":5,"newField":"x"}],"settings":{"reader":{"k":{"type":"int","value":"1","extra":true}},"nope":5}}}',
    );
    expect(file.appVersion).toBe('');
    expect(file.data.bookmarks).toHaveLength(1);
    expect(file.data.settings).toEqual({ reader: { k: { type: 'int', value: '1', values: [] } } });
  });

  it('rejects foreign, damaged and newer files with a clear message', () => {
    expect(bad('not json')).toContain('not valid JSON');
    expect(bad('[1,2]')).toContain('not a Word backup');
    expect(bad('{"version": 1}')).toContain('not a Word backup');
    expect(bad('{"format":"other","version":1}')).toContain('not a Word backup');
    expect(bad('{"format":"word-backup","createdAt":"x","data":{}}')).toContain('no version');
    expect(bad('{"format":"word-backup","version":"7","createdAt":"x","data":{}}')).toContain('no version');
    expect(bad('{"format":"word-backup","version":1.5,"createdAt":"x","data":{}}')).toContain('no version');
    expect(bad('{"format":"word-backup","version":99,"createdAt":"x","data":{}}')).toContain('newer version of Word (format 99)');
    expect(bad('{"format":"word-backup","version":0,"createdAt":"x","data":{}}')).toContain('unknown version');
    expect(bad('{"format":"word-backup","version":1,"createdAt":"x"}')).toContain('damaged');
    expect(bad('{"format":"word-backup","version":1,"data":{}}')).toContain('damaged');
  });

  it('refuses text bigger than the size limit', () => {
    expect(bad(' '.repeat(MAX_BACKUP_BYTES + 1))).toContain('too large');
  });

  it('skips unusable rows and counts them instead of failing the file', () => {
    const { file, skipped } = decodeBackup(
      '{"format":"word-backup","version":7,"createdAt":"x","data":{"notes":[{"id":1},{"id":"ok","kind":"free","title":"","bodyMd":"","created":1,"updated":2},"junk",null],"highlights":{"not":"a list"},"prayers":[{"id":"p","title":"t","created":1,"updated":1,"passages":[{"start":"x"},{"start":1,"end":2}]}]}}',
    );
    expect(file.data.notes.map((n) => n.id)).toEqual(['ok']);
    expect(skipped).toEqual({ notes: 3 });
    expect(file.data.highlights).toEqual([]);
    expect(file.data.prayers[0]!.passages).toEqual([{ start: 1, end: 2 }]);
  });

  it('strips a byte order mark', () => {
    expect(decodeBackup('﻿{"format":"word-backup","version":1,"createdAt":"x","data":{}}').file.version).toBe(1);
  });
});

describe('inspectBackupText', () => {
  it('previews counts per type, ignoring tombstones, and flags settings', () => {
    const i = inspectBackupText(fixture('android-backup-v7.json'));
    expect(i.kind).toBe('word');
    const rows = Object.fromEntries(i.rows.map((r) => [r.label, r.count]));
    expect(rows.Notes).toBe(5);
    expect(rows.Highlights).toBe(2);
    expect(rows['Memory cards']).toBe(2);
    expect(i.hasSettings).toBe(true);
  });
  it('recognises the legacy WordWideWeb backup', () => {
    const i = inspectBackupText(fixture('wordwideweb-backup.json'));
    expect(i.kind).toBe('legacy');
    expect(i.rows).toEqual([
      { label: 'Highlighted verses', count: 4 },
      { label: 'Chapter notes', count: 2 },
    ]);
  });
  it('reports damaged rows in the notes', () => {
    const i = inspectBackupText('{"format":"word-backup","version":7,"createdAt":"x","data":{"notes":[{"id":1}]}}');
    expect(i.notes.join(' ')).toContain('1 damaged item in the file will be skipped');
  });
});

describe('preference values', () => {
  it('round-trips the Android types', () => {
    expect(prefValue(pref.bool(true))).toBe(true);
    expect(prefValue(pref.int(3))).toBe(3);
    expect(prefValue(pref.long(2 ** 40))).toBe(2 ** 40);
    expect(prefValue(pref.float(1.5))).toBe(1.5);
    expect(pref.float(19).value).toBe('19.0');
    expect(prefValue(pref.string('x'))).toBe('x');
    expect(prefValue(pref.stringSet(['b', 'a']))).toEqual(['a', 'b']);
  });
  it('returns undefined for unparseable values and unknown types', () => {
    expect(prefValue({ type: 'int', value: 'not a number', values: [] })).toBeUndefined();
    expect(prefValue({ type: 'int', value: '1.5', values: [] })).toBeUndefined();
    expect(prefValue({ type: 'boolean', value: 'yes', values: [] })).toBeUndefined();
    expect(prefValue({ type: 'mystery', value: '1', values: [] })).toBeUndefined();
  });
});
