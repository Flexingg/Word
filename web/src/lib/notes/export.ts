/** Pure Note to Markdown conversion for the vault `.zip` export: frontmatter, quote block, wikilinks, file names. */
import { books, decodeVerseId } from '../bible';
import * as RefText from './refText';
import type { NoteKind } from '../../data/schema';

export const ROOT = 'Word';
export const MAX_QUOTE_VERSES = 40;
/** Generator marker written to aggregate files, as on Android. */
export const MARKER = 'generator: Word';

export interface ExportNote {
  id: string;
  kind: NoteKind;
  title: string;
  body: string;
  anchorStart?: number;
  anchorEnd?: number;
  tags: string[];
  /** epoch ms */
  created: number;
  updated: number;
  day?: string;
  planId?: string;
  planDay?: number;
}

export interface ExportHighlight {
  start: number;
  end: number;
  colorId: string;
}

export interface ExportBookmark {
  verseId: number;
  label: string;
}

export interface ExportContext {
  bookName(book: number): string;
  /** Verses with ids in start..end (inclusive, canonical order), at most `limit`. */
  verses(start: number, end: number, limit: number): [number, string][];
}

export const defaultContext = (verses: ExportContext['verses']): ExportContext => ({ bookName: (b) => books.name(b), verses });

const iso = (ms: number) => new Date(ms).toISOString();
const year = (ms: number) => new Date(ms).getUTCFullYear();

/** File-name safe slug: accents stripped, lower case, runs of anything else collapsed to `-`. */
export function slugify(input: string, maxLength = 60, fallback = 'note'): string {
  const ascii = input.normalize('NFKD').replace(/\p{M}+/gu, '');
  let s = ascii.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '');
  if (s.length > maxLength) {
    const cut = s.lastIndexOf('-', maxLength);
    s = (cut >= maxLength / 2 ? s.slice(0, cut) : s.slice(0, maxLength)).replace(/^-+|-+$/g, '');
  }
  return s || fallback;
}

/** First 8 hex characters of a uuid (dashes removed). */
export function shortId(id: string): string {
  const hex = id.replace(/[^a-zA-Z0-9]/g, '').toLowerCase();
  return hex.slice(0, 8) || '00000000';
}

