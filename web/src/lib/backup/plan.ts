/**
 * Restore planning (Android `BackupService.restoreWord`): turns a decoded backup, the documents that exist now and a mode into
 * the list of writes to perform. Pure, so the merge rules are unit tested; `restore.ts` executes the plan through the data layer.
 *
 * Rules, per type (MERGE; REPLACE differs where noted). "Present" means a live (not tombstoned) document:
 *   notes           upsert; MERGE keeps a present note whose `updated` is >= the backup's (a tombstoned one is revived). REPLACE: every
 *                   backup note is written and notes not in the backup are tombstoned.
 *   highlights      each backup range (oldest `updated` first) is painted over the present ones: overlapped ranges are trimmed or
 *                   split so ranges never overlap, the left part keeps its id, the right part gets a new one. Same in both modes
 *                   (REPLACE starts from an empty set).
 *   bookmarks       added when the verse has none (the existing label wins); sessions: added when no session has the same
 *                   (start, kind); verse flags: added when the verse has none.
 *   chapterProgress MERGE keeps the later readAt / listenedAt and the larger counts; REPLACE overwrites.
 *   plans           the backup's subscription, progress days and override overwrite the present ones per plan (MERGE unions the
 *                   progress days; REPLACE drops the days not in the backup). Progress or an override for a plan with no subscription
 *                   in the backup is merged into an existing plan and otherwise skipped (a plan needs a start date).
 *   customPlans, milestones   overwritten by id.
 *   prayer groups / people  added when missing (never overwritten); a person's memberships are added. Prayers: added when missing,
 *                   replaced when the backup's `updated` is newer (passages are added, reminders kept), person/group links to
 *                   rows that do not exist are dropped.
 *   memoryCards, catechisms  upsert by id, the later `updated` wins (a deletion is just a newer copy: it tombstones the present one).
 *   memoryReviews   added (doc id `<cardId>_<reviewedAt>`) when their card is known and the review is not already logged.
 *   bookHighlights  painted like highlights, per book section; bookBookmarks added when missing;
 *                   bookProgress MERGE unions readSections and takes the newer position, REPLACE overwrites;
 *                   crossLinks written when REPLACE, missing, or the backup's `updated` is >= the present one.
 *   settings        applied to the settings document (see settingsMap.ts); REPLACE resets the stores present in the file first.
 * REPLACE tombstones what the backup does not bring, per type, but (like Android) leaves memory verses, book study data and
 * catechisms alone when the file's version predates them.
 */
import { codecs } from '../../data/codec';
import {
  HIGHLIGHT_COLORS,
  NOTE_KINDS,
  type CatechismData,
  type CollectionMap,
  type CollectionName,
  type DeepPartial,
  type Doc,
  type HighlightColorId,
  type MemoryCardData,
  type NoteData,
  type PlanSubscriptionData,
  type PrayerData,
  type WordSettings,
} from '../../data/schema';
import { prefsToSettingsPatch } from './settingsMap';
import { BOOKS_VERSION, CATECHISM_VERSION, MEMORY_VERSION, type BackupFile, type NoteDto, type RestoreMode } from './types';
import type { CollectionDocs } from './build';

export type WriteOp = { op: 'put'; name: CollectionName; id: string; data: Record<string, unknown> } | { op: 'remove'; name: CollectionName; id: string };

export interface TypeCount {
  /** Human label ("notes", "highlights", ...). */
  label: string;
  incoming: number;
  /** Documents the restore creates or changes. */
  written: number;
  /** Backup items that changed nothing (already there, identical, older than what is here, or ignored by the merge rules). */
  skipped: number;
  /** Documents tombstoned (REPLACE only). */
  removed: number;
}

export interface RestorePlan {
  ops: WriteOp[];
  settings?: DeepPartial<WordSettings>;
  counts: TypeCount[];
  /** Things the restore could not do, in words (shown to the user). */
  warnings: string[];
}

const HIGHLIGHT_SET = new Set<string>(HIGHLIGHT_COLORS);
const clamp = (s: string, n: number) => (s.length > n ? s.slice(0, n) : s);
/** A usable Firestore document id from a file. */
export const validDocId = (id: string) => id.length > 0 && id.length <= 700 && !id.includes('/') && id !== '.' && id !== '..' && !/^__.*__$/.test(id);
const color = (c: string): HighlightColorId => (HIGHLIGHT_SET.has(c.toLowerCase()) ? (c.toLowerCase() as HighlightColorId) : 'yellow');
const uniq = <T,>(a: T[]) => [...new Set(a)];

