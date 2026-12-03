/** Pure settings helpers (no Firebase imports, so they are unit tested): parsing, defaults, clamping, merging. */
import { DEFAULT_SETTINGS, type DeepPartial, type ReadingPosition, type WordSettings } from './schema';

const isObj = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);
const num = (v: unknown, def: number, min: number, max: number) =>
  typeof v === 'number' && Number.isFinite(v) ? Math.min(max, Math.max(min, v)) : def;
const bool = (v: unknown, def: boolean) => (typeof v === 'boolean' ? v : def);
const oneOf = <T extends string>(v: unknown, values: readonly T[], def: T): T =>
  typeof v === 'string' && (values as readonly string[]).includes(v) ? (v as T) : def;

export function parsePosition(v: unknown): ReadingPosition | undefined {
  if (!isObj(v) || typeof v.book !== 'number' || typeof v.chapter !== 'number') return undefined;
  return {
    book: Math.min(66, Math.max(1, Math.trunc(v.book))),
    chapter: Math.max(1, Math.trunc(v.chapter)),
    verse: num(v.verse, 1, 0, 999) | 0,
    scrollOffset: num(v.scrollOffset, 0, 0, 1e7) | 0,
    updatedAt: typeof v.updatedAt === 'number' ? v.updatedAt : 0,
  };
}

/** Raw document data -> settings with defaults and clamping. */
export function parseSettings(raw: unknown): WordSettings {
  const r = isObj(raw) ? raw : {};
  const a = isObj(r.appearance) ? r.appearance : {};
  const rd = isObj(r.reader) ? r.reader : {};
  const au = isObj(r.audio) ? r.audio : {};
  const h = isObj(r.habit) ? r.habit : {};
  const d = DEFAULT_SETTINGS;
  const out: WordSettings = {
    appearance: {
      theme: oneOf(a.theme, ['system', 'light', 'dark', 'amoled'] as const, d.appearance.theme),
      reduceTransparency: bool(a.reduceTransparency, d.appearance.reduceTransparency),
      reduceMotion: bool(a.reduceMotion, d.appearance.reduceMotion),
    },
    reader: {
      fontSize: num(rd.fontSize, d.reader.fontSize, 12, 40),
      lineHeight: num(rd.lineHeight, d.reader.lineHeight, 1.1, 2.4),
      fontFamily: oneOf(rd.fontFamily, ['serif', 'sans'] as const, d.reader.fontFamily),
      showVerseNumbers: bool(rd.showVerseNumbers, d.reader.showVerseNumbers),
      showHeadings: bool(rd.showHeadings, d.reader.showHeadings),
      strongsTap: bool(rd.strongsTap, d.reader.strongsTap),
      followAlong: bool(rd.followAlong, d.reader.followAlong),
      paragraphs: bool(rd.paragraphs, d.reader.paragraphs),
    },
    audio: { continuous: bool(au.continuous, d.audio.continuous), speed: num(au.speed, d.audio.speed, 0.5, 2.5) },
    habit: {
      goalType: oneOf(h.goalType, ['minutes', 'chapters', 'plan'] as const, d.habit.goalType),
      goalValue: Math.round(num(h.goalValue, d.habit.goalValue, 1, 600)),
      streakRule: oneOf(h.streakRule, ['any_activity', 'goal_met'] as const, d.habit.streakRule),
      remindersEnabled: bool(h.remindersEnabled, d.habit.remindersEnabled),
      reminderMode: oneOf(h.reminderMode, ['auto', 'fixed'] as const, d.habit.reminderMode),
      fixedReminderMinute: Math.round(num(h.fixedReminderMinute, d.habit.fixedReminderMinute, 0, 24 * 60 - 1)),
      weeklySummary: bool(h.weeklySummary, d.habit.weeklySummary),
    },
  };
  const pos = parsePosition(r.readerPosition);
  if (pos) out.readerPosition = pos;
  if (r.lastMode === 'read' || r.lastMode === 'listen') out.lastMode = r.lastMode;
  return out;
}

/** Deep merge of a settings patch (plain objects merge, everything else replaces). */
export function mergeSettings(base: WordSettings, patch: DeepPartial<WordSettings>): WordSettings {
  const merge = (a: unknown, b: unknown): unknown => {
    if (!isObj(b)) return b === undefined ? a : b;
    const out: Record<string, unknown> = isObj(a) ? { ...a } : {};
    for (const [k, v] of Object.entries(b)) if (v !== undefined) out[k] = merge(out[k], v);
    return out;
  };
  return merge(base, patch) as WordSettings;
}

/** Firestore rejects undefined values anywhere in a document. */
export function stripUndefined<T>(v: T): T {
  if (Array.isArray(v)) return v.map(stripUndefined) as T;
  if (isObj(v)) return Object.fromEntries(Object.entries(v).filter(([, x]) => x !== undefined).map(([k, x]) => [k, stripUndefined(x)])) as T;
  return v;
}

