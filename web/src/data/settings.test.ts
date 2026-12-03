import { describe, expect, it } from 'vitest';
import { mergeSettings, parsePosition, parseSettings, stripUndefined } from './settingsModel';
import { DEFAULT_SETTINGS } from './schema';

describe('parseSettings', () => {
  it('returns defaults for nothing or garbage', () => {
    expect(parseSettings(undefined)).toEqual(DEFAULT_SETTINGS);
    expect(parseSettings('x')).toEqual(DEFAULT_SETTINGS);
    expect(parseSettings({ reader: 5, habit: null })).toEqual(DEFAULT_SETTINGS);
  });
  it('keeps valid values and clamps out-of-range ones', () => {
    const s = parseSettings({
      appearance: { theme: 'amoled' },
      reader: { fontSize: 99, lineHeight: 'big', showHeadings: false },
      audio: { speed: 9 },
      habit: { goalType: 'chapters', goalValue: 3, fixedReminderMinute: 99999 },
    });
    expect(s.appearance.theme).toBe('amoled');
    expect(s.reader.fontSize).toBe(40);
    expect(s.reader.lineHeight).toBe(DEFAULT_SETTINGS.reader.lineHeight);
    expect(s.reader.showHeadings).toBe(false);
    expect(s.audio.speed).toBe(2.5);
    expect(s.habit).toMatchObject({ goalType: 'chapters', goalValue: 3, fixedReminderMinute: 1439 });
  });
  it('rejects an unknown theme', () => {
    expect(parseSettings({ appearance: { theme: 'neon' } }).appearance.theme).toBe('system');
  });
  it('parses the reading position and last mode', () => {
    const s = parseSettings({ readerPosition: { book: 43, chapter: 3, verse: 16, scrollOffset: 120, updatedAt: 5 }, lastMode: 'listen' });
    expect(s.readerPosition).toEqual({ book: 43, chapter: 3, verse: 16, scrollOffset: 120, updatedAt: 5 });
    expect(s.lastMode).toBe('listen');
    expect(parsePosition({ book: 'x' })).toBeUndefined();
    expect(parseSettings({ lastMode: 'sing' }).lastMode).toBeUndefined();
  });
});

describe('mergeSettings', () => {
  it('merges nested objects without losing siblings', () => {
    const m = mergeSettings(DEFAULT_SETTINGS, { reader: { fontSize: 24 }, appearance: { theme: 'dark' } });
    expect(m.reader.fontSize).toBe(24);
    expect(m.reader.lineHeight).toBe(DEFAULT_SETTINGS.reader.lineHeight);
    expect(m.appearance).toEqual({ ...DEFAULT_SETTINGS.appearance, theme: 'dark' });
    expect(DEFAULT_SETTINGS.reader.fontSize).toBe(19); // not mutated
  });
  it('replaces the reading position as a whole', () => {
    const pos = { book: 1, chapter: 2, verse: 3, scrollOffset: 0, updatedAt: 9 };
    expect(mergeSettings(DEFAULT_SETTINGS, { readerPosition: pos }).readerPosition).toEqual(pos);
  });
});

describe('stripUndefined', () => {
  it('removes undefined deeply', () => {
    expect(stripUndefined({ a: 1, b: undefined, c: { d: undefined, e: [1, undefined] } })).toEqual({ a: 1, c: { e: [1, undefined] } });
  });
});
