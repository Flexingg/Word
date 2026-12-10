/**
 * Settings <-> the backup's DataStore maps. Android keeps settings in three DataStores (`reader`, `audio`, `habit`); the web
 * keeps them in one document. The mapping is the one Android's `SettingsMapper`/`SettingsSync` use to sync with the web:
 *
 *   reader: font_size_sp, line_height, show_verse_numbers, show_headings, strongs_tap, follow_along, pos_book/chapter/verse/offset/updated
 *   audio:  continuous_play, speed
 *   habit:  goal_type, goal_value, streak_rule, reminders_enabled, reminder_mode, reminder_minutes, weekly_summary, last_mode
 *
 * Enum values are upper case on Android (`MINUTES`) and lower case on the web (`minutes`); both are accepted on read.
 * Web-only settings (theme, reduce motion, reduce transparency, font family, paragraph mode) travel in an extra `web` store, which
 * Android skips (`stores[name] ?: continue`). Android-only preferences (margin notes, Wi-Fi only downloads, ...) are ignored here.
 */
import { DEFAULT_SETTINGS, type DeepPartial, type WordSettings } from '../../data/schema';
import { pref, prefValue } from './codec';
import type { BackupData, PrefDto } from './types';

type Stores = BackupData['settings'];

export const WEB_STORE = 'web';
const upper = (s: string) => s.toUpperCase();

/** The DataStores of a web settings object. */
export function settingsToPrefs(s: WordSettings): Stores {
  const reader: Record<string, PrefDto> = {
    font_size_sp: pref.float(s.reader.fontSize),
    line_height: pref.float(s.reader.lineHeight),
    show_verse_numbers: pref.bool(s.reader.showVerseNumbers),
    show_headings: pref.bool(s.reader.showHeadings),
    strongs_tap: pref.bool(s.reader.strongsTap),
    follow_along: pref.bool(s.reader.followAlong),
  };
  const p = s.readerPosition;
  if (p) {
    reader.pos_book = pref.int(p.book);
    reader.pos_chapter = pref.int(p.chapter);
    reader.pos_verse = pref.int(p.verse);
    reader.pos_offset = pref.int(p.scrollOffset);
    reader.pos_updated = pref.long(p.updatedAt);
  }
  const habit: Record<string, PrefDto> = {
    goal_type: pref.string(upper(s.habit.goalType)),
    goal_value: pref.int(s.habit.goalValue),
    streak_rule: pref.string(upper(s.habit.streakRule)),
    reminders_enabled: pref.bool(s.habit.remindersEnabled),
    reminder_mode: pref.string(upper(s.habit.reminderMode)),
    reminder_minutes: pref.int(s.habit.fixedReminderMinute),
    weekly_summary: pref.bool(s.habit.weeklySummary),
  };
  if (s.lastMode) habit.last_mode = pref.string(upper(s.lastMode));
  return {
    reader,
    audio: { continuous_play: pref.bool(s.audio.continuous), speed: pref.float(s.audio.speed) },
    habit,
    [WEB_STORE]: {
      theme: pref.string(s.appearance.theme),
      reduce_transparency: pref.bool(s.appearance.reduceTransparency),
      reduce_motion: pref.bool(s.appearance.reduceMotion),
      font_family: pref.string(s.reader.fontFamily),
      paragraphs: pref.bool(s.reader.paragraphs),
    },
  };
}

// ---- reading -----------------------------------------------------------------------------------------------------------------

const num = (dto: PrefDto | undefined, lo: number, hi: number, round = false): number | undefined => {
  const v = dto ? prefValue(dto) : undefined;
  if (typeof v !== 'number') return undefined;
  const c = Math.min(hi, Math.max(lo, v));
  return round ? Math.round(c) : Math.round(c * 100) / 100;
};
const bool = (dto: PrefDto | undefined): boolean | undefined => {
  const v = dto ? prefValue(dto) : undefined;
  return typeof v === 'boolean' ? v : undefined;
};
const choice = <T extends string>(dto: PrefDto | undefined, values: readonly T[]): T | undefined => {
  const v = dto ? prefValue(dto) : undefined;
  if (typeof v !== 'string') return undefined;
  const l = v.toLowerCase();
  return (values as readonly string[]).includes(l) ? (l as T) : undefined;
};

/** Removes undefined entries (and groups left empty) so a patch only carries what the backup actually said. */
function compact<T extends object>(o: T): T {
  const out: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(o)) {
    if (v === undefined) continue;
    if (typeof v === 'object' && v !== null && !Array.isArray(v)) {
      const inner = compact(v);
      if (Object.keys(inner).length) out[k] = inner;
    } else out[k] = v;
  }
  return out as T;
}