/** Replaces characters that are illegal in file names on common file systems; keeps spaces. */
export function safeFileName(name: string): string {
  const s = name.replace(/[\\/:*?"<>|\u0000-\u001f]/g, '-').trim().replace(/^\.+|\.+$/g, '');
  return s || 'untitled';
}

/** Always-quoted YAML scalar (double quotes, with \\ \" and control characters escaped). */
export function yaml(s: string): string {
  let out = '"';
  for (const ch of s) {
    if (ch === '\\') out += '\\\\';
    else if (ch === '"') out += '\\"';
    else if (ch === '\n') out += '\\n';
    else if (ch === '\r') out += '\\r';
    else if (ch === '\t') out += '\\t';
    else if (ch < ' ') out += `\\u${ch.charCodeAt(0).toString(16).padStart(4, '0')}`;
    else out += ch;
  }
  return `${out}"`;
}

const tagValue = (t: string) => (/^[\p{L}\p{N}_/-]+$/u.test(t) ? t : yaml(t));

function yamlList(key: string, items: string[]): string {
  return items.length === 0 ? `${key}: []\n` : `${key}:\n${items.map((i) => `  - ${i}\n`).join('')}`;
}

const hasAnchor = (n: ExportNote) => n.kind !== 'free' && n.anchorStart !== undefined;

export function refLabel(n: ExportNote, ctx: ExportContext): string | undefined {
  return hasAnchor(n) ? RefText.label(n.anchorStart!, n.anchorEnd, ctx.bookName) : undefined;
}

export function displayTitle(n: ExportNote, ctx: ExportContext): string {
  return n.title.trim() || refLabel(n, ctx) || 'Untitled note';
}

/** `Notes/{yyyy}/{slug-of-title-or-ref}--{shortid}.md`, relative to the Word folder. */
export function relativePath(n: ExportNote, ctx: ExportContext): string {
  const base = n.title.trim() || refLabel(n, ctx) || 'untitled';
  return `Notes/${year(n.created)}/${slugify(base, 60, 'untitled')}--${shortId(n.id)}.md`;
}

export function render(n: ExportNote, ctx: ExportContext): string {
  const title = displayTitle(n, ctx);
  const ref = refLabel(n, ctx);
  let sb = '---\n';
  sb += `id: ${yaml(n.id)}\n`;
  sb += `kind: ${n.kind}\n`;
  sb += `title: ${yaml(title)}\n`;
  sb += `created: ${iso(n.created)}\n`;
  sb += `updated: ${iso(n.updated)}\n`;
  if (n.day) sb += `date: ${n.day}\n`;
  if (n.planId) sb += `plan: ${yaml(n.planId)}\n`;
  if (n.planDay !== undefined) sb += `plan_day: ${n.planDay}\n`;
  sb += yamlList('tags', n.tags.map(tagValue));
  sb += yamlList('refs', ref ? [yaml(ref)] : []);
  sb += `---\n\n# ${title.replace(/\n/g, ' ')}\n\n`;
  if (hasAnchor(n)) {
    const start = n.anchorStart!;
    sb += `> ${RefText.wikilink(start, n.anchorEnd, ctx.bookName)}\n`;
    if (decodeVerseId(start).verse !== 0) {
      const verses = ctx.verses(start, n.anchorEnd ?? start, MAX_QUOTE_VERSES + 1);
      const text = RefText.quoteText(verses.slice(0, MAX_QUOTE_VERSES), verses.length > MAX_QUOTE_VERSES);
      if (text) {
        sb += '>\n';
        for (const l of text.split('\n')) sb += `> ${l}\n`;
      }
    }
    sb += '\n';
  }
  const body = n.body.replace(/\r\n/g, '\n').replace(/^\n+|\n+$/g, '');
  if (body) sb += `${body}\n`;
  return sb;
}

export function highlightPath(book: number, ctx: ExportContext): string {
  return `Highlights/${String(book).padStart(2, '0')} ${safeFileName(ctx.bookName(book))}.md`;
}

const colorLabel = (id: string) => id.charAt(0).toUpperCase() + id.slice(1);

export function highlightsFile(book: number, list: ExportHighlight[], ctx: ExportContext): string {
  const name = ctx.bookName(book);
  let sb = `---\n${MARKER}\ntype: highlights\nbook: ${yaml(name)}\n---\n\n# ${name} — Highlights\n`;
  const sorted = [...list].sort((a, b) => a.start - b.start);
  const byChapter = new Map<number, ExportHighlight[]>();
  for (const h of sorted) {
    const ch = decodeVerseId(h.start).chapter;
    byChapter.set(ch, [...(byChapter.get(ch) ?? []), h]);
  }
  for (const [chapter, rows] of byChapter) {
    sb += `\n## ${name} ${chapter}\n\n`;
    for (const h of rows) {
      const verses = ctx.verses(h.start, h.end, MAX_QUOTE_VERSES + 1);
      const text = RefText.quoteText(verses.slice(0, MAX_QUOTE_VERSES), verses.length > MAX_QUOTE_VERSES);
      sb += `- **${colorLabel(h.colorId)}** — ${RefText.wikilink(h.start, h.end, ctx.bookName)}`;
      if (text) sb += `: ${text.replace(/\n/g, ' ')}`;
      sb += '\n';
    }
  }
  return sb;
}

export function bookmarksFile(list: ExportBookmark[], ctx: ExportContext): string {
  let sb = `---\n${MARKER}\ntype: bookmarks\n---\n\n# Bookmarks\n\n`;
  for (const b of [...list].sort((x, y) => x.verseId - y.verseId)) {
    const text = ctx.verses(b.verseId, b.verseId, 1)[0]?.[1]?.trim() ?? '';
    sb += `- ${RefText.single(b.verseId, ctx.bookName)}`;
    if (b.label.trim()) sb += ` — **${b.label.trim().replace(/\n/g, ' ')}**`;
    if (text) sb += `: ${text}`;
    sb += '\n';
  }
  return sb;
}

export function readme(): string {
  return `---
${MARKER}
type: readme
---

# Word export

This folder is written by the Word Bible app. It is a one-way export: Word writes these files,
and edits you make here are not read back (and may be overwritten the next time you export).
Copy a note out of \`Notes/\` if you want to keep a hand-edited version.

## Layout

- \`Notes/{year}/{title-slug}--{shortid}.md\` - one file per note (verse, chapter, free, day and plan notes).
  Each has YAML frontmatter: \`id\`, \`kind\` (verse, chapter, free, day, plan), \`title\`, \`created\` and \`updated\`
  (ISO-8601, UTC), \`tags\` and \`refs\` (human readable references such as "John 11:35 or Genesis 1-9").
  Daily notes add \`date\`; plan notes add \`date\`, \`plan\` (the plan id) and \`plan_day\`.
  Anchored notes start with a quote block holding the verse text and a wikilink.
- \`Highlights/{NN Book}.md\` - one file per book, grouped by chapter, with the verse text and colour name.
- \`Bookmarks.md\` - all bookmarked verses.

## Links

Verses are linked Obsidian-style: \`[[John 11#35]]\` for a verse, \`[[John 11#35]]–[[John 11#37]]\` for a range
and \`[[John 11]]\` for a chapter. These resolve against chapter files named \`John 11.md\` that use
\`###### 35\` verse headings (the WordWideWeb vault layout).
`;
}

/** All files of the export, path (relative to `Word/`) to content. Notes with identical paths get their short id extended. */
export function buildVault(
  notes: ExportNote[],
  highlights: ExportHighlight[],
  bookmarks: ExportBookmark[],
  ctx: ExportContext,
): Map<string, string> {
  const files = new Map<string, string>();
  files.set('README.md', readme());
  for (const n of notes) {
    let path = relativePath(n, ctx);
    for (let i = 1; files.has(path); i++) path = path.replace(/\.md$/, `-${i}.md`);
    files.set(path, render(n, ctx));
  }
  const byBook = new Map<number, ExportHighlight[]>();
  for (const h of highlights) {
    const b = decodeVerseId(h.start).book;
    byBook.set(b, [...(byBook.get(b) ?? []), h]);
  }
  for (const b of [...byBook.keys()].sort((x, y) => x - y)) files.set(highlightPath(b, ctx), highlightsFile(b, byBook.get(b)!, ctx));
  if (bookmarks.length > 0) files.set('Bookmarks.md', bookmarksFile(bookmarks, ctx));
  return files;
}
