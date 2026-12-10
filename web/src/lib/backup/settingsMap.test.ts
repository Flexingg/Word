import { describe, expect, it } from 'vitest';
import { DEFAULT_SETTINGS, type WordSettings } from '../../data/schema';
import { parseSettings } from '../../data/settingsModel';
import { pref } from './codec';
import { prefsToSettingsPatch, settingsToPrefs } from './settingsMap';

describe('settings <-> DataStores', () => {
  const custom: WordSettings = {
    appearance: { theme: 'dark', reduceTransparency: true, reduceMotion: true },
    reader: { fontSize: 24, lineHeight: 1.9, fontFamily: 'sans', showVerseNumbers: false, showHeadings: false, strongsTap: false, followAlong: false, paragraphs: false },
    audio: { continuous: false, speed: 1.5 },
    habit: { goalType: 'chapters', goalValue: 3, streakRule: 'goal_met', remindersEnabled: false, reminderMode: 'fixed', fixedReminderMinute: 20 * 60, weeklySummary: false },
    readerPosition: { book: 19, chapter: 23, verse: 4, scrollOffset: 77, updatedAt: 1_700_000_000_000 },
    lastMode: 'read',
  };

  it('round-trips every web setting through the prefs and back', () => {
    const patch = prefsToSettingsPatch(settingsToPrefs(custom), 'merge');
    expect(parseSettings(patch)).toEqual(custom);
  });

  it('uses the Android key names and upper-case enum values', () => {
    const s = settingsToPrefs(custom);
    expect(Object.keys(s).sort()).toEqual(['audio', 'habit', 'reader', 'web']);
    expect(s.habit).toMatchObject({
      goal_type: { type: 'string', value: 'CHAPTERS' },
      streak_rule: { value: 'GOAL_MET' },
      reminder_mode: { value: 'FIXED' },
      reminder_minutes: { type: 'int', value: '1200' },
      last_mode: { value: 'READ' },
    });
    expect(s.reader).toMatchObject({ font_size_sp: { type: 'float', value: '24.0' }, line_height: { value: '1.9' }, strongs_tap: { value: 'false' }, pos_updated: { type: 'long' } });
    expect(s.audio).toMatchObject({ continuous_play: { value: 'false' }, speed: { type: 'float', value: '1.5' } });
  });

  it('accepts lower-case enum values, clamps numbers and ignores bad or unknown preferences', () => {
    const patch = prefsToSettingsPatch(
      {
        reader: { font_size_sp: pref.float(99), line_height: { type: 'float', value: 'x', values: [] }, margin_notes: pref.bool(true) },
        habit: { goal_type: pref.string('plan'), goal_value: pref.int(100000), streak_rule: pref.string('NOPE'), reminder_minutes: pref.int(-5) },
        audio: { speed: pref.float(0.1) },
        elsewhere: { a: pref.bool(true) },
      },
      'merge',
    );
    expect(patch).toEqual({ reader: { fontSize: 40 }, habit: { goalType: 'plan', goalValue: 600, fixedReminderMinute: 0 }, audio: { speed: 0.5 } });
  });

  it('only sets the reading position when the file has a book and chapter', () => {
    expect(prefsToSettingsPatch({ reader: { pos_book: pref.int(43) } }, 'merge')).toBeUndefined();
    expect(prefsToSettingsPatch({ reader: { pos_book: pref.int(43), pos_chapter: pref.int(3) } }, 'merge')).toEqual({ readerPosition: { book: 43, chapter: 3, verse: 1, scrollOffset: 0, updatedAt: 0 } });
  });

  it('REPLACE resets the settings of every store present in the file before applying it', () => {
    const patch = prefsToSettingsPatch({ audio: { speed: pref.float(2) }, habit: {} }, 'replace');
    expect(patch).toMatchObject({ audio: { continuous: DEFAULT_SETTINGS.audio.continuous, speed: 2 }, habit: DEFAULT_SETTINGS.habit });
    expect(patch).not.toHaveProperty('reader');
    expect(prefsToSettingsPatch({}, 'replace')).toBeUndefined();
    expect(prefsToSettingsPatch({}, 'merge')).toBeUndefined();
  });
});
