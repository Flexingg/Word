/**
 * Reading and writing `word-backup` files (Android `BackupCodec`). Pure: no Firebase, no DOM.
 *
 * Decoding follows Android's rules for the envelope (JSON object, `format` = "word-backup", integer `version`, nothing newer
 * than [BACKUP_VERSION]) and is lenient about the content: unknown fields are ignored, missing lists are empty, missing optional
 * fields take the Kotlin default, and a row that cannot be used (wrong type of a required field) is skipped and counted instead
 * of failing the whole file (Android rejects the file as damaged; skipping is the safer behaviour for a user restoring data).
 */
import {
  BACKUP_FORMAT,
  BACKUP_VERSION,
  BackupError,
  LIST_KEYS,
  MAX_BACKUP_BYTES,
  emptyData,
  type BackupData,
  type BackupFile,
  type ListKey,
  type PrefDto,
} from './types';

type Obj = Record<string, unknown>;
const isObj = (v: unknown): v is Obj => typeof v === 'object' && v !== null && !Array.isArray(v);

class BadRow extends Error {}

/** Typed field access on one raw row; a wrong-typed required field throws [BadRow], optional ones fall back to the default. */
class Row {
  constructor(private readonly o: Obj) {}
  private bad(k: string): never {
    throw new BadRow(k);
  }
  str(k: string): string {
    const v = this.o[k];
    return typeof v === 'string' ? v : this.bad(k);
  }
  strOr(k: string, d: string): string {
    const v = this.o[k];
    return typeof v === 'string' ? v : d;
  }
  optStr(k: string): string | null {
    const v = this.o[k];
    return typeof v === 'string' ? v : null;
  }
  int(k: string): number {
    const v = this.o[k];
    return typeof v === 'number' && Number.isFinite(v) ? Math.trunc(v) : this.bad(k);
  }
  intOr(k: string, d: number): number {
    const v = this.o[k];
    return typeof v === 'number' && Number.isFinite(v) ? Math.trunc(v) : d;
  }
  optInt(k: string): number | null {
    const v = this.o[k];
    return typeof v === 'number' && Number.isFinite(v) ? Math.trunc(v) : null;
  }
  numOr(k: string, d: number): number {
    const v = this.o[k];
    return typeof v === 'number' && Number.isFinite(v) ? v : d;
  }
  boolOr(k: string, d: boolean): boolean {
    const v = this.o[k];
    return typeof v === 'boolean' ? v : d;
  }
  strs(k: string): string[] {
    const v = this.o[k];
    return Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string') : [];
  }
  objs(k: string): Obj[] {
    const v = this.o[k];
    return Array.isArray(v) ? v.filter(isObj) : [];
  }
}

type Norm<T> = (r: Row) => T;

