/**
 * Builds a `word-backup` file from the web data (Android `BackupService.buildBackup`). Pure: the caller loads every document of
 * every collection (tombstones included) and the settings.
 *
 * Field mapping (web collection / field -> Android DTO) is the inverse of the Android sync mapping (`core/sync/.../DocStore.kt`):
 *
 *   notes            -> notes (live only)                 id = doc id, created/updated = doc timestamps in ms
 *   highlights       -> highlights                        id = 1..n (Room row ids mean nothing across devices)
 *   bookmarks        -> bookmarks                         doc id = verse id; id = 1..n
 *   sessions         -> sessions                          kind upper case (READ / LISTEN) as Room stores it
 *   chapterProgress  -> chapterProgress                   doc id = chapter id
 *   plans            -> plansSubscribed + planProgress + planOverrides   one doc holds all three
 *   customPlans      -> customPlans
 *   milestones       -> milestones
 *   verseFlags       -> verseFlags                        doc id = verse id
 *   prayerGroups / prayerPeople / prayers -> prayerGroups / prayerPeople / prayers   (verses -> passages)
 *   memoryCards / memoryReviews -> same names             cards include tombstones (deleted = true), kind defaults to "verse"
 *   catechisms       -> catechisms                        tombstones included; items q/a/n -> question/answerMd/number
 *   bookHighlights   -> bookHighlights                    uuid = doc id
 *   bookBookmarks    -> bookBookmarks
 *   bookProgress     -> bookProgress                      readSections int[] -> "0,1,2"
 *   crossLinks       -> crossLinks
 *   settings         -> settings.reader / audio / habit (+ web), see settingsMap.ts
 *   (partners: the web has none, so the list is empty)
 */
import type { CollectionName, Doc, WordSettings } from '../../data/schema';
import { settingsToPrefs } from './settingsMap';
import { BACKUP_FORMAT, BACKUP_VERSION, emptyData, type BackupData, type BackupFile } from './types';

/** Every document of every collection, tombstones included. */
export type CollectionDocs = { [N in CollectionName]: Doc<N>[] };

export function emptyDocs(): CollectionDocs {
  return {
    notes: [], highlights: [], bookmarks: [], sessions: [], chapterProgress: [], plans: [], customPlans: [], milestones: [], verseFlags: [],
    prayers: [], prayerPeople: [], prayerGroups: [], bookHighlights: [], bookBookmarks: [], bookProgress: [], crossLinks: [], catechisms: [],
    memoryCards: [], memoryReviews: [],
  };
}

const ms = (d: Date) => d.getTime();
const live = <T extends { deleted: boolean }>(docs: T[]) => docs.filter((d) => !d.deleted);
const byId = <T extends { id: string }>(a: T, b: T) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0);
const intId = (id: string): number | undefined => (/^-?\d+$/.test(id) ? Number(id) : undefined);

