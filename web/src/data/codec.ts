/**
 * Declarative field codecs: one `Codec` per collection turns raw Firestore data into typed data (tolerant of
 * missing/odd fields, so one bad document never breaks a list) and typed data into the fields to write.
 *
 * `encode` returns `undefined` for cleared optional fields: the collection layer turns those into `deleteField()`.
 * Pure (no Firebase imports) so everything here is unit tested.
 */
import {
  HIGHLIGHT_COLORS,
  MEMORY_CARD_KINDS,
  NOTE_KINDS,
  type CatechismItem,
  type CatechismSource,
  type CollectionMap,
  type CollectionName,
  type PlanProgressEntry,
  type PrayerReminder,
  type PrayerVerseRange,
  type SyncMeta,
} from './schema';

export interface Field<T> {
  parse(v: unknown): T | undefined;
  encode(v: T): unknown;
  /** Absent/undefined is allowed and means "no value" (cleared with deleteField on write). */
  optional?: boolean;
  /** Used when the stored value is missing or the wrong type. No default and not optional = required. */
  default?: T;
}

const isObj = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);

export const f = {
  string(def = ''): Field<string> {
    return { parse: (v) => (typeof v === 'string' ? v : undefined), encode: (v) => v, default: def };
  },
  requiredString(): Field<string> {
    return { parse: (v) => (typeof v === 'string' ? v : undefined), encode: (v) => v };
  },
  optString(): Field<string> {
    return { parse: (v) => (typeof v === 'string' ? v : undefined), encode: (v) => v, optional: true };
  },
  int(def = 0): Field<number> {
    return { parse: (v) => (typeof v === 'number' && Number.isFinite(v) ? Math.trunc(v) : undefined), encode: (v) => Math.trunc(v), default: def };
  },
  requiredInt(): Field<number> {
    return { parse: (v) => (typeof v === 'number' && Number.isFinite(v) ? Math.trunc(v) : undefined), encode: (v) => Math.trunc(v) };
  },
  optInt(): Field<number> {
    return { parse: (v) => (typeof v === 'number' && Number.isFinite(v) ? Math.trunc(v) : undefined), encode: (v) => Math.trunc(v), optional: true };
  },
  bool(def = false): Field<boolean> {
    return { parse: (v) => (typeof v === 'boolean' ? v : undefined), encode: (v) => v, default: def };
  },
  strings(): Field<string[]> {
    return {
      parse: (v) => (Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string') : undefined),
      encode: (v) => [...v],
      default: [],
    };
  },
  ints(): Field<number[]> {
    return {
      parse: (v) =>
        Array.isArray(v)
          ? v.filter((x): x is number => typeof x === 'number' && Number.isFinite(x)).map((x) => Math.trunc(x))
          : undefined,
      encode: (v) => [...new Set(v.map((x) => Math.trunc(x)))].sort((a, b) => a - b),
      default: [],
    };
  },
  oneOf<T extends string>(values: readonly T[], def: T): Field<T> {
    return { parse: (v) => (typeof v === 'string' && (values as readonly string[]).includes(v) ? (v as T) : undefined), encode: (v) => v, default: def };
  },
  requiredOneOf<T extends string>(values: readonly T[]): Field<T> {
    return { parse: (v) => (typeof v === 'string' && (values as readonly string[]).includes(v) ? (v as T) : undefined), encode: (v) => v };
  },
};

const planProgress: Field<Record<string, PlanProgressEntry>> = {
  parse(v) {
    if (!isObj(v)) return undefined;
    const out: Record<string, PlanProgressEntry> = {};
    for (const [day, e] of Object.entries(v)) {
      if (!isObj(e) || typeof e.completedAt !== 'number') continue;
      out[day] = { completedAt: e.completedAt, via: e.via === 'listen' || e.via === 'manual' ? e.via : 'read' };
    }
    return out;
  },
  encode: (v) => Object.fromEntries(Object.entries(v).map(([d, e]) => [d, { completedAt: Math.trunc(e.completedAt), via: e.via }])),
  default: {},
};

const verseRanges: Field<PrayerVerseRange[]> = {
  parse: (v) =>
    Array.isArray(v)
      ? v.flatMap((r) => (isObj(r) && typeof r.start === 'number' && typeof r.end === 'number' ? [{ start: Math.trunc(r.start), end: Math.trunc(r.end) }] : []))
      : undefined,
  encode: (v) => v.map((r) => ({ start: Math.trunc(r.start), end: Math.trunc(r.end) })),
  default: [],
};

const reminders: Field<PrayerReminder[]> = {
  parse: (v) =>
    Array.isArray(v)
      ? v.flatMap((r): PrayerReminder[] => {
          if (!isObj(r) || typeof r.minuteOfDay !== 'number') return [];
          const out: PrayerReminder = {
            minuteOfDay: Math.trunc(r.minuteOfDay),
            days: typeof r.days === 'number' ? Math.trunc(r.days) : 0,
            enabled: r.enabled !== false,
          };
          if (typeof r.date === 'string') out.date = r.date;
          return [out];
        })
      : undefined,
  encode: (v) =>
    v.map((r) => ({ minuteOfDay: Math.trunc(r.minuteOfDay), days: Math.trunc(r.days), enabled: r.enabled, ...(r.date ? { date: r.date } : {}) })),
  default: [],
};

const catechismItems: Field<CatechismItem[]> = {
  parse: (v) =>
    Array.isArray(v)
      ? v.flatMap((r): CatechismItem[] =>
          isObj(r) && typeof r.id === 'string' && typeof r.q === 'string'
            ? [{ id: r.id, n: typeof r.n === 'number' ? Math.trunc(r.n) : 0, q: r.q, a: typeof r.a === 'string' ? r.a : '' }]
            : [],
        )
      : undefined,
  encode: (v) => v.map((i) => ({ id: i.id, n: Math.trunc(i.n), q: i.q, a: i.a })),
  default: [],
};

const catechismSource: Field<CatechismSource> = {
  parse: (v) =>
    isObj(v) && typeof v.circle === 'string' && typeof v.id === 'string' ? { circle: v.circle, id: v.id, rev: typeof v.rev === 'number' ? Math.trunc(v.rev) : 0 } : undefined,
  encode: (v) => ({ circle: v.circle, id: v.id, rev: Math.trunc(v.rev) }),
  optional: true,
};

const num = (def = 0): Field<number> => ({ parse: (v) => (typeof v === 'number' && Number.isFinite(v) ? v : undefined), encode: (v) => v, default: def });

type FieldMap<D> = { [K in keyof D]-?: Field<Exclude<D[K], undefined>> };

export interface Codec<D> {
  /** Typed data from raw Firestore fields; null when a required field is missing or malformed. */
  parse(raw: Record<string, unknown>): D | null;
  /** Fields to write for the keys present in `data`. A key present with value undefined clears an optional field. */
  encode(data: Partial<D>): Record<string, unknown>;
  /** Names of the data fields (everything except sync metadata). */
  keys: readonly (keyof D & string)[];
}

export function defineCodec<D extends object>(fields: FieldMap<D>): Codec<D> {
  const entries = Object.entries(fields) as [keyof D & string, Field<unknown>][];
  return {
    keys: entries.map(([k]) => k),
    parse(raw) {
      const out: Record<string, unknown> = {};
      for (const [key, field] of entries) {
        let v = field.parse(raw[key]);
        if (v === undefined) {
          if (field.optional) continue;
          if (field.default === undefined) return null;
          const d = field.default;
          v = Array.isArray(d) ? [...d] : isObj(d) ? { ...d } : d;
        }
        out[key] = v;
      }
      return out as D;
    },
    encode(data) {
      const out: Record<string, unknown> = {};
      for (const [key, field] of entries) {
        if (!(key in data)) continue;
        const v = (data as Record<string, unknown>)[key];
        if (v === undefined || v === null) {
          if (field.optional) out[key] = undefined;
          continue;
        }
        out[key] = field.encode(v);
      }
      return out;
    },
  };
}

type TimestampLike = { toDate(): Date };
const isTimestampLike = (v: unknown): v is TimestampLike => typeof v === 'object' && v !== null && typeof (v as TimestampLike).toDate === 'function';

/** `created`/`updated`/`deleted` from raw data; pending server timestamps (null) fall back to `now`. */
export function parseMeta(id: string, raw: Record<string, unknown>, pending: boolean, now = new Date()): SyncMeta {
  return {
    id,
    created: isTimestampLike(raw.created) ? raw.created.toDate() : now,
    updated: isTimestampLike(raw.updated) ? raw.updated.toDate() : now,
    deleted: raw.deleted === true,
    pending,
  };
}

export const codecs: { [N in CollectionName]: Codec<CollectionMap[N]> } = {
  notes: defineCodec<CollectionMap['notes']>({
    kind: f.requiredOneOf(NOTE_KINDS),
    title: f.requiredString(),
    bodyMd: f.requiredString(),
    tags: f.strings(),
    anchorStart: f.optInt(),
    anchorEnd: f.optInt(),
    day: f.optString(),
    planId: f.optString(),
    planDay: f.optInt(),
    bookId: f.optString(),
    bookTitle: f.optString(),
    bookSection: f.optInt(),
    bookStart: f.optInt(),
    bookEnd: f.optInt(),
    bookQuote: f.optString(),
  }),
  highlights: defineCodec<CollectionMap['highlights']>({
    verseStart: f.requiredInt(),
    verseEnd: f.requiredInt(),
    color: f.oneOf(HIGHLIGHT_COLORS, 'yellow'),
  }),
  bookmarks: defineCodec<CollectionMap['bookmarks']>({ label: f.string() }),
  sessions: defineCodec<CollectionMap['sessions']>({
    start: f.requiredInt(),
    end: f.requiredInt(),
    kind: f.requiredOneOf(['read', 'listen'] as const),
    verseStart: f.int(),
    verseEnd: f.int(),
    seconds: f.int(),
  }),
  chapterProgress: defineCodec<CollectionMap['chapterProgress']>({
    readAt: f.optInt(),
    listenedAt: f.optInt(),
    readCount: f.int(),
    listenCount: f.int(),
  }),
  plans: defineCodec<CollectionMap['plans']>({
    startDate: f.requiredString(),
    mode: f.string('subscription'),
    progress: planProgress,
    override: f.optString(),
  }),
  customPlans: defineCodec<CollectionMap['customPlans']>({
    name: f.requiredString(),
    description: f.string(),
    icon: f.string('menu_book'),
    json: f.requiredString(),
  }),
  milestones: defineCodec<CollectionMap['milestones']>({ achievedAt: f.requiredInt(), seen: f.bool(false) }),
  verseFlags: defineCodec<CollectionMap['verseFlags']>({ positionMs: f.optInt() }),
  prayers: defineCodec<CollectionMap['prayers']>({
    title: f.requiredString(),
    details: f.string(),
    personId: f.optString(),
    groupId: f.optString(),
    status: f.oneOf(['active', 'answered'] as const, 'active'),
    answeredAt: f.optInt(),
    answerNote: f.string(),
    prayedCount: f.int(),
    lastPrayed: f.optInt(),
    verses: verseRanges,
    reminders,
  }),
  prayerPeople: defineCodec<CollectionMap['prayerPeople']>({ name: f.requiredString(), note: f.string(), groupIds: f.strings() }),
  prayerGroups: defineCodec<CollectionMap['prayerGroups']>({ name: f.requiredString(), sort: f.int() }),
  bookHighlights: defineCodec<CollectionMap['bookHighlights']>({
    bookId: f.requiredString(),
    section: f.requiredInt(),
    blockStart: f.requiredInt(),
    blockEnd: f.requiredInt(),
    color: f.oneOf(HIGHLIGHT_COLORS, 'yellow'),
  }),
  bookBookmarks: defineCodec<CollectionMap['bookBookmarks']>({
    bookId: f.requiredString(),
    section: f.requiredInt(),
    block: f.requiredInt(),
    label: f.string(),
  }),
  bookProgress: defineCodec<CollectionMap['bookProgress']>({
    section: f.int(0),
    block: f.int(0),
    scrollOffset: f.int(0),
    readSections: f.ints(),
  }),
  crossLinks: defineCodec<CollectionMap['crossLinks']>({
    sourceKind: f.requiredOneOf(['bible', 'book'] as const),
    sourceBookId: f.optString(),
    sourceSection: f.optInt(),
    sourceStart: f.requiredInt(),
    sourceEnd: f.requiredInt(),
    targetKind: f.requiredOneOf(['bible', 'book'] as const),
    targetBookId: f.optString(),
    targetSection: f.optInt(),
    targetStart: f.requiredInt(),
    targetEnd: f.requiredInt(),
    sourceLabel: f.string(),
    targetLabel: f.string(),
    note: f.string(),
  }),
  catechisms: defineCodec<CollectionMap['catechisms']>({
    title: f.requiredString(),
    description: f.string(),
    items: catechismItems,
    source: catechismSource,
  }),
  memoryCards: defineCodec<CollectionMap['memoryCards']>({
    kind: { ...f.requiredOneOf(MEMORY_CARD_KINDS), optional: true },
    catechismId: f.optString(),
    itemId: f.optString(),
    verseStart: f.int(),
    verseEnd: f.int(),
    due: f.requiredInt(),
    stability: num(),
    difficulty: num(),
    reps: f.int(),
    lapses: f.int(),
    state: f.int(),
    step: f.int(),
    lastReview: f.optInt(),
    clozeStage: f.int(),
  }),
  memoryReviews: defineCodec<CollectionMap['memoryReviews']>({
    cardId: f.requiredString(),
    reviewedAt: f.requiredInt(),
    rating: f.requiredInt(),
    state: f.int(),
    elapsedDays: num(),
    scheduledDays: num(),
  }),
};