const NORMALIZERS: { [K in ListKey]: Norm<BackupData[K][number]> } = {
  highlights: (r) => ({ id: r.intOr('id', 0), verseStart: r.int('verseStart'), verseEnd: r.int('verseEnd'), color: r.str('color'), created: r.int('created'), updated: r.int('updated') }),
  bookmarks: (r) => ({ id: r.intOr('id', 0), verseId: r.int('verseId'), label: r.strOr('label', ''), created: r.int('created') }),
  notes: (r) => ({
    id: r.str('id'),
    kind: r.str('kind'),
    title: r.str('title'),
    bodyMd: r.str('bodyMd'),
    anchorStart: r.optInt('anchorStart'),
    anchorEnd: r.optInt('anchorEnd'),
    tags: r.strs('tags'),
    created: r.int('created'),
    updated: r.int('updated'),
    deleted: r.boolOr('deleted', false),
    day: r.optStr('day'),
    planId: r.optStr('planId'),
    planDay: r.optInt('planDay'),
    bookId: r.optStr('bookId'),
    bookTitle: r.optStr('bookTitle'),
    bookSection: r.optInt('bookSection'),
    bookStart: r.optInt('bookStart'),
    bookEnd: r.optInt('bookEnd'),
    bookQuote: r.optStr('bookQuote'),
  }),
  sessions: (r) => ({ start: r.int('start'), end: r.int('end'), kind: r.str('kind'), verseStart: r.int('verseStart'), verseEnd: r.int('verseEnd'), seconds: r.int('seconds') }),
  chapterProgress: (r) => ({ chapterId: r.int('chapterId'), readAt: r.optInt('readAt'), listenedAt: r.optInt('listenedAt'), readCount: r.intOr('readCount', 0), listenCount: r.intOr('listenCount', 0) }),
  plansSubscribed: (r) => ({ planId: r.str('planId'), startDate: r.str('startDate'), mode: r.str('mode') }),
  planProgress: (r) => ({ planId: r.str('planId'), day: r.int('day'), completedAt: r.int('completedAt'), via: r.str('via') }),
  customPlans: (r) => ({ id: r.str('id'), name: r.str('name'), description: r.str('description'), icon: r.str('icon'), json: r.str('json'), created: r.int('created') }),
  planOverrides: (r) => ({ planId: r.str('planId'), json: r.str('json'), updated: r.int('updated') }),
  milestones: (r) => ({ id: r.str('id'), achievedAt: r.int('achievedAt'), seen: r.boolOr('seen', false) }),
  verseFlags: (r) => ({ verseId: r.int('verseId'), positionMs: r.optInt('positionMs'), created: r.int('created') }),
  partners: (r) => ({
    partnerId: r.str('partnerId'),
    planId: r.str('planId'),
    name: r.str('name'),
    planName: r.str('planName'),
    startDate: r.str('startDate'),
    totalDays: r.int('totalDays'),
    completed: r.str('completed'),
    asOf: r.int('asOf'),
    updated: r.int('updated'),
  }),
  prayerGroups: (r) => ({ id: r.str('id'), name: r.str('name'), sort: r.int('sort'), created: r.int('created') }),
  prayerPeople: (r) => ({ id: r.str('id'), name: r.str('name'), note: r.strOr('note', ''), groupIds: r.strs('groupIds'), created: r.int('created'), updated: r.int('updated') }),
  prayers: (r) => ({
    id: r.str('id'),
    title: r.str('title'),
    details: r.strOr('details', ''),
    personId: r.optStr('personId'),
    groupId: r.optStr('groupId'),
    status: r.strOr('status', 'active'),
    created: r.int('created'),
    updated: r.int('updated'),
    answeredAt: r.optInt('answeredAt'),
    answerNote: r.strOr('answerNote', ''),
    prayedCount: r.intOr('prayedCount', 0),
    lastPrayed: r.optInt('lastPrayed'),
    passages: r.objs('passages').flatMap((p) => {
      const row = new Row(p);
      try {
        return [{ start: row.int('start'), end: row.int('end') }];
      } catch {
        return [];
      }
    }),
    reminders: r.objs('reminders').flatMap((p) => {
      const row = new Row(p);
      try {
        return [{ minuteOfDay: row.int('minuteOfDay'), days: row.int('days'), date: row.optStr('date'), enabled: row.boolOr('enabled', true) }];
      } catch {
        return [];
      }
    }),
  }),
  memoryCards: (r) => ({
    id: r.str('id'),
    verseStart: r.int('verseStart'),
    verseEnd: r.int('verseEnd'),
    created: r.int('created'),
    updated: r.int('updated'),
    deleted: r.boolOr('deleted', false),
    due: r.int('due'),
    stability: r.numOr('stability', 0),
    difficulty: r.numOr('difficulty', 0),
    reps: r.intOr('reps', 0),
    lapses: r.intOr('lapses', 0),
    state: r.intOr('state', 0),
    step: r.intOr('step', 0),
    lastReview: r.optInt('lastReview'),
    clozeStage: r.intOr('clozeStage', 0),
    kind: r.strOr('kind', 'verse'),
    catechismId: r.optStr('catechismId'),
    itemId: r.optStr('itemId'),
  }),
  memoryReviews: (r) => ({
    cardId: r.str('cardId'),
    reviewedAt: r.int('reviewedAt'),
    rating: r.int('rating'),
    state: r.intOr('state', 0),
    elapsedDays: r.numOr('elapsedDays', 0),
    scheduledDays: r.numOr('scheduledDays', 0),
  }),
  bookHighlights: (r) => ({
    id: r.intOr('id', 0),
    bookId: r.str('bookId'),
    section: r.int('section'),
    blockStart: r.int('blockStart'),
    blockEnd: r.int('blockEnd'),
    color: r.str('color'),
    created: r.int('created'),
    updated: r.int('updated'),
    uuid: r.strOr('uuid', ''),
  }),
  bookBookmarks: (r) => ({ id: r.intOr('id', 0), bookId: r.str('bookId'), section: r.int('section'), block: r.int('block'), label: r.strOr('label', ''), created: r.int('created') }),
  bookProgress: (r) => ({
    bookId: r.str('bookId'),
    section: r.intOr('section', 0),
    block: r.intOr('block', 0),
    scrollOffset: r.intOr('scrollOffset', 0),
    readSections: r.strOr('readSections', ''),
    updated: r.intOr('updated', 0),
  }),
  crossLinks: (r) => ({
    id: r.str('id'),
    sourceKind: r.str('sourceKind'),
    sourceBookId: r.optStr('sourceBookId'),
    sourceSection: r.optInt('sourceSection'),
    sourceStart: r.int('sourceStart'),
    sourceEnd: r.int('sourceEnd'),
    targetKind: r.str('targetKind'),
    targetBookId: r.optStr('targetBookId'),
    targetSection: r.optInt('targetSection'),
    targetStart: r.int('targetStart'),
    targetEnd: r.int('targetEnd'),
    sourceLabel: r.strOr('sourceLabel', ''),
    targetLabel: r.strOr('targetLabel', ''),
    note: r.strOr('note', ''),
    created: r.int('created'),
    updated: r.int('updated'),
  }),
  catechisms: (r) => ({
    id: r.str('id'),
    title: r.str('title'),
    description: r.strOr('description', ''),
    sourceCircle: r.optStr('sourceCircle'),
    sourceId: r.optStr('sourceId'),
    sourceRev: r.optInt('sourceRev'),
    created: r.int('created'),
    updated: r.int('updated'),
    deleted: r.boolOr('deleted', false),
    items: r.objs('items').flatMap((p) => {
      const row = new Row(p);
      try {
        return [{ id: row.str('id'), number: row.int('number'), question: row.str('question'), answerMd: row.str('answerMd') }];
      } catch {
        return [];
      }
    }),
  }),
};

