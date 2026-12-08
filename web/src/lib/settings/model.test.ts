import { describe, expect, it } from 'vitest';
import { DEFAULT_SETTINGS } from '../../data/schema';
import { buildExport, exportFilename, exportReplacer, formatLeading, formatMinute, formatSpeed, minuteToTime, scriptureVars, timeToMinute } from './model';

describe('reminder time', () => {
  it('round trips minutes and HH:MM', () => {
    expect(minuteToTime(450)).toBe('07:30');
    expect(minuteToTime(0)).toBe('00:00');
    expect(minuteToTime(5000)).toBe('23:59');
    expect(timeToMinute('07:30')).toBe(450);
    expect(timeToMinute('7:05')).toBe(425);
    expect(timeToMinute('24:00')).toBeUndefined();
    expect(timeToMinute('nope')).toBeUndefined();
  });
  it('formats 12 hour labels', () => {
    expect(formatMinute(0)).toBe('12:00 AM');
    expect(formatMinute(450)).toBe('7:30 AM');
    expect(formatMinute(12 * 60 + 5)).toBe('12:05 PM');
    expect(formatMinute(21 * 60)).toBe('9:00 PM');
  });
});

describe('value formats', () => {
  it('speed and leading', () => {
    expect(formatSpeed(1.25)).toBe('1.25×');
    expect(formatSpeed(1)).toBe('1×');
    expect(formatLeading(1.6)).toBe('1.6×');
    expect(formatLeading(1.65)).toBe('1.65×');
  });
  it('scripture css variables mirror the reader settings', () => {
    expect(scriptureVars({ ...DEFAULT_SETTINGS.reader, fontSize: 24, lineHeight: 1.8 })).toEqual({ '--scripture-size': '24px', '--scripture-leading': '1.8' });
  });
});

describe('export', () => {
  it('serialises timestamps as ISO strings', () => {
    const ts = { toDate: () => new Date('2026-01-02T03:04:05Z') };
    expect(JSON.parse(JSON.stringify({ a: ts, b: 1 }, exportReplacer))).toEqual({ a: '2026-01-02T03:04:05.000Z', b: 1 });
  });
  it('contains every collection, drops tombstones and sorts by id', () => {
    const out = buildExport({
      now: new Date('2026-03-04T10:00:00Z'),
      uid: 'u1',
      email: 'a@b.c',
      contentVersion: 'abc',
      appVersion: '0.1.0',
      settings: DEFAULT_SETTINGS,
      collections: { notes: [{ id: 'b', title: 'B' }, { id: 'a', title: 'A' }, { id: 'x', deleted: true }] },
    });
    const cols = out.collections as Record<string, { id: string }[]>;
    expect(Object.keys(cols)).toHaveLength(15);
    expect(cols.notes?.map((n) => n.id)).toEqual(['a', 'b']);
    expect(cols.prayers).toEqual([]);
    expect(out).toMatchObject({ app: 'word', exportedAt: '2026-03-04T10:00:00.000Z', contentVersion: 'abc', account: { uid: 'u1', email: 'a@b.c' } });
    expect(exportFilename(new Date('2026-03-04T10:00:00Z'))).toBe('word-export-2026-03-04.json');
  });
});