type Existing<N extends CollectionName> = Map<string, Doc<N>>;
const indexOf = <N extends CollectionName>(docs: Doc<N>[]): Existing<N> => new Map(docs.map((d) => [d.id, d]));
const isLive = (d: { deleted: boolean } | undefined): boolean => !!d && !d.deleted;

class Planner {
  readonly ops: WriteOp[] = [];
  readonly counts: TypeCount[] = [];
  readonly warnings: string[] = [];
  constructor(readonly mode: RestoreMode, readonly newId: () => string) {}

  get replace() {
    return this.mode === 'replace';
  }

  count(label: string, incoming: number): TypeCount {
    const c: TypeCount = { label, incoming, written: 0, skipped: 0, removed: 0 };
    this.counts.push(c);
    return c;
  }

  /** Writes `data` unless the present document already holds exactly it. */
  put<N extends CollectionName>(c: TypeCount, name: N, id: string, data: CollectionMap[N], present?: Doc<N>): void {
    if (present && !present.deleted && sameData(name, present, data)) {
      c.skipped++;
      return;
    }
    this.ops.push({ op: 'put', name, id, data: data as unknown as Record<string, unknown> });
    c.written++;
  }

  remove(c: TypeCount, name: CollectionName, id: string): void {
    this.ops.push({ op: 'remove', name, id });
    c.removed++;
  }

  /** REPLACE: tombstones every present document of `name` that is not in `keep`. */
  clearExcept<N extends CollectionName>(c: TypeCount, name: N, existing: Existing<N>, keep: Set<string>): void {
    if (!this.replace) return;
    for (const [id, d] of existing) if (!d.deleted && !keep.has(id)) this.remove(c, name, id);
  }
}

/** True when the document already holds `data` (compared through the codec so number/array normalisation matches what is stored). */
function sameData<N extends CollectionName>(name: N, doc: Doc<N>, data: CollectionMap[N]): boolean {
  const codec = codecs[name] as { encode(d: unknown): Record<string, unknown>; keys: readonly string[] };
  const have: Record<string, unknown> = {};
  for (const k of codec.keys) if ((doc as unknown as Record<string, unknown>)[k] !== undefined) have[k] = (doc as unknown as Record<string, unknown>)[k];
  return JSON.stringify(codec.encode(have)) === JSON.stringify(codec.encode(data));
}

// ---- highlights painting -------------------------------------------------------------------------------------------------------

interface Span {
  id: string;
  group: string;
  start: number;
  end: number;
  color: string;
}

/** Paints `s` over `list` (Android HighlightMath / BookHighlightMath): overlapped spans of the same group are trimmed or split. */
function paint(list: Span[], s: Span, newId: () => string): Span[] {
  // The very same span is already there: nothing to change.
  if (list.some((h) => h.group === s.group && h.start === s.start && h.end === s.end && h.color === s.color)) return list;
  const out: Span[] = [];
  for (const h of list) {
    if (h.id === s.id) continue; // the backup replaces the document it came from
    if (h.group !== s.group || h.end < s.start || h.start > s.end) {
      out.push(h);
      continue;
    }
    if (h.start < s.start) out.push({ ...h, end: s.start - 1 });
    if (h.end > s.end) out.push({ ...h, id: newId(), start: s.end + 1 });
  }
  out.push(s);
  return out;
}

/**
 * The writes that turn `before` into `after` (matched by id). A new span identical to a present one that the result no longer
 * keeps (typical when the same backup is restored again) takes over that document's id instead of replacing it.
 */