export interface DecodedBackup {
  file: BackupFile;
  /** Rows dropped because a required field was missing or of the wrong type, per list. */
  skipped: Partial<Record<ListKey, number>>;
}

function parseList<K extends ListKey>(key: K, raw: unknown, skipped: DecodedBackup['skipped']): BackupData[K] {
  if (!Array.isArray(raw)) return [] as unknown as BackupData[K];
  const out: unknown[] = [];
  let bad = 0;
  for (const item of raw) {
    if (!isObj(item)) {
      bad++;
      continue;
    }
    try {
      out.push((NORMALIZERS[key] as Norm<unknown>)(new Row(item)));
    } catch (e) {
      if (!(e instanceof BadRow)) throw e;
      bad++;
    }
  }
  if (bad) skipped[key] = bad;
  return out as BackupData[K];
}

function parseSettings(raw: unknown): BackupData['settings'] {
  const out: BackupData['settings'] = {};
  if (!isObj(raw)) return out;
  for (const [store, values] of Object.entries(raw)) {
    if (!isObj(values)) continue;
    const prefs: Record<string, PrefDto> = {};
    for (const [name, v] of Object.entries(values)) {
      if (!isObj(v) || typeof v.type !== 'string') continue;
      prefs[name] = {
        type: v.type,
        value: typeof v.value === 'string' ? v.value : '',
        values: Array.isArray(v.values) ? v.values.filter((x): x is string => typeof x === 'string') : [],
      };
    }
    out[store] = prefs;
  }
  return out;
}

/** True if the text looks like a WordWideWeb web-app backup: no `format`, and `data.highlights` (Android `looksLikeWebBackup`). */
export function looksLikeLegacyWebBackup(root: unknown): boolean {
  return isObj(root) && root.format === undefined && isObj(root.data) && 'highlights' in root.data;
}

