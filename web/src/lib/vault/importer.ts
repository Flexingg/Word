/**
 * Port of Android `NoteImporter`: reads note files back into `ImportedNote`s, the inverse of `render()` in
 * lib/notes/export.ts, tolerant of hand-written files (Obsidian, Logseq, a text editor). Understands the small subset of
 * YAML front matter the exporter and Obsidian / Logseq write (scalars, quoted strings, inline `[a, b]` lists, block lists).
 */
import { displayTitle, yaml, type ExportContext, type ExportNote } from '../notes/export';
import { distinctNames, key, tagNames } from './wiki';

const BOM = '﻿';
const KEY_LINE = /^([A-Za-z0-9_][A-Za-z0-9_. -]*?)\s*:(?:\s+(.*)|\s*)$/;
const LIST_ITEM = /^\s*-(?:\s+(.*))?$/;
const HEADING = /^#[ \t]+(.*?)(?:[ \t]+#+)?[ \t]*$/;
const BLOCK_SCALARS = new Set(['|', '>', '|-', '>-', '|+', '>+']);
export const GENERATOR_KEY = 'generator';
const NOTE_KINDS = ['free', 'verse', 'chapter', 'plan', 'day', 'book'] as const;
export type ImportedKind = (typeof NOTE_KINDS)[number];

/** A note file read back from the vault; every field is optional because hand-written files carry little front matter. */
export interface ImportedNote {
  id?: string;
  kind?: ImportedKind;
  /** `title:` key, else the first heading, else undefined (the caller falls back to the file name). */
  title?: string;
  /** Body without the generated heading and verse quote block (line endings normalised, outer newlines trimmed). */
  body: string;
  /** Front matter tags (`tags:` list or inline list, without `#`). Inline `#tags` of the body are not included. */
  tags: string[];
  created?: number;
  updated?: number;
  day?: string;
  planId?: string;
  planDay?: number;
  hasFrontMatter: boolean;
  /** Every front matter key as written (lower-cased) with its raw values. */
  extra: Record<string, string[]>;
  bookId?: string;
  bookTitle?: string;
  bookSection?: number;
  bookStart?: number;
  bookEnd?: number;
  bookQuote?: string;
}

/** True for the aggregate files Word writes itself (highlights, bookmarks, README); they are never notes. */
export const isGenerated = (n: ImportedNote): boolean => GENERATOR_KEY in n.extra;

/** Front matter tags plus inline `#tags` of the body, de-duplicated case-insensitively. */
export const allTags = (n: ImportedNote): string[] => distinctNames([...n.tags, ...tagNames(n.body)]);

export const normalizeBody = (body: string): string => body.replace(/\r\n/g, '\n').replace(/^\n+|\n+$/g, '');

/** Whether this file says the same thing as `note`: same title, body and tags (ids, dates and layout are ignored). */
export function sameContentAs(n: ImportedNote, note: ExportNote, ctx: ExportContext): boolean {
  const shownTitle = displayTitle(note, ctx);
  const titleOk = n.title === undefined || n.title === shownTitle || n.title === note.title.trim();
  const bodyOk = n.body === normalizeBody(note.body);
  const a = new Set(allTags(n).map(key));
  const b = new Set([...note.tags, ...tagNames(note.body)].map(key));
  const tagsOk = a.size === b.size && [...a].every((x) => b.has(x));
  return titleOk && bodyOk && tagsOk;
}

const trimNl = (s: string) => s.replace(/^\n+/, '');
const nonEmpty = (s: string | undefined) => (s === undefined ? undefined : s.trim() || undefined);
const toInt = (s: string | undefined) => (s !== undefined && /^[+-]?\d+$/.test(s.trim()) ? Number.parseInt(s.trim(), 10) : undefined);