function diffSpans<N extends 'highlights' | 'bookHighlights'>(
  p: Planner,
  c: TypeCount,
  name: N,
  before: Span[],
  after: Span[],
  existing: Existing<N>,
  toData: (s: Span) => CollectionMap[N],
): void {
  const beforeById = new Map(before.map((s) => [s.id, s]));
  const keyOf = (s: Span) => `${s.group}|${s.start}|${s.end}|${s.color}`;
  const retained = new Set(after.map((s) => s.id));
  const unclaimed = new Map<string, string[]>();
  for (const b of before) if (!retained.has(b.id)) unclaimed.set(keyOf(b), [...(unclaimed.get(keyOf(b)) ?? []), b.id]);
  const final = after.map((s) => {
    if (beforeById.has(s.id)) return s;
    const reuse = unclaimed.get(keyOf(s))?.pop();
    return reuse ? { ...s, id: reuse } : s;
  });
  const finalIds = new Set(final.map((s) => s.id));
  for (const s of final) {
    const b = beforeById.get(s.id);
    if (b && b.start === s.start && b.end === s.end && b.color === s.color && b.group === s.group && isLive(existing.get(s.id))) continue;
    p.put(c, name, s.id, toData(s), existing.get(s.id));
  }
  for (const [id, d] of existing) if (!d.deleted && !finalIds.has(id)) p.remove(c, name, id);
}

// ---- the plan -------------------------------------------------------------------------------------------------------------------

export function planRestore(file: BackupFile, docs: CollectionDocs, mode: RestoreMode, newId: () => string = () => crypto.randomUUID()): RestorePlan {
  const p = new Planner(mode, newId);
  const d = file.data;
  const v = file.version;

  restoreNotes(p, d.notes, indexOf(docs.notes));
  restoreHighlights(p, d.highlights, docs.highlights);
  restoreBookmarks(p, d.bookmarks, indexOf(docs.bookmarks));
  restoreSessions(p, d.sessions, docs.sessions);
  restoreChapterProgress(p, d.chapterProgress, indexOf(docs.chapterProgress));
  restorePlans(p, file, indexOf(docs.plans));
  restoreCustomPlans(p, d.customPlans, indexOf(docs.customPlans));
  restoreMilestones(p, d.milestones, indexOf(docs.milestones));
  restoreVerseFlags(p, d.verseFlags, indexOf(docs.verseFlags));
  restorePrayers(p, file, docs);
  const cardIds = restoreMemoryCards(p, d.memoryCards, indexOf(docs.memoryCards), v >= MEMORY_VERSION);
  restoreMemoryReviews(p, d.memoryReviews, indexOf(docs.memoryReviews), cardIds, v >= MEMORY_VERSION);
  restoreCatechisms(p, d.catechisms, indexOf(docs.catechisms), v >= CATECHISM_VERSION);
  restoreBookStudy(p, file, docs);

  if (d.partners.length) p.warnings.push(`${d.partners.length} reading partner check-in${d.partners.length === 1 ? '' : 's'} were not restored: the web app has no reading partners.`);
  const settings = prefsToSettingsPatch(d.settings, mode);
  return { ops: p.ops, ...(settings ? { settings } : {}), counts: p.counts.filter((c) => c.incoming > 0 || c.removed > 0), warnings: p.warnings };
}

function noteData(n: NoteDto): NoteData {
  const kind = (NOTE_KINDS as readonly string[]).includes(n.kind) ? (n.kind as NoteData['kind']) : 'free';
  return {
    kind,
    title: clamp(n.title, 500),
    bodyMd: clamp(n.bodyMd, 200000),
    tags: uniq(n.tags).slice(0, 50),
    anchorStart: n.anchorStart ?? undefined,
    anchorEnd: n.anchorEnd ?? undefined,
    day: n.day ? clamp(n.day, 10) : undefined,
    planId: n.planId ? clamp(n.planId, 200) : undefined,
    planDay: n.planDay ?? undefined,
    bookId: n.bookId ? clamp(n.bookId, 128) : undefined,
    bookTitle: n.bookTitle ? clamp(n.bookTitle, 200) : undefined,
    bookSection: n.bookSection ?? undefined,
    bookStart: n.bookStart ?? undefined,
    bookEnd: n.bookEnd ?? undefined,
    bookQuote: n.bookQuote ? clamp(n.bookQuote, 1000) : undefined,
  };
}

function restoreNotes(p: Planner, notes: NoteDto[], existing: Existing<'notes'>) {
  const c = p.count('notes', notes.length);
  const keep = new Set<string>();
  for (const n of notes) {
    if (!validDocId(n.id)) {
      c.skipped++;
      continue;
    }
    keep.add(n.id);
    const old = existing.get(n.id);
    // Android: MERGE leaves a present note alone when it is not older than the backup's copy.
    if (!p.replace && old && !old.deleted && old.updated.getTime() >= n.updated) {
      c.skipped++;
      continue;
    }
    p.put(c, 'notes', n.id, noteData(n), old);
  }
  p.clearExcept(c, 'notes', existing, keep);
}