export function buildBackupData(docs: CollectionDocs, settings: WordSettings): BackupData {
  const out = emptyData();

  out.notes = live(docs.notes)
    .sort((a, b) => ms(a.created) - ms(b.created) || byId(a, b))
    .map((n) => ({
      id: n.id,
      kind: n.kind,
      title: n.title,
      bodyMd: n.bodyMd,
      anchorStart: n.anchorStart ?? null,
      anchorEnd: n.anchorEnd ?? null,
      tags: [...n.tags],
      created: ms(n.created),
      updated: ms(n.updated),
      deleted: false,
      day: n.day ?? null,
      planId: n.planId ?? null,
      planDay: n.planDay ?? null,
      bookId: n.bookId ?? null,
      bookTitle: n.bookTitle ?? null,
      bookSection: n.bookSection ?? null,
      bookStart: n.bookStart ?? null,
      bookEnd: n.bookEnd ?? null,
      bookQuote: n.bookQuote ?? null,
    }));

  out.highlights = live(docs.highlights)
    .sort((a, b) => a.verseStart - b.verseStart || byId(a, b))
    .map((h, i) => ({ id: i + 1, verseStart: h.verseStart, verseEnd: h.verseEnd, color: h.color, created: ms(h.created), updated: ms(h.updated) }));

  out.bookmarks = live(docs.bookmarks)
    .flatMap((b) => {
      const verseId = intId(b.id);
      return verseId === undefined ? [] : [{ verseId, label: b.label, created: ms(b.created) }];
    })
    .sort((a, b) => a.verseId - b.verseId)
    .map((b, i) => ({ id: i + 1, ...b }));

  out.sessions = live(docs.sessions)
    .sort((a, b) => a.start - b.start || byId(a, b))
    .map((s) => ({ start: s.start, end: s.end, kind: s.kind.toUpperCase(), verseStart: s.verseStart, verseEnd: s.verseEnd, seconds: s.seconds }));

  out.chapterProgress = live(docs.chapterProgress)
    .flatMap((c) => {
      const chapterId = intId(c.id);
      return chapterId === undefined ? [] : [{ chapterId, readAt: c.readAt ?? null, listenedAt: c.listenedAt ?? null, readCount: c.readCount, listenCount: c.listenCount }];
    })
    .sort((a, b) => a.chapterId - b.chapterId);

  for (const p of live(docs.plans).sort(byId)) {
    out.plansSubscribed.push({ planId: p.id, startDate: p.startDate, mode: p.mode });
    for (const [day, e] of Object.entries(p.progress)) {
      const d = intId(day);
      if (d !== undefined) out.planProgress.push({ planId: p.id, day: d, completedAt: e.completedAt, via: e.via });
    }
    if (p.override) out.planOverrides.push({ planId: p.id, json: p.override, updated: ms(p.updated) });
  }
  out.planProgress.sort((a, b) => (a.planId < b.planId ? -1 : a.planId > b.planId ? 1 : a.day - b.day));

  out.customPlans = live(docs.customPlans)
    .sort((a, b) => ms(a.created) - ms(b.created) || byId(a, b))
    .map((c) => ({ id: c.id, name: c.name, description: c.description, icon: c.icon, json: c.json, created: ms(c.created) }));

  out.milestones = live(docs.milestones)
    .sort((a, b) => a.achievedAt - b.achievedAt || byId(a, b))
    .map((m) => ({ id: m.id, achievedAt: m.achievedAt, seen: m.seen }));

  out.verseFlags = live(docs.verseFlags)
    .flatMap((v) => {
      const verseId = intId(v.id);
      return verseId === undefined ? [] : [{ verseId, positionMs: v.positionMs ?? null, created: ms(v.created) }];
    })
    .sort((a, b) => a.verseId - b.verseId);

  out.prayerGroups = live(docs.prayerGroups)
    .sort((a, b) => a.sort - b.sort || byId(a, b))
    .map((g) => ({ id: g.id, name: g.name, sort: g.sort, created: ms(g.created) }));
  out.prayerPeople = live(docs.prayerPeople)
    .sort((a, b) => ms(a.created) - ms(b.created) || byId(a, b))
    .map((p) => ({ id: p.id, name: p.name, note: p.note, groupIds: [...p.groupIds], created: ms(p.created), updated: ms(p.updated) }));
  out.prayers = live(docs.prayers)
    .sort((a, b) => ms(a.created) - ms(b.created) || byId(a, b))
    .map((p) => ({
      id: p.id,
      title: p.title,
      details: p.details,
      personId: p.personId ?? null,
      groupId: p.groupId ?? null,
      status: p.status,
      created: ms(p.created),
      updated: ms(p.updated),
      answeredAt: p.answeredAt ?? null,
      answerNote: p.answerNote,
      prayedCount: p.prayedCount,
      lastPrayed: p.lastPrayed ?? null,
      passages: p.verses.map((v) => ({ start: v.start, end: v.end })),
      reminders: p.reminders.map((r) => ({ minuteOfDay: r.minuteOfDay, days: r.days, date: r.date ?? null, enabled: r.enabled })),
    }));

  out.memoryCards = [...docs.memoryCards]
    .sort((a, b) => ms(a.created) - ms(b.created) || byId(a, b))
    .map((c) => {
      const catechism = c.kind === 'catechism' && !!c.catechismId && !!c.itemId;
      return {
        id: c.id,
        verseStart: c.verseStart,
        verseEnd: c.verseEnd,
        created: ms(c.created),
        updated: ms(c.updated),
        deleted: c.deleted,
        due: c.due,
        stability: c.stability,
        difficulty: c.difficulty,
        reps: c.reps,
        lapses: c.lapses,
        state: c.state,
        step: c.step,
        lastReview: c.lastReview ?? null,
        clozeStage: Math.min(4, Math.max(0, c.clozeStage)),
        kind: catechism ? 'catechism' : 'verse',
        catechismId: catechism ? (c.catechismId ?? null) : null,
        itemId: catechism ? (c.itemId ?? null) : null,
      };
    });
  out.memoryReviews = live(docs.memoryReviews)
    .sort((a, b) => a.reviewedAt - b.reviewedAt || byId(a, b))
    .map((r) => ({ cardId: r.cardId, reviewedAt: r.reviewedAt, rating: r.rating, state: r.state, elapsedDays: r.elapsedDays, scheduledDays: r.scheduledDays }));

  out.catechisms = [...docs.catechisms]
    .sort((a, b) => ms(a.created) - ms(b.created) || byId(a, b))
    .map((c) => ({
      id: c.id,
      title: c.title,
      description: c.description,
      sourceCircle: c.source?.circle ?? null,
      sourceId: c.source?.id ?? null,
      sourceRev: c.source?.rev ?? null,
      created: ms(c.created),
      updated: ms(c.updated),
      deleted: c.deleted,
      items: c.items.map((i) => ({ id: i.id, number: i.n, question: i.q, answerMd: i.a })),
    }));

  out.bookHighlights = live(docs.bookHighlights)
    .sort((a, b) => (a.bookId < b.bookId ? -1 : a.bookId > b.bookId ? 1 : a.section - b.section || a.blockStart - b.blockStart))
    .map((h, i) => ({ id: i + 1, bookId: h.bookId, section: h.section, blockStart: h.blockStart, blockEnd: h.blockEnd, color: h.color, created: ms(h.created), updated: ms(h.updated), uuid: h.id }));
  out.bookBookmarks = live(docs.bookBookmarks)
    .sort((a, b) => (a.bookId < b.bookId ? -1 : a.bookId > b.bookId ? 1 : a.section - b.section || a.block - b.block))
    .map((b, i) => ({ id: i + 1, bookId: b.bookId, section: b.section, block: b.block, label: b.label, created: ms(b.created) }));
  out.bookProgress = live(docs.bookProgress)
    .sort(byId)
    .map((p) => ({
      bookId: p.id,
      section: p.section,
      block: p.block,
      scrollOffset: p.scrollOffset,
      readSections: [...p.readSections].sort((a, b) => a - b).join(','),
      updated: ms(p.updated),
    }));
  out.crossLinks = live(docs.crossLinks)
    .sort((a, b) => ms(a.created) - ms(b.created) || byId(a, b))
    .map((l) => ({
      id: l.id,
      sourceKind: l.sourceKind,
      sourceBookId: l.sourceBookId ?? null,
      sourceSection: l.sourceSection ?? null,
      sourceStart: l.sourceStart,
      sourceEnd: l.sourceEnd,
      targetKind: l.targetKind,
      targetBookId: l.targetBookId ?? null,
      targetSection: l.targetSection ?? null,
      targetStart: l.targetStart,
      targetEnd: l.targetEnd,
      sourceLabel: l.sourceLabel,
      targetLabel: l.targetLabel,
      note: l.note,
      created: ms(l.created),
      updated: ms(l.updated),
    }));

  out.settings = settingsToPrefs(settings);
  return out;
}

export function buildBackup(docs: CollectionDocs, settings: WordSettings, now: Date, appVersion: string): BackupFile {
  return { format: BACKUP_FORMAT, version: BACKUP_VERSION, createdAt: now.toISOString(), appVersion, data: buildBackupData(docs, settings) };
}

export function backupFilename(now: Date): string {
  return `word-backup-${now.toISOString().slice(0, 10)}.json`;
}
