/** Pure helpers for studies, plans together, the highlights layer, follow-me and the verse of the week. */
import { books, decodeVerseId, formatPassage, formatReference, parseReference, refRange, verseId } from '../bible';
import type { ChapterRef } from '../plans/model';
import { toMs } from './model';

const MAX_SCHEDULE = 200;

// ---- verse ranges -----------------------------------------------------------------------------------------------------

export interface VerseRange {
  start: number;
  end: number;
}
export const overlaps = (a: VerseRange, b: VerseRange): boolean => a.start <= b.end && b.start <= a.end;

/** "John 3:16-18" (or "John 3") for a range of verse ids. */
export function rangeLabel(r: VerseRange): string {
  const a = decodeVerseId(r.start);
  const b = decodeVerseId(r.end);
  const name = books.name(a.book);
  const lastOfChapter = books.verseCount(a.book, a.chapter);
  if (a.book === b.book && a.chapter === b.chapter) {
    if (a.verse === 1 && b.verse >= lastOfChapter) return formatPassage(name, a.chapter);
    return formatPassage(name, a.chapter, a.verse, b.verse);
  }
  return a.book === b.book ? `${name} ${a.chapter}:${a.verse}-${b.chapter}:${b.verse}` : `${formatReference({ book: a.book, chapter: a.chapter, verseStart: a.verse })} - ${formatReference({ book: b.book, chapter: b.chapter, verseStart: b.verse })}`;
}

/** Chapters (book, chapter) covered by a verse range, in order. */
export function chaptersOf(r: VerseRange): ChapterRef[] {
  const a = decodeVerseId(r.start);
  const b = decodeVerseId(r.end);
  const out: ChapterRef[] = [];
  if (a.book !== b.book) return [{ book: a.book, chapter: a.chapter }];
  for (let c = a.chapter; c <= b.chapter && out.length < 40; c++) out.push({ book: a.book, chapter: c });
  return out;
}

// ---- studies ----------------------------------------------------------------------------------------------------------

export interface StudyItem extends VerseRange {
  label: string;
  week?: number;
}

export interface FollowState {
  uid: string;
  name: string;
  start: number | null;
  end: number | null;
  verse: number | null;
  bookId: string | null;
  section: number | null;
  block: number | null;
  atMs: number | null;
}

export interface Study {
  id: string;
  title: string;
  description: string;
  schedule: StudyItem[];
  current: number;
  bookId: string | null;
  bookTitle: string | null;
  follow: FollowState | null;
  createdBy: string;
}

const num = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null);

export function readStudy(id: string, d: Record<string, unknown>): Study {
  const schedule: StudyItem[] = [];
  if (Array.isArray(d.schedule)) {
    for (const raw of d.schedule) {
      const r = (raw ?? {}) as Record<string, unknown>;
      const start = num(r.start);
      const end = num(r.end);
      if (start === null || end === null) continue;
      const week = num(r.week);
      schedule.push({ start, end, label: typeof r.label === 'string' ? r.label : rangeLabel({ start, end }), ...(week !== null ? { week } : {}) });
    }
  }
  const f = d.follow as Record<string, unknown> | null | undefined;
  const fs = num(f?.start);
  const fe = num(f?.end);
  const fBookId = typeof f?.bookId === 'string' && f.bookId ? f.bookId : null;
  const fSection = num(f?.section);
  const hasBible = fs !== null && fe !== null;
  const hasBook = fBookId !== null && fSection !== null;
  const follow: FollowState | null =
    f && typeof f.uid === 'string' && (hasBible || hasBook)
      ? {
          uid: f.uid,
          name: typeof f.name === 'string' ? f.name : '',
          start: fs,
          end: fe,
          verse: num(f.verse),
          bookId: fBookId,
          section: fSection,
          block: num(f.block),
          atMs: toMs(f.at),
        }
      : null;
  const current = num(d.current) ?? 0;
  return {
    id,
    title: typeof d.title === 'string' ? d.title : '',
    description: typeof d.description === 'string' ? d.description : '',
    schedule,
    current: Math.max(0, Math.min(current, Math.max(0, schedule.length - 1))),
    bookId: typeof d.bookId === 'string' && d.bookId ? d.bookId : null,
    bookTitle: typeof d.bookTitle === 'string' && d.bookTitle ? d.bookTitle : null,
    follow,
    createdBy: typeof d.createdBy === 'string' ? d.createdBy : '',
  };
}

/** Parses a typed passage ("Romans 1", "John 3:16-18") into a schedule item, or null. */
export function scheduleItemFromText(text: string, week: number): StudyItem | null {
  const ref = parseReference(text);
  if (!ref) return null;
  const r = refRange(ref);
  return { start: r.start, end: r.end, label: rangeLabel(r).slice(0, 80), week };
}