function restoreHighlights(p: Planner, highlights: BackupFile['data']['highlights'], docs: CollectionDocs['highlights']) {
  const c = p.count('highlights', highlights.length);
  const existing = indexOf(docs);
  const live: Span[] = docs.filter((h) => !h.deleted).map((h) => ({ id: h.id, group: '', start: h.verseStart, end: h.verseEnd, color: h.color }));
  let list = p.replace ? [] : live;
  let painted = 0;
  // Later entries win over overlapping ones (Android sorts by `updated`; the sort is stable).
  for (const h of [...highlights].sort((a, b) => a.updated - b.updated)) {
    if (h.verseStart > h.verseEnd || h.verseStart < 0) continue;
    const col = color(h.color);
    const next = paint(list, { id: p.newId(), group: '', start: h.verseStart, end: h.verseEnd, color: col }, p.newId);
    if (next !== list) painted++;
    list = next;
  }
  c.skipped = highlights.length - painted;
  diffSpans(p, c, 'highlights', live, list, existing, (s) => ({ verseStart: s.start, verseEnd: s.end, color: s.color as HighlightColorId }));
}

function restoreBookmarks(p: Planner, bookmarks: BackupFile['data']['bookmarks'], existing: Existing<'bookmarks'>) {
  const c = p.count('bookmarks', bookmarks.length);
  const seen = new Set<string>();
  for (const b of bookmarks) {
    const id = String(b.verseId);
    if (seen.has(id)) {
      c.skipped++;
      continue;
    }
    seen.add(id);
    // Android inserts with IGNORE on the verse: a bookmark that is already there keeps its label.
    if (!p.replace && isLive(existing.get(id))) c.skipped++;
    else p.put(c, 'bookmarks', id, { label: b.label }, existing.get(id));
  }
  p.clearExcept(c, 'bookmarks', existing, seen);
}

function restoreSessions(p: Planner, sessions: BackupFile['data']['sessions'], docs: CollectionDocs['sessions']) {
  const c = p.count('sessions', sessions.length);
  const key = (start: number, kind: string) => `${start}|${kind}`;
  const present = new Map(docs.filter((s) => !s.deleted).map((s) => [key(s.start, s.kind), s]));
  const keep = new Set<string>();
  const seen = new Set<string>();
  for (const s of sessions) {
    const kind = s.kind.toLowerCase();
    if (kind !== 'read' && kind !== 'listen') {
      c.skipped++;
      continue;
    }
    const k = key(s.start, kind);
    if (seen.has(k)) {
      c.skipped++;
      continue;
    }
    seen.add(k);
    const old = present.get(k);
    if (old) keep.add(old.id);
    if (old && !p.replace) {
      c.skipped++;
      continue;
    }
    p.put(c, 'sessions', old?.id ?? p.newId(), { start: s.start, end: s.end, kind, verseStart: s.verseStart, verseEnd: s.verseEnd, seconds: s.seconds }, old);
  }
  p.clearExcept(c, 'sessions', indexOf(docs), keep);
}

const later = (a: number | undefined, b: number | undefined) => (a === undefined ? b : b === undefined ? a : Math.max(a, b));

function restoreChapterProgress(p: Planner, rows: BackupFile['data']['chapterProgress'], existing: Existing<'chapterProgress'>) {
  const c = p.count('chapter progress', rows.length);
  const keep = new Set<string>();
  for (const r of rows) {
    const id = String(r.chapterId);
    keep.add(id);
    const old = existing.get(id);
    const incoming = { readAt: r.readAt ?? undefined, listenedAt: r.listenedAt ?? undefined, readCount: r.readCount, listenCount: r.listenCount };
    const data = !p.replace && isLive(old)
      ? {
          readAt: later(old?.readAt, incoming.readAt),
          listenedAt: later(old?.listenedAt, incoming.listenedAt),
          readCount: Math.max(old?.readCount ?? 0, incoming.readCount),
          listenCount: Math.max(old?.listenCount ?? 0, incoming.listenCount),
        }
      : incoming;
    p.put(c, 'chapterProgress', id, data, old);
  }
  p.clearExcept(c, 'chapterProgress', existing, keep);
}