export function parse(raw: string): ImportedNote {
  const text = (raw.startsWith(BOM) ? raw.slice(1) : raw).replace(/\r\n/g, '\n');
  const fm = splitFrontMatter(text);
  const meta = fm ? parseFrontMatter(fm.lines) : {};
  let rest = fm ? fm.body : text;

  const fmTitle = nonEmpty(meta['title']?.[0]);
  let title = fmTitle;
  const stripped = trimNl(rest);
  const nl = stripped.indexOf('\n');
  const first = nl < 0 ? stripped : stripped.slice(0, nl);
  const exported = fmTitle !== undefined ? `# ${fmTitle.replace(/\n/g, ' ')}` : undefined;
  const heading = first === exported ? fmTitle : HEADING.exec(first)?.[1];
  // The exporter always writes the title as the first heading; a differing heading belongs to the body.
  if (heading !== undefined && (fmTitle === undefined || heading === fmTitle.replace(/\n/g, ' ') || heading === fmTitle)) {
    if (title === undefined) title = heading === '' ? undefined : heading;
    rest = trimNl(stripped.slice(first.length));
  } else rest = stripped;
  if ((meta['refs'] ?? []).some((r) => r.trim() !== '')) rest = dropQuoteBlock(rest);

  const kindRaw = meta['kind']?.[0]?.trim().toLowerCase();
  const date = meta['date']?.[0]?.trim();
  const out: ImportedNote = {
    body: normalizeBody(rest),
    tags: [...new Set((meta['tags'] ?? []).map((t) => t.trim().replace(/^#+/, '')).filter((t) => t !== ''))],
    hasFrontMatter: fm !== null,
    extra: meta,
  };
  const set = <K extends keyof ImportedNote>(k: K, v: ImportedNote[K] | undefined) => {
    if (v !== undefined) out[k] = v as ImportedNote[K];
  };
  set('id', nonEmpty(meta['id']?.[0]));
  set('kind', NOTE_KINDS.find((k) => k === kindRaw));
  set('title', title);
  set('created', meta['created']?.[0] !== undefined ? parseTime(meta['created'][0]) : undefined);
  set('updated', meta['updated']?.[0] !== undefined ? parseTime(meta['updated'][0]) : undefined);
  set('day', date !== undefined && isIsoDate(date) ? date : undefined);
  set('planId', nonEmpty(meta['plan']?.[0]));
  set('planDay', toInt(meta['plan_day']?.[0]));
  set('bookId', nonEmpty(meta['book_id']?.[0]));
  set('bookTitle', nonEmpty(meta['book_title']?.[0]));
  set('bookSection', toInt(meta['book_section']?.[0]));
  set('bookStart', toInt(meta['book_start']?.[0]));
  set('bookEnd', toInt(meta['book_end']?.[0]));
  const bq = meta['book_quote']?.[0];
  set('bookQuote', bq ? bq : undefined);
  return out;
}

/**
 * Returns `content` with `id: "<id>"` in its front matter: replaces an existing `id` line or adds one as the first key;
 * a file without front matter gets a minimal block in front. Everything else is left byte for byte.
 */
export function withId(content: string, id: string): string {
  const bom = content.startsWith(BOM) ? BOM : '';
  const text = bom ? content.slice(1) : content;
  const nl = text.includes('\r\n') ? '\r\n' : '\n';
  const line = `id: ${yaml(id)}`;
  const open = /^---[ \t]*\r?\n/.exec(text);
  if (!open) return `${bom}---${nl}${line}${nl}---${nl}${nl}${text}`;
  const afterOpen = open[0].length;
  const closeRe = /^(---|\.\.\.)[ \t]*\r?$/gm;
  closeRe.lastIndex = afterOpen;
  const close = closeRe.exec(text);
  const frontEnd = close ? close.index : afterOpen;
  const idRe = /^id[ \t]*:.*$/gm;
  idRe.lastIndex = afterOpen;
  const idLine = idRe.exec(text.slice(0, frontEnd));
  if (idLine) {
    const end = idLine.index + idLine[0].length;
    const cr = idLine[0].endsWith('\r') ? '\r' : '';
    return bom + text.slice(0, idLine.index) + line + cr + text.slice(end);
  }
  return bom + text.slice(0, afterOpen) + line + nl + text.slice(afterOpen);
}

// ----- front matter ----------------------------------------------------------------------------------------------

/** The block between a leading `---` line and the next `---` / `...` line, or null when the file has none. */
function splitFrontMatter(text: string): { lines: string[]; body: string } | null {
  if (!text.startsWith('---')) return null;
  const lines = text.split('\n');
  if (lines[0]!.trimEnd() !== '---') return null;
  let end = -1;
  for (let i = 1; i < lines.length; i++) {
    const l = lines[i]!.trimEnd();
    if (l === '---' || l === '...') {
      end = i;
      break;
    }
  }
  if (end < 0) return null;
  return { lines: lines.slice(1, end), body: lines.slice(end + 1).join('\n') };
}

const isContinuation = (line: string) => line.trim() === '' || /\s/.test(line[0]!) || LIST_ITEM.test(line);

function parseFrontMatter(lines: string[]): Record<string, string[]> {
  const out: Record<string, string[]> = {};
  let i = 0;
  while (i < lines.length) {
    const m = KEY_LINE.exec(lines[i]!.trimEnd());
    i++;
    if (!m) continue;
    const k = m[1]!.trim().toLowerCase();
    const value = (m[2] ?? '').trim();
    const values: string[] = [];
    if (value === '' || BLOCK_SCALARS.has(value)) {
      // a block list ("- a") or an indented block scalar; consume the continuation lines either way
      while (i < lines.length && isContinuation(lines[i]!)) {
        const li = LIST_ITEM.exec(lines[i]!.trimEnd());
        if (li) values.push(scalar(li[1] ?? ''));
        i++;
      }
    } else if (value.startsWith('[') && value.endsWith(']')) values.push(...splitInline(value.slice(1, -1)));
    else if (k === 'tags' && !value.startsWith('"') && !value.startsWith("'")) values.push(...value.split(/[, \t]/).filter((s) => s.trim() !== '')); // `tags: a, b c`
    else values.push(scalar(value));
    out[k] = values;
  }
  return out;
}

/** Splits `a, "b, c", 'd'` on top-level commas and unquotes each item. */
function splitInline(s: string): string[] {
  const items: string[] = [];
  let cur = '';
  let quote = '';
  for (let i = 0; i < s.length; i++) {
    const c = s[i]!;
    if (quote) {
      cur += c;
      if (c === '\\' && quote === '"' && i + 1 < s.length) cur += s[++i]!;
      else if (c === quote) quote = '';
    } else if (c === '"' || c === "'") {
      quote = c;
      cur += c;
    } else if (c === ',') {
      items.push(cur);
      cur = '';
    } else cur += c;
  }
  items.push(cur);
  return items.map((x) => scalar(x.trim())).filter((x) => x !== '');
}

/** Unquotes a YAML scalar: `"..."` with escapes, `'...'` with `''`, else the plain text. */
function scalar(s: string): string {
  const v = s.trim();
  if (v.length >= 2 && v[0] === '"' && v[v.length - 1] === '"') return unescape(v.slice(1, -1));
  if (v.length >= 2 && v[0] === "'" && v[v.length - 1] === "'") return v.slice(1, -1).replace(/''/g, "'");
  return v;
}

function unescape(s: string): string {
  let sb = '';
  let i = 0;
  while (i < s.length) {
    const c = s[i]!;
    if (c !== '\\' || i + 1 >= s.length) {
      sb += c;
      i++;
      continue;
    }
    const n = s[i + 1]!;
    if (n === 'n') sb += '\n';
    else if (n === 'r') sb += '\r';
    else if (n === 't') sb += '\t';
    else if (n === 'u') {
      const hex = s.slice(i + 2, Math.min(i + 6, s.length));
      if (/^[0-9a-fA-F]{4}$/.test(hex)) {
        sb += String.fromCharCode(Number.parseInt(hex, 16));
        i += 6;
        continue;
      }
      sb += '\\u';
    } else sb += n; // \\ \" \/ and unknown escapes
    i += 2;
  }
  return sb;
}

const pad = (n: number, w = 2) => String(n).padStart(w, '0');
function isIsoDate(v: string): boolean {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(v);
  if (!m) return false;
  const [y, mo, d] = [Number(m[1]), Number(m[2]), Number(m[3])];
  const dt = new Date(Date.UTC(y, mo - 1, d));
  return dt.getUTCFullYear() === y && dt.getUTCMonth() === mo - 1 && dt.getUTCDate() === d && `${pad(y, 4)}-${pad(mo)}-${pad(d)}` === v;
}

/** ISO instant with offset, local date-time (read as UTC, `T` or space), or a plain date (start of day UTC). */
function parseTime(s: string): number | undefined {
  const v = s.trim();
  let m = /^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?(Z|[+-]\d{2}:?\d{2})?$/i.exec(v);
  if (m) {
    const [y, mo, d, h, mi] = [Number(m[1]), Number(m[2]), Number(m[3]), Number(m[4]), Number(m[5])];
    const sec = m[6] ? Number(m[6]) : 0;
    if (mo < 1 || mo > 12 || d < 1 || d > 31 || h > 23 || mi > 59 || sec > 59) return undefined;
    // Java's Instant.parse needs a zone, LocalDateTime.parse needs a `T`; accept both leniently, like the Android fallback chain.
    const ms = m[7] ? Number(`0.${m[7]}`) * 1000 : 0;
    let t = Date.UTC(y, mo - 1, d, h, mi, sec) + Math.floor(ms);
    const z = m[8];
    if (z && z.toUpperCase() !== 'Z') {
      const sign = z[0] === '-' ? -1 : 1;
      const digits = z.slice(1).replace(':', '');
      t -= sign * (Number(digits.slice(0, 2)) * 60 + Number(digits.slice(2))) * 60_000;
    }
    return Number.isNaN(t) ? undefined : t;
  }
  m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(v);
  if (m && isIsoDate(v)) return Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  return undefined;
}

// ----- body ------------------------------------------------------------------------------------------------------

/**
 * Drops the verse quote block the exporter writes under the heading: a first line `> [[...]]` and the `>` lines after it,
 * plus the blank lines that follow. Anything else (a body that starts with `>`) is left alone.
 */
function dropQuoteBlock(text: string): string {
  if (!text.startsWith('> [[')) return text;
  const lines = text.split('\n');
  let i = 0;
  while (i < lines.length && lines[i]!.startsWith('>')) i++;
  return trimNl(lines.slice(i).join('\n'));
}