export const trimSchedule = (s: readonly StudyItem[]): StudyItem[] =>
  s.slice(0, MAX_SCHEDULE).map((i) => ({ start: i.start, end: i.end, label: i.label.slice(0, 80), ...(i.week != null ? { week: i.week } : {}) }));

/** A leader's follow state is "live" when it is fresh (within 2 h, the same window the rules use to let others take over). */
export const FOLLOW_STALE_MS = 2 * 3_600_000;
export const FOLLOW_THROTTLE_MS = 2000;
export const followLive = (f: FollowState | null, now = Date.now()): f is FollowState => f !== null && (f.atMs == null || now - f.atMs < FOLLOW_STALE_MS);

/** Where a follower's reader should jump: the leader's verse, else the first verse of the leader's range. */
export function followTarget(f: FollowState): { book: number; chapter: number; verse: number } | null {
  const id = f.verse ?? f.start;
  return id !== null ? decodeVerseId(id) : null;
}

/** Where a follower's book reader should jump when the leader is in a book. */
export function followBookTarget(f: FollowState): { bookId: string; section: number; block: number } | null {
  if (!f.bookId || f.section === null) return null;
  return { bookId: f.bookId, section: f.section, block: f.block ?? 1 };
}

/** Trailing-edge throttle: `fn` runs at most once per `ms`, always with the latest args. Returns `cancel`. */
export function throttleLatest<A extends unknown[]>(fn: (...a: A) => void, ms: number, now: () => number = Date.now, timers: { set: (f: () => void, ms: number) => ReturnType<typeof setTimeout>; clear: (t: ReturnType<typeof setTimeout>) => void } = { set: (f, ms) => setTimeout(f, ms), clear: (t) => clearTimeout(t) }) {
  let last = -Infinity;
  let pending: A | null = null;
  let timer: ReturnType<typeof setTimeout> | null = null;
  const run = () => {
    timer = null;
    if (!pending) return;
    const a = pending;
    pending = null;
    last = now();
    fn(...a);
  };
  const call = (...a: A) => {
    pending = a;
    const wait = last + ms - now();
    if (wait <= 0) {
      if (timer) timers.clear(timer);
      run();
    } else if (!timer) timer = timers.set(run, wait);
  };
  call.cancel = () => {
    pending = null;
    if (timer) timers.clear(timer);
    timer = null;
  };
  return call;
}

// ---- plans together ---------------------------------------------------------------------------------------------------

/** One plan day as the contract's `"start-end;start-end"` string: one whole-chapter range per chapter. */
export function encodeDay(chapters: readonly ChapterRef[]): string {
  return chapters.map((c) => `${verseId(c.book, c.chapter, 1)}-${verseId(c.book, c.chapter, Math.max(1, books.verseCount(c.book, c.chapter)))}`).join(';');
}

export function decodeDay(s: string): VerseRange[] {
  return s
    .split(';')
    .filter(Boolean)
    .flatMap((p) => {
      const [a, b] = p.split('-').map(Number);
      return a !== undefined && b !== undefined && Number.isFinite(a) && Number.isFinite(b) ? [{ start: a, end: b }] : [];
    });
}

/** "Genesis 1-3, Matthew 1" from a day string. */
export function dayLabel(s: string): string {
  const parts: { book: number; from: number; to: number }[] = [];
  for (const r of decodeDay(s)) {
    const d = decodeVerseId(r.start);
    const last = parts[parts.length - 1];
    if (last && last.book === d.book && last.to + 1 === d.chapter) last.to = d.chapter;
    else parts.push({ book: d.book, from: d.chapter, to: d.chapter });
  }
  return parts.map((p) => `${books.name(p.book)} ${p.from === p.to ? p.from : `${p.from}-${p.to}`}`).join(', ');
}

export interface CirclePlan {
  id: string;
  planRef: string;
  name: string;
  days: string[];
  startDate: string;
  progress: Record<string, number>;
  createdBy: string;
}

export function readPlan(id: string, d: Record<string, unknown>): CirclePlan {
  const progress: Record<string, number> = {};
  if (d.progress && typeof d.progress === 'object') {
    for (const [uid, e] of Object.entries(d.progress)) {
      const day = num((e as { day?: unknown } | null)?.day);
      if (day !== null) progress[uid] = day;
    }
  }
  return {
    id,
    planRef: typeof d.planRef === 'string' ? d.planRef : '',
    name: typeof d.name === 'string' ? d.name : '',
    days: Array.isArray(d.days) ? d.days.filter((x): x is string => typeof x === 'string') : [],
    startDate: typeof d.startDate === 'string' ? d.startDate : '',
    progress,
    createdBy: typeof d.createdBy === 'string' ? d.createdBy : '',
  };
}