function restorePlans(p: Planner, file: BackupFile, existing: Existing<'plans'>) {
  const d = file.data;
  const c = p.count('plans', d.plansSubscribed.length);
  const subs = new Map(d.plansSubscribed.filter((s) => validDocId(s.planId)).map((s) => [s.planId, s]));
  const progress = new Map<string, Record<string, { completedAt: number; via: 'read' | 'listen' | 'manual' }>>();
  for (const r of d.planProgress) {
    if (!validDocId(r.planId) || r.day < 1) continue;
    const m = progress.get(r.planId) ?? {};
    m[String(r.day)] = { completedAt: r.completedAt, via: r.via === 'listen' || r.via === 'manual' ? r.via : 'read' };
    progress.set(r.planId, m);
  }
  const overrides = new Map(d.planOverrides.filter((o) => validDocId(o.planId)).map((o) => [o.planId, o.json]));
  const keep = new Set<string>();
  let orphaned = 0;
  for (const planId of new Set([...subs.keys(), ...progress.keys(), ...overrides.keys()])) {
    const old = existing.get(planId);
    const oldLive = isLive(old) ? old : undefined;
    const sub = subs.get(planId);
    if (!sub && !oldLive) {
      orphaned++;
      continue;
    }
    if (!sub && p.replace) continue; // REPLACE clears the subscription table, so only subscriptions in the backup survive
    keep.add(planId);
    const inc = progress.get(planId) ?? {};
    const base = p.replace ? {} : (oldLive?.progress ?? {});
    const data: PlanSubscriptionData = {
      startDate: sub?.startDate ?? oldLive?.startDate ?? '',
      mode: sub?.mode ?? oldLive?.mode ?? 'subscription',
      progress: { ...base, ...inc },
      override: overrides.get(planId) ?? (p.replace ? undefined : oldLive?.override),
    };
    p.put(c, 'plans', planId, data, old);
  }
  if (orphaned) p.warnings.push(`${orphaned} plan${orphaned === 1 ? '' : 's'} with progress but no subscription in the backup were skipped.`);
  p.clearExcept(c, 'plans', existing, keep);
}

function restoreCustomPlans(p: Planner, rows: BackupFile['data']['customPlans'], existing: Existing<'customPlans'>) {
  const c = p.count('custom plans', rows.length);
  const keep = new Set<string>();
  for (const r of rows) {
    if (!validDocId(r.id)) {
      c.skipped++;
      continue;
    }
    keep.add(r.id);
    p.put(c, 'customPlans', r.id, { name: r.name, description: r.description, icon: r.icon, json: r.json }, existing.get(r.id));
  }
  p.clearExcept(c, 'customPlans', existing, keep);
}

function restoreMilestones(p: Planner, rows: BackupFile['data']['milestones'], existing: Existing<'milestones'>) {
  const c = p.count('milestones', rows.length);
  const keep = new Set<string>();
  for (const r of rows) {
    if (!validDocId(r.id)) {
      c.skipped++;
      continue;
    }
    keep.add(r.id);
    p.put(c, 'milestones', r.id, { achievedAt: r.achievedAt, seen: r.seen }, existing.get(r.id));
  }
  p.clearExcept(c, 'milestones', existing, keep);
}

function restoreVerseFlags(p: Planner, rows: BackupFile['data']['verseFlags'], existing: Existing<'verseFlags'>) {
  const c = p.count('verse flags', rows.length);
  const keep = new Set<string>();
  for (const r of rows) {
    const id = String(r.verseId);
    if (keep.has(id)) {
      c.skipped++;
      continue;
    }
    keep.add(id);
    if (!p.replace && isLive(existing.get(id))) c.skipped++;
    else p.put(c, 'verseFlags', id, { positionMs: r.positionMs ?? undefined }, existing.get(id));
  }
  p.clearExcept(c, 'verseFlags', existing, keep);
}