/** Defaults of the web settings that each store owns: REPLACE resets them (Android clears the whole DataStore). */
function defaultsFor(store: string): DeepPartial<WordSettings> {
  const d = DEFAULT_SETTINGS;
  switch (store) {
    case 'reader':
      return {
        reader: { fontSize: d.reader.fontSize, lineHeight: d.reader.lineHeight, showVerseNumbers: d.reader.showVerseNumbers, showHeadings: d.reader.showHeadings, strongsTap: d.reader.strongsTap, followAlong: d.reader.followAlong },
      };
    case 'audio':
      return { audio: { ...d.audio } };
    case 'habit':
      return { habit: { ...d.habit } };
    case WEB_STORE:
      return { appearance: { ...d.appearance }, reader: { fontFamily: d.reader.fontFamily, paragraphs: d.reader.paragraphs } };
    default:
      return {};
  }
}

const deepMerge = (a: Record<string, unknown>, b: Record<string, unknown>): Record<string, unknown> => {
  const out = { ...a };
  for (const [k, v] of Object.entries(b)) {
    const cur = out[k];
    out[k] = typeof v === 'object' && v !== null && !Array.isArray(v) && typeof cur === 'object' && cur !== null ? deepMerge(cur as Record<string, unknown>, v as Record<string, unknown>) : v;
  }
  return out;
};

/**
 * The settings patch a backup's DataStores describe, or undefined when it has none this app understands. Values are clamped to the
 * web ranges (`settingsModel.parseSettings`). In REPLACE mode every store present in the file first resets its settings to the
 * defaults (Android clears the store, then applies the file). The reading position is only touched when the file has one.
 */
export function prefsToSettingsPatch(stores: Stores, mode: 'merge' | 'replace'): DeepPartial<WordSettings> | undefined {
  let patch: Record<string, unknown> = {};
  if (mode === 'replace') for (const store of Object.keys(stores)) patch = deepMerge(patch, defaultsFor(store) as Record<string, unknown>);

  const r = stores.reader;
  if (r) {
    const book = num(r.pos_book, 1, 66, true);
    const chapter = num(r.pos_chapter, 1, 1e4, true);
    const readerPosition =
      book !== undefined && chapter !== undefined
        ? { book, chapter, verse: num(r.pos_verse, 0, 999, true) ?? 1, scrollOffset: num(r.pos_offset, 0, 1e7, true) ?? 0, updatedAt: (num(r.pos_updated, 0, Number.MAX_SAFE_INTEGER, true) ?? 0) }
        : undefined;
    patch = deepMerge(
      patch,
      compact({
        reader: {
          fontSize: num(r.font_size_sp, 12, 40),
          lineHeight: num(r.line_height, 1.1, 2.4),
          showVerseNumbers: bool(r.show_verse_numbers),
          showHeadings: bool(r.show_headings),
          strongsTap: bool(r.strongs_tap),
          followAlong: bool(r.follow_along),
        },
        readerPosition,
      }),
    );
  }
  const a = stores.audio;
  if (a) patch = deepMerge(patch, compact({ audio: { continuous: bool(a.continuous_play), speed: num(a.speed, 0.5, 2.5) } }));
  const h = stores.habit;
  if (h) {
    patch = deepMerge(
      patch,
      compact({
        habit: {
          goalType: choice(h.goal_type, ['minutes', 'chapters', 'plan'] as const),
          goalValue: num(h.goal_value, 1, 600, true),
          streakRule: choice(h.streak_rule, ['any_activity', 'goal_met'] as const),
          remindersEnabled: bool(h.reminders_enabled),
          reminderMode: choice(h.reminder_mode, ['auto', 'fixed'] as const),
          fixedReminderMinute: num(h.reminder_minutes, 0, 24 * 60 - 1, true),
          weeklySummary: bool(h.weekly_summary),
        },
        lastMode: choice(h.last_mode, ['read', 'listen'] as const),
      }),
    );
  }
  const w = stores[WEB_STORE];
  if (w) {
    patch = deepMerge(
      patch,
      compact({
        appearance: { theme: choice(w.theme, ['system', 'light', 'dark', 'amoled'] as const), reduceTransparency: bool(w.reduce_transparency), reduceMotion: bool(w.reduce_motion) },
        reader: { fontFamily: choice(w.font_family, ['serif', 'sans'] as const), paragraphs: bool(w.paragraphs) },
      }),
    );
  }
  return Object.keys(patch).length ? (patch as DeepPartial<WordSettings>) : undefined;
}
