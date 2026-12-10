/**
 * Import of the backup written by the legacy WordWideWeb web app (Android `WebBackup`): highlights and chapter notes only.
 *
 *   data.highlights: {"John 3.md.json": {"v-16": "hl-yellow", "v-16-w-3": "hl-red"}}
 *       verse entries become highlights (consecutive verses of one colour become one range); word-level entries (`-w-`) have no
 *       equivalent and are skipped.
 *   data.notes: {"John 3": "text"}  ->  chapter notes tagged `imported`, with a stable id (a name-based UUID, the same Android
 *       derives) so importing the same file twice, or on both platforms, does not duplicate.
 * Settings, history, plans and statistics use different shapes and are not imported. The import is always a merge.
 */
import { HIGHLIGHT_COLORS, type HighlightColorId } from '../../data/schema';
import { parseReference, verseId, type BibleRef } from '../bible';
import type { CollectionDocs } from './build';
import type { RestorePlan, TypeCount, WriteOp } from './plan';

export interface LegacyHighlight {
  verse: number;
  color: HighlightColorId;
}
export interface LegacyNote {
  id: string;
  book: number;
  chapter: number;
  text: string;
}
export interface LegacyParsed {
  highlights: LegacyHighlight[];
  notes: LegacyNote[];
  skippedWordHighlights: number;
  /** Chapter labels that could not be resolved to a book and chapter. */
  unresolved: number;
}

const isObj = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);
const VERSE_KEY = /^v-(\d{1,3})$/;

/** `hl-yellow` -> yellow; anything unknown is yellow (Android `mapColor`). */
export function mapLegacyColor(webClass: string): HighlightColorId {
  const id = webClass.replace(/^hl-/, '').toLowerCase();
  return (HIGHLIGHT_COLORS as readonly string[]).includes(id) ? (id as HighlightColorId) : 'yellow';
}

/** A whole-chapter reference ("John 3"), or undefined. */
function chapterRef(label: string): BibleRef | undefined {
  const ref = parseReference(label.trim());
  return ref && ref.verseStart === undefined && ref.endChapter === undefined ? ref : undefined;
}

export function parseLegacyWebBackup(root: Record<string, unknown>): LegacyParsed {
  const data = isObj(root.data) ? root.data : {};
  const highlights: LegacyHighlight[] = [];
  const notes: LegacyNote[] = [];
  let skipped = 0;
  let unresolved = 0;

  if (isObj(data.highlights)) {
    for (const [key, value] of Object.entries(data.highlights)) {
      const label = key.replace(/\.json$/, '').replace(/\.md$/, '');
      const ref = chapterRef(label);
      if (!ref || !isObj(value)) {
        unresolved++;
        continue;
      }
      for (const [id, v] of Object.entries(value)) {
        if (typeof v !== 'string') continue;
        const m = VERSE_KEY.exec(id);
        if (!m) {
          if (id.includes('-w-')) skipped++;
          continue;
        }
        highlights.push({ verse: verseId(ref.book, ref.chapter, Number(m[1])), color: mapLegacyColor(v) });
      }
    }
  }
  if (isObj(data.notes)) {
    for (const [key, value] of Object.entries(data.notes)) {
      const body = typeof value === 'string' ? value.trim() : '';
      if (!body) continue;
      const ref = chapterRef(key);
      if (!ref) {
        unresolved++;
        continue;
      }
      notes.push({ id: legacyNoteId(key), book: ref.book, chapter: ref.chapter, text: body });
    }
  }
  return { highlights, notes, skippedWordHighlights: skipped, unresolved };
}

/** Consecutive verses of one colour become one `[start, end]` range (Android `importWeb`). */
export function legacyRanges(highlights: LegacyHighlight[]): { start: number; end: number; color: HighlightColorId }[] {
  const sorted = [...highlights].sort((a, b) => a.verse - b.verse);
  const out: { start: number; end: number; color: HighlightColorId }[] = [];
  let i = 0;
  while (i < sorted.length) {
    let j = i;
    const first = sorted[i]!;
    while (j + 1 < sorted.length && sorted[j + 1]!.color === first.color && sorted[j + 1]!.verse === sorted[j]!.verse + 1) j++;
    out.push({ start: first.verse, end: sorted[j]!.verse, color: first.color });
    i = j + 1;
  }
  return out;
}

/** Counts shown in the preview: highlighted verses and chapter notes. */
export function legacyCounts(p: LegacyParsed): { highlights: number; notes: number } {
  return { highlights: p.highlights.length, notes: p.notes.length };
}

/**
 * The writes of a legacy import: highlights are painted over the present ones (same rule as a backup restore), chapter notes are
 * added unless a note with that id exists (even a deleted one: the user already dealt with it).
 */