function restorePrayers(p: Planner, file: BackupFile, docs: CollectionDocs) {
  const d = file.data;
  const groups = indexOf(docs.prayerGroups);
  const people = indexOf(docs.prayerPeople);
  const prayers = indexOf(docs.prayers);
  const cg = p.count('prayer groups', d.prayerGroups.length);
  const cp = p.count('prayer people', d.prayerPeople.length);
  const cr = p.count('prayers', d.prayers.length);

  const keepGroups = new Set<string>();
  for (const g of d.prayerGroups) {
    if (!validDocId(g.id)) {
      cg.skipped++;
      continue;
    }
    keepGroups.add(g.id);
    if (!p.replace && isLive(groups.get(g.id))) cg.skipped++; // Android inserts with IGNORE: an existing group is never changed
    else p.put(cg, 'prayerGroups', g.id, { name: g.name, sort: g.sort }, groups.get(g.id));
  }
  p.clearExcept(cg, 'prayerGroups', groups, keepGroups);
  const knownGroups = new Set([...keepGroups, ...(p.replace ? [] : [...groups].filter(([, g]) => !g.deleted).map(([id]) => id))]);

  const keepPeople = new Set<string>();
  for (const person of d.prayerPeople) {
    if (!validDocId(person.id)) {
      cp.skipped++;
      continue;
    }
    keepPeople.add(person.id);
    const old = people.get(person.id);
    const links = person.groupIds.filter((g) => knownGroups.has(g));
    if (!p.replace && isLive(old)) {
      // The person row is kept; memberships are added.
      const merged = uniq([...(old?.groupIds ?? []), ...links]);
      p.put(cp, 'prayerPeople', person.id, { name: old?.name ?? person.name, note: old?.note ?? person.note, groupIds: merged }, old);
    } else p.put(cp, 'prayerPeople', person.id, { name: person.name, note: person.note, groupIds: uniq(links) }, old);
  }
  p.clearExcept(cp, 'prayerPeople', people, keepPeople);
  const knownPeople = new Set([...keepPeople, ...(p.replace ? [] : [...people].filter(([, x]) => !x.deleted).map(([id]) => id))]);

  const keepPrayers = new Set<string>();
  for (const r of d.prayers) {
    if (!validDocId(r.id)) {
      cr.skipped++;
      continue;
    }
    keepPrayers.add(r.id);
    const old = prayers.get(r.id);
    const data: PrayerData = {
      title: r.title,
      details: r.details,
      personId: r.personId && knownPeople.has(r.personId) ? r.personId : undefined,
      groupId: r.groupId && knownGroups.has(r.groupId) ? r.groupId : undefined,
      status: r.status === 'answered' ? 'answered' : 'active',
      answeredAt: r.answeredAt ?? undefined,
      answerNote: r.answerNote,
      prayedCount: r.prayedCount,
      lastPrayed: r.lastPrayed ?? undefined,
      verses: r.passages.map((x) => ({ start: x.start, end: x.end })),
      reminders: r.reminders.map((x) => ({ minuteOfDay: x.minuteOfDay, days: x.days, enabled: x.enabled, ...(x.date ? { date: x.date } : {}) })),
    };
    if (p.replace || !isLive(old)) p.put(cr, 'prayers', r.id, data, old);
    else if (old && old.updated.getTime() < r.updated) {
      // Android: updatePrayer + insertVerses (passages are added) and the reminders stay as they were.
      const verses = [...old.verses];
      for (const v of data.verses) if (!verses.some((x) => x.start === v.start && x.end === v.end)) verses.push(v);
      p.put(cr, 'prayers', r.id, { ...data, verses, reminders: old.reminders }, old);
    } else cr.skipped++;
  }
  p.clearExcept(cr, 'prayers', prayers, keepPrayers);
}

function restoreMemoryCards(p: Planner, cards: BackupFile['data']['memoryCards'], existing: Existing<'memoryCards'>, clears: boolean): Set<string> {
  const c = p.count('memory cards', cards.length);
  const replacing = p.replace && clears; // Android only empties the deck when the file is new enough to carry one
  const known = new Set<string>(replacing ? [] : existing.keys());
  const touched = new Set<string>();
  for (const card of cards) {
    if (!validDocId(card.id)) {
      c.skipped++;
      continue;
    }
    known.add(card.id);
    touched.add(card.id);
    const old = existing.get(card.id);
    // Android `mergeCard`: insert, or replace when the backup's copy is newer (a deletion is just a newer copy).
    if (!replacing && old && !(old.updated.getTime() < card.updated)) {
      c.skipped++;
      continue;
    }
    if (card.deleted) {
      if (isLive(old)) p.remove(c, 'memoryCards', card.id);
      else c.skipped++;
      continue;
    }
    const catechism = card.kind === 'catechism' && !!card.catechismId && !!card.itemId;
    const data: MemoryCardData = {
      verseStart: card.verseStart,
      verseEnd: card.verseEnd,
      due: card.due,
      stability: card.stability,
      difficulty: card.difficulty,
      reps: card.reps,
      lapses: card.lapses,
      state: card.state,
      step: card.step,
      lastReview: card.lastReview ?? undefined,
      clozeStage: Math.min(4, Math.max(0, card.clozeStage)),
      ...(catechism ? { kind: 'catechism' as const, catechismId: card.catechismId ?? undefined, itemId: card.itemId ?? undefined } : {}),
    };
    p.put(c, 'memoryCards', card.id, data, old);
  }
  if (clears) p.clearExcept(c, 'memoryCards', existing, touched);
  return known;
}