export type Standing = { state: 'caught-up' } | { state: 'behind'; days: number } | { state: 'not-started' } | { state: 'finished' };

/** `done` = highest completed day (0 when none); `today` = today's day number of the plan (1-based, may be < 1 or > total). */
export function standing(done: number, today: number, total: number): Standing {
  if (total > 0 && done >= total) return { state: 'finished' };
  if (today < 1) return { state: 'not-started' };
  const due = Math.min(today, total);
  return done >= due ? { state: 'caught-up' } : { state: 'behind', days: due - done };
}

export function standingLabel(s: Standing): string {
  switch (s.state) {
    case 'finished':
      return 'Finished';
    case 'caught-up':
      return 'Caught up';
    case 'not-started':
      return 'Starts soon';
    case 'behind':
      return `${s.days} ${s.days === 1 ? 'day' : 'days'} behind`;
  }
}

export const reflectionId = (uid: string, day: number): string => `${uid}_${day}`;

// ---- highlights layer (S5) --------------------------------------------------------------------------------------------

export const LAYER_MAX_ITEMS = 3000;
export const MARGIN_MAX = 280;

/** The contract's `items` map: `{"<start>-<end>": "<color>"}`, at most 3000 entries. */
export function buildLayerItems(ranges: readonly { verseStart: number; verseEnd: number; color: string }[]): Record<string, string> {
  const out: Record<string, string> = {};
  for (const r of ranges.slice(0, LAYER_MAX_ITEMS)) out[`${r.verseStart}-${r.verseEnd}`] = r.color;
  return out;
}

export function parseLayerItems(items: unknown): VerseRange[] {
  if (!items || typeof items !== 'object') return [];
  return Object.keys(items).flatMap((k) => {
    const m = /^(\d+)-(\d+)$/.exec(k);
    return m ? [{ start: Number(m[1]), end: Number(m[2]) }] : [];
  });
}

/** Stable per-person colour slot (0..5) from the member's position in the circle's member list. */
export const PERSON_COLORS = ['yellow', 'green', 'blue', 'red', 'purple', 'orange'] as const;
export const personColor = (uid: string, members: readonly string[]): string => `var(--hl-${PERSON_COLORS[Math.max(0, members.indexOf(uid)) % PERSON_COLORS.length]})`;

/** verse id -> people who highlighted it, restricted to the verses of one chapter. */
export function layerForChapter(layers: readonly { uid: string; name: string; ranges: readonly VerseRange[] }[], verses: readonly number[]): Map<number, string[]> {
  const out = new Map<number, string[]>();
  for (const v of verses) {
    const who = layers.filter((l) => l.ranges.some((r) => v >= r.start && v <= r.end)).map((l) => l.uid);
    if (who.length) out.set(v, who);
  }
  return out;
}

export interface BookLayerSpan {
  section: number;
  start: number;
  end: number;
}

/** Compact map `{"<section>:<blockStart>-<blockEnd>": "<color>"}` for a Circle book highlights layer. */
export function buildBookLayerItems(
  highlights: readonly { section: number; blockStart: number; blockEnd: number; color: string }[],
): Record<string, string> {
  const out: Record<string, string> = {};
  for (const h of highlights.slice(0, LAYER_MAX_ITEMS)) {
    out[`${h.section}:${h.blockStart}-${h.blockEnd}`] = h.color;
  }
  return out;
}

export function parseBookLayerItems(items: unknown): BookLayerSpan[] {
  if (!items || typeof items !== 'object') return [];
  const out: BookLayerSpan[] = [];
  for (const k of Object.keys(items)) {
    const m = /^(\d+):(\d+)-(\d+)$/.exec(k);
    if (m) out.push({ section: Number(m[1]), start: Number(m[2]), end: Number(m[3]) });
  }
  return out;
}

/** 1-based block index -> member uids who highlighted it in `section`. */
export function bookLayerForSection(
  layers: readonly { uid: string; spans: readonly BookLayerSpan[] }[],
  section: number,
  blockCount: number,
): Map<number, string[]> {
  const out = new Map<number, string[]>();
  for (let b = 1; b <= blockCount; b++) {
    const who = layers.filter((l) => l.spans.some((s) => s.section === section && b >= s.start && b <= s.end)).map((l) => l.uid);
    if (who.length) out.set(b, who);
  }
  return out;
}