/** Parses JSON text into an object or throws the user-facing "not valid JSON" error. */
export function parseJsonObject(text: string): Obj {
  if (text.length > MAX_BACKUP_BYTES) throw new BackupError('This file is too large to be a Word backup');
  let root: unknown;
  try {
    root = JSON.parse(text.charCodeAt(0) === 0xfeff ? text.slice(1) : text);
  } catch {
    throw new BackupError('This file is not valid JSON');
  }
  if (!isObj(root)) throw new BackupError('This file is not a Word backup');
  return root;
}

/** Validates the envelope of an already parsed JSON object and normalises its content. Throws [BackupError]. */
export function decodeBackupObject(root: Obj): DecodedBackup {
  if (root.format !== BACKUP_FORMAT) throw new BackupError('This is not a Word backup file');
  const v = root.version;
  if (typeof v !== 'number' || !Number.isInteger(v)) throw new BackupError('The backup has no version');
  if (v > BACKUP_VERSION) throw new BackupError(`This backup was made by a newer version of Word (format ${v})`);
  if (v < 1) throw new BackupError(`The backup has an unknown version (${v})`);
  if (typeof root.createdAt !== 'string') throw new BackupError('The backup is damaged: it has no creation date');
  if (!isObj(root.data)) throw new BackupError('The backup is damaged: it has no data');
  const skipped: DecodedBackup['skipped'] = {};
  const data = emptyData();
  for (const key of LIST_KEYS) (data as unknown as Record<string, unknown>)[key] = parseList(key, root.data[key], skipped);
  data.settings = parseSettings(root.data.settings);
  return {
    file: { format: BACKUP_FORMAT, version: v, createdAt: root.createdAt, appVersion: typeof root.appVersion === 'string' ? root.appVersion : '', data },
    skipped,
  };
}

/** Parses a Word backup; throws [BackupError] for other formats or newer versions. */
export function decodeBackup(text: string): DecodedBackup {
  return decodeBackupObject(parseJsonObject(text));
}

/** Pretty JSON like Android's (`prettyPrint`, `encodeDefaults`: nulls and defaults are written). */
export function encodeBackup(file: BackupFile): string {
  return JSON.stringify(file, null, 2);
}

// ---- DataStore values ------------------------------------------------------------------------------------------------------

const INT_RE = /^-?\d+$/;
const FLOAT_RE = /^[-+]?(\d+\.?\d*|\.\d+)([eE][-+]?\d+)?$/;

/** The typed value of a preference, or undefined when the type is unknown or the value does not parse (Android `dtoToPref`). */
export function prefValue(dto: PrefDto): boolean | number | string | string[] | undefined {
  switch (dto.type) {
    case 'boolean':
      return dto.value === 'true' ? true : dto.value === 'false' ? false : undefined;
    case 'int':
    case 'long':
      return INT_RE.test(dto.value.trim()) ? Number(dto.value.trim()) : undefined;
    case 'float':
    case 'double':
      return FLOAT_RE.test(dto.value.trim()) ? Number(dto.value.trim()) : undefined;
    case 'string':
      return dto.value;
    case 'stringSet':
      return [...dto.values];
    default:
      return undefined;
  }
}

/** Kotlin `Float.toString` style: whole numbers keep a ".0". */
const floatText = (n: number) => (Number.isInteger(n) ? n.toFixed(1) : String(n));

export const pref = {
  bool: (v: boolean): PrefDto => ({ type: 'boolean', value: String(v), values: [] }),
  int: (v: number): PrefDto => ({ type: 'int', value: String(Math.trunc(v)), values: [] }),
  long: (v: number): PrefDto => ({ type: 'long', value: String(Math.trunc(v)), values: [] }),
  float: (v: number): PrefDto => ({ type: 'float', value: floatText(v), values: [] }),
  string: (v: string): PrefDto => ({ type: 'string', value: v, values: [] }),
  stringSet: (v: string[]): PrefDto => ({ type: 'stringSet', value: '', values: [...v].sort() }),
};