function restoreMemoryReviews(p: Planner, reviews: BackupFile['data']['memoryReviews'], existing: Existing<'memoryReviews'>, cardIds: Set<string>, clears: boolean) {
  const c = p.count('memory reviews', reviews.length);
  const keep = new Set<string>();
  for (const r of reviews) {
    const id = `${r.cardId}_${r.reviewedAt}`;
    if (!cardIds.has(r.cardId) || !validDocId(id)) {
      c.skipped++;
      continue;
    }
    keep.add(id);
    if (isLive(existing.get(id))) c.skipped++; // already logged: INSERT IGNORE
    else p.put(c, 'memoryReviews', id, { cardId: r.cardId, reviewedAt: r.reviewedAt, rating: r.rating, state: r.state, elapsedDays: r.elapsedDays, scheduledDays: r.scheduledDays }, existing.get(id));
  }
  if (clears) p.clearExcept(c, 'memoryReviews', existing, keep);
}

function restoreCatechisms(p: Planner, rows: BackupFile['data']['catechisms'], existing: Existing<'catechisms'>, clears: boolean) {
  const c = p.count('catechisms', rows.length);
  const touched = new Set<string>();
  for (const r of rows) {
    if (!validDocId(r.id)) {
      c.skipped++;
      continue;
    }
    touched.add(r.id);
    const old = existing.get(r.id);
    const replacing = p.replace && clears;
    if (!replacing && old && !(old.updated.getTime() < r.updated)) {
      c.skipped++;
      continue;
    }
    if (r.deleted) {
      if (isLive(old)) p.remove(c, 'catechisms', r.id);
      else c.skipped++;
      continue;
    }
    if (r.items.length > 500) p.warnings.push(`"${r.title}" has more than 500 items; only the first 500 were restored.`);
    const data: CatechismData = {
      title: clamp(r.title, 200),
      description: clamp(r.description, 4000),
      items: r.items.slice(0, 500).map((i) => ({ id: i.id, n: i.number, q: clamp(i.question, 1000), a: clamp(i.answerMd, 8000) })),
      ...(r.sourceCircle !== null && r.sourceId !== null && r.sourceRev !== null ? { source: { circle: r.sourceCircle, id: r.sourceId, rev: r.sourceRev } } : {}),
    };
    p.put(c, 'catechisms', r.id, data, old);
  }
  if (clears) p.clearExcept(c, 'catechisms', existing, touched);
}

