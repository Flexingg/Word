/** Pure settings helpers (unit tested): reminder time conversion, preview styling, data export shaping. */
import { COLLECTION_NAMES, type CollectionName, type WordSettings } from '../../data/schema';

export const GOAL_MINUTES = [3, 5, 10, 15, 20, 30, 45, 60] as const;
export const GOAL_CHAPTERS = [1, 2, 3, 4, 5] as const;

export const FONT_SIZE = { min: 14, max: 34, step: 1 } as const;
export const LEADING = { min: 1.2, max: 2.2, step: 0.05 } as const;
export const SPEED = { min: 0.5, max: 2.5, step: 0.05 } as const;
export const SPEED_PRESETS = [0.75, 1, 1.25, 1.5, 2] as const;

/** 0..1439 -> "07:30" (the value of an `<input type="time">`). */
export function minuteToTime(minute: number): string {
  const m = Math.min(24 * 60 - 1, Math.max(0, Math.round(minute)));
  return `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;
}

/** "07:30" -> 450, undefined for anything that is not HH:MM. */
export function timeToMinute(time: string): number | undefined {
  const m = /^(\d{1,2}):(\d{2})$/.exec(time);
  if (!m) return undefined;
  const h = Number(m[1]);
  const min = Number(m[2]);
  return h < 24 && min < 60 ? h * 60 + min : undefined;
}

/** "7:30 AM" style label. */
export function formatMinute(minute: number): string {
  const h = Math.floor(minute / 60);
  const m = minute % 60;
  return `${h % 12 === 0 ? 12 : h % 12}:${String(m).padStart(2, '0')} ${h < 12 ? 'AM' : 'PM'}`;
}

export const formatSpeed = (v: number) => `${Number(v.toFixed(2))}×`;
export const formatLeading = (v: number) => `${v.toFixed(2).replace(/0$/, '')}×`;

/** CSS custom properties that the `.scripture` class reads (same mapping the reader uses). */
export function scriptureVars(reader: WordSettings['reader']): Record<string, string> {
  return {
    '--scripture-size': `${reader.fontSize}px`,
    '--scripture-leading': String(reader.lineHeight),
  };
}

export const scriptureFont = (family: WordSettings['reader']['fontFamily']) =>
  family === 'sans' ? 'var(--font-ui)' : 'var(--font-scripture)';

/** JSON.stringify replacer: Firestore Timestamps (and Dates) become ISO strings. */
export function exportReplacer(_key: string, value: unknown): unknown {
  if (value && typeof value === 'object' && typeof (value as { toDate?: unknown }).toDate === 'function') {
    return (value as { toDate(): Date }).toDate().toISOString();
  }
  return value;
}

export interface ExportInput {
  now: Date;
  uid: string;
  email?: string | null;
  contentVersion?: string;
  appVersion: string;
  settings: WordSettings;
  /** Raw documents per collection (`{ id, ...fields }`), as read from Firestore. */
  collections: Partial<Record<CollectionName, Record<string, unknown>[]>>;
}

/** The export document: every Word collection (tombstones left out), settings and a small header. */
export function buildExport(input: ExportInput): Record<string, unknown> {
  const collections: Record<string, unknown[]> = {};
  for (const name of COLLECTION_NAMES) {
    collections[name] = (input.collections[name] ?? []).filter((d) => d.deleted !== true).sort((a, b) => String(a.id).localeCompare(String(b.id)));
  }
  return {
    app: 'word',
    format: 1,
    exportedAt: input.now.toISOString(),
    appVersion: input.appVersion,
    ...(input.contentVersion ? { contentVersion: input.contentVersion } : {}),
    account: { uid: input.uid, ...(input.email ? { email: input.email } : {}) },
    settings: input.settings,
    collections,
  };
}

export const exportFilename = (now: Date) => `word-export-${now.toISOString().slice(0, 10)}.json`;