export function planLegacyImport(parsed: LegacyParsed, docs: CollectionDocs, newId: () => string = () => crypto.randomUUID()): RestorePlan {
  const ops: WriteOp[] = [];
  const ch: TypeCount = { label: 'highlighted verses', incoming: parsed.highlights.length, written: 0, skipped: 0, removed: 0 };
  const cn: TypeCount = { label: 'chapter notes', incoming: parsed.notes.length, written: 0, skipped: 0, removed: 0 };

  type Span = { id: string; start: number; end: number; color: string };
  let list: Span[] = docs.highlights.filter((h) => !h.deleted).map((h) => ({ id: h.id, start: h.verseStart, end: h.verseEnd, color: h.color }));
  const before = list;
  for (const r of legacyRanges(parsed.highlights)) {
    if (list.some((h) => h.start === r.start && h.end === r.end && h.color === r.color)) continue;
    const next: Span[] = [];
    for (const h of list) {
      if (h.end < r.start || h.start > r.end) {
        next.push(h);
        continue;
      }
      if (h.start < r.start) next.push({ ...h, end: r.start - 1 });
      if (h.end > r.end) next.push({ ...h, id: newId(), start: r.end + 1 });
    }
    next.push({ id: newId(), start: r.start, end: r.end, color: r.color });
    list = next;
  }
  const beforeById = new Map(before.map((s) => [s.id, s]));
  const afterIds = new Set(list.map((s) => s.id));
  for (const s of list) {
    const b = beforeById.get(s.id);
    if (b && b.start === s.start && b.end === s.end && b.color === s.color) continue;
    ops.push({ op: 'put', name: 'highlights', id: s.id, data: { verseStart: s.start, verseEnd: s.end, color: s.color } });
    ch.written++;
  }
  for (const s of before) {
    if (!afterIds.has(s.id)) {
      ops.push({ op: 'remove', name: 'highlights', id: s.id });
      ch.removed++;
    }
  }

  const have = new Set(docs.notes.map((n) => n.id));
  for (const n of parsed.notes) {
    if (have.has(n.id)) {
      cn.skipped++;
      continue;
    }
    const anchor = verseId(n.book, n.chapter, 0);
    ops.push({ op: 'put', name: 'notes', id: n.id, data: { kind: 'chapter', title: '', bodyMd: n.text.slice(0, 200000), tags: ['imported'], anchorStart: anchor, anchorEnd: anchor } });
    cn.written++;
  }
  const warnings: string[] = [];
  if (parsed.skippedWordHighlights) warnings.push(`${parsed.skippedWordHighlights} word-level highlights were skipped (Word highlights whole verses).`);
  if (parsed.unresolved) warnings.push(`${parsed.unresolved} chapter label${parsed.unresolved === 1 ? '' : 's'} could not be matched to a Bible chapter and were skipped.`);
  return { ops, counts: [ch, cn].filter((c) => c.incoming > 0), warnings };
}

// ---- name-based UUID (java.util.UUID.nameUUIDFromBytes) ------------------------------------------------------------------

function md5(bytes: Uint8Array): Uint8Array {
  const K = new Uint32Array(64);
  for (let i = 0; i < 64; i++) K[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 2 ** 32) >>> 0;
  const S = [7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21];
  const len = bytes.length;
  const padded = new Uint8Array(((len + 8) >> 6 << 6) + 64);
  padded.set(bytes);
  padded[len] = 0x80;
  const view = new DataView(padded.buffer);
  view.setUint32(padded.length - 8, (len * 8) >>> 0, true);
  view.setUint32(padded.length - 4, Math.floor((len * 8) / 2 ** 32), true);
  let a0 = 0x67452301, b0 = 0xefcdab89, c0 = 0x98badcfe, d0 = 0x10325476;
  const M = new Uint32Array(16);
  for (let off = 0; off < padded.length; off += 64) {
    for (let i = 0; i < 16; i++) M[i] = view.getUint32(off + i * 4, true);
    let A = a0, B = b0, C = c0, D = d0;
    for (let i = 0; i < 64; i++) {
      let F: number, g: number;
      if (i < 16) { F = (B & C) | (~B & D); g = i; }
      else if (i < 32) { F = (D & B) | (~D & C); g = (5 * i + 1) % 16; }
      else if (i < 48) { F = B ^ C ^ D; g = (3 * i + 5) % 16; }
      else { F = C ^ (B | ~D); g = (7 * i) % 16; }
      F = (F + A + K[i]! + M[g]!) >>> 0;
      A = D; D = C; C = B;
      const s = S[(i >> 4) * 4 + (i & 3)]!;
      B = (B + ((F << s) | (F >>> (32 - s)))) >>> 0;
    }
    a0 = (a0 + A) >>> 0; b0 = (b0 + B) >>> 0; c0 = (c0 + C) >>> 0; d0 = (d0 + D) >>> 0;
  }
  const out = new Uint8Array(16);
  const ov = new DataView(out.buffer);
  ov.setUint32(0, a0, true); ov.setUint32(4, b0, true); ov.setUint32(8, c0, true); ov.setUint32(12, d0, true);
  return out;
}

/** `UUID.nameUUIDFromBytes(bytes)`: a version 3 UUID from the MD5 of `bytes`. */
export function nameUuid(text: string): string {
  const h = md5(new TextEncoder().encode(text));
  h[6] = (h[6]! & 0x0f) | 0x30;
  h[8] = (h[8]! & 0x3f) | 0x80;
  const hex = [...h].map((b) => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

/** The id Android gives the chapter note imported for web-backup key `key` ("John 3"). */
export const legacyNoteId = (key: string) => nameUuid(`wordwideweb:${key}`);