function restoreBookStudy(p: Planner, file: BackupFile, docs: CollectionDocs) {
  const d = file.data;
  const clears = file.version >= BOOKS_VERSION;

  // highlights
  const ch = p.count('book highlights', d.bookHighlights.length);
  const hExisting = indexOf(docs.bookHighlights);
  const liveSpans: Span[] = docs.bookHighlights.filter((h) => !h.deleted).map((h) => ({ id: h.id, group: `${h.bookId}\u0000${h.section}`, start: h.blockStart, end: h.blockEnd, color: h.color }));
  let list = p.replace && clears ? [] : liveSpans;
  for (const h of [...d.bookHighlights].sort((a, b) => a.updated - b.updated)) {
    const s = Math.min(h.blockStart, h.blockEnd);
    const e = Math.max(h.blockStart, h.blockEnd);
    const id = h.uuid && validDocId(h.uuid) ? h.uuid : p.newId();
    list = paint(list, { id, group: `${h.bookId}\u0000${h.section}`, start: s, end: e, color: color(h.color) }, p.newId);
  }
  const groupInfo = new Map<string, { bookId: string; section: number }>();
  for (const h of [...d.bookHighlights, ...docs.bookHighlights]) groupInfo.set(`${h.bookId}\u0000${h.section}`, { bookId: h.bookId, section: h.section });
  diffSpans(p, ch, 'bookHighlights', liveSpans, list, hExisting, (s) => {
    const g = groupInfo.get(s.group) ?? { bookId: '', section: 0 };
    return { bookId: g.bookId, section: g.section, blockStart: s.start, blockEnd: s.end, color: s.color as HighlightColorId };
  });
  // diffSpans tombstones everything it does not find; without the clear (older file) nothing is dropped because `list` kept them.

  // bookmarks
  const cb = p.count('book bookmarks', d.bookBookmarks.length);
  const bExisting = indexOf(docs.bookBookmarks);
  const keepB = new Set<string>();
  for (const b of d.bookBookmarks) {
    const id = `${b.bookId}:${b.section}:${b.block}`;
    if (!validDocId(id) || keepB.has(id)) {
      cb.skipped++;
      continue;
    }
    keepB.add(id);
    if (!(p.replace && clears) && isLive(bExisting.get(id))) cb.skipped++;
    else p.put(cb, 'bookBookmarks', id, { bookId: b.bookId, section: b.section, block: b.block, label: b.label }, bExisting.get(id));
  }
  if (clears) p.clearExcept(cb, 'bookBookmarks', bExisting, keepB);

  // progress
  const cpg = p.count('book progress', d.bookProgress.length);
  const pExisting = indexOf(docs.bookProgress);
  const keepP = new Set<string>();
  const readSections = (s: string) => s.split(',').flatMap((x) => (/^\s*\d+\s*$/.test(x) ? [Number(x)] : []));
  for (const r of d.bookProgress) {
    if (!validDocId(r.bookId)) {
      cpg.skipped++;
      continue;
    }
    keepP.add(r.bookId);
    const old = pExisting.get(r.bookId);
    const inc = { section: r.section, block: r.block, scrollOffset: r.scrollOffset, readSections: uniq(readSections(r.readSections)).sort((a, b) => a - b) };
    if (!(p.replace && clears) && old && isLive(old)) {
      const newest = r.updated >= old.updated.getTime() ? inc : { section: old.section, block: old.block, scrollOffset: old.scrollOffset };
      p.put(cpg, 'bookProgress', r.bookId, { ...newest, readSections: uniq([...old.readSections, ...inc.readSections]).sort((a, b) => a - b) }, old);
    } else p.put(cpg, 'bookProgress', r.bookId, inc, old);
  }
  if (clears) p.clearExcept(cpg, 'bookProgress', pExisting, keepP);

  // cross-links
  const cl = p.count('cross-links', d.crossLinks.length);
  const lExisting = indexOf(docs.crossLinks);
  const keepL = new Set<string>();
  for (const l of d.crossLinks) {
    if (!validDocId(l.id) || (l.sourceKind !== 'bible' && l.sourceKind !== 'book') || (l.targetKind !== 'bible' && l.targetKind !== 'book')) {
      cl.skipped++;
      continue;
    }
    keepL.add(l.id);
    const old = lExisting.get(l.id);
    if (!(p.replace && clears) && isLive(old) && old && l.updated < old.updated.getTime()) {
      cl.skipped++;
      continue;
    }
    p.put(
      cl,
      'crossLinks',
      l.id,
      {
        sourceKind: l.sourceKind,
        sourceBookId: l.sourceBookId ?? undefined,
        sourceSection: l.sourceSection ?? undefined,
        sourceStart: l.sourceStart,
        sourceEnd: l.sourceEnd,
        targetKind: l.targetKind,
        targetBookId: l.targetBookId ?? undefined,
        targetSection: l.targetSection ?? undefined,
        targetStart: l.targetStart,
        targetEnd: l.targetEnd,
        sourceLabel: l.sourceLabel,
        targetLabel: l.targetLabel,
        note: l.note,
      },
      old,
    );
  }
  if (clears) p.clearExcept(cl, 'crossLinks', lExisting, keepL);
}

/** One-line summary of a finished restore, in the style of Android's ("Merged backup: 3 notes, 2 highlights, ..."). */
export function summarize(counts: TypeCount[], mode: RestoreMode): string {
  const parts = counts.filter((c) => c.incoming > 0).map((c) => `${c.incoming.toLocaleString('en-US')} ${c.label}`);
  return `${mode === 'replace' ? 'Replaced with' : 'Merged'} backup: ${parts.length ? parts.join(', ') : 'nothing to restore'}`;
}
