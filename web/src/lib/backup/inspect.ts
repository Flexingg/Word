/** Reading a chosen file: what it is, what it holds (the preview), what could not be read. Pure. */
import { decodeBackupObject, looksLikeLegacyWebBackup, parseJsonObject } from './codec';
import { legacyCounts, parseLegacyWebBackup, type LegacyParsed } from './legacy';
import { LIST_KEYS, type BackupFile, type ListKey } from './types';

export interface PreviewRow {
  label: string;
  count: number;
}

export type Inspected =
  | { kind: 'word'; file: BackupFile; skipped: Partial<Record<ListKey, number>>; rows: PreviewRow[]; hasSettings: boolean; createdAt: string; appVersion: string; notes: string[] }
  | { kind: 'legacy'; parsed: LegacyParsed; rows: PreviewRow[]; hasSettings: false; createdAt: ''; appVersion: ''; notes: string[] };

const LABELS: Record<ListKey, string> = {
  notes: 'Notes',
  highlights: 'Highlights',
  bookmarks: 'Bookmarks',
  sessions: 'Reading and listening sessions',
  chapterProgress: 'Chapters read or listened to',
  plansSubscribed: 'Plans',
  planProgress: 'Plan days completed',
  customPlans: 'Custom plans',
  planOverrides: 'Plan schedule changes',
  milestones: 'Milestones',
  verseFlags: 'Flagged verses',
  partners: 'Reading partners (not restored on the web)',
  prayerGroups: 'Prayer groups',
  prayerPeople: 'People you pray for',
  prayers: 'Prayers',
  memoryCards: 'Memory cards',
  memoryReviews: 'Memory reviews',
  bookHighlights: 'Book highlights',
  bookBookmarks: 'Book bookmarks',
  bookProgress: 'Book reading progress',
  crossLinks: 'Cross-links',
  catechisms: 'Catechisms',
};

/** Counts per type, in display order; tombstones (deleted notes, cards, catechisms) are not counted as items. */
export function previewRows(file: BackupFile): PreviewRow[] {
  const d = file.data;
  const count = (k: ListKey): number => {
    const list = d[k] as { deleted?: boolean }[];
    return list.filter((x) => !x.deleted).length;
  };
  return LIST_KEYS.map((k) => ({ label: LABELS[k], count: count(k) })).filter((r) => r.count > 0);
}

/** Parses the text of a chosen file as a Word backup or a legacy WordWideWeb backup. Throws [BackupError]. */
export function inspectBackupText(text: string): Inspected {
  const root = parseJsonObject(text);
  if (looksLikeLegacyWebBackup(root)) {
    const parsed = parseLegacyWebBackup(root);
    const c = legacyCounts(parsed);
    const notes = ['WordWideWeb web-app backup: highlights and chapter notes are imported (merged). Settings, history, plans and statistics are not imported.'];
    if (parsed.skippedWordHighlights) notes.push(`${parsed.skippedWordHighlights} word-level highlights will be skipped.`);
    return {
      kind: 'legacy',
      parsed,
      rows: [
        { label: 'Highlighted verses', count: c.highlights },
        { label: 'Chapter notes', count: c.notes },
      ].filter((r) => r.count > 0),
      hasSettings: false,
      createdAt: '',
      appVersion: '',
      notes,
    };
  }
  const { file, skipped } = decodeBackupObject(root);
  const notes: string[] = [];
  const bad = Object.entries(skipped).reduce((n, [, v]) => n + (v ?? 0), 0);
  if (bad) notes.push(`${bad} damaged item${bad === 1 ? '' : 's'} in the file will be skipped.`);
  return { kind: 'word', file, skipped, rows: previewRows(file), hasSettings: Object.keys(file.data.settings).length > 0, createdAt: file.createdAt, appVersion: file.appVersion, notes };
}
