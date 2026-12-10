/** Pure Note to Markdown conversion for the vault `.zip` export: frontmatter, quote block, wikilinks, file names. */
import { books, decodeVerseId } from '../bible';
import * as RefText from './refText';
import { sha256 } from '../vault/sha256';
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
  bookId?: string;
  bookTitle?: string;
  bookSection?: number;
  bookStart?: number;
  bookEnd?: number;
  bookQuote?: string;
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

/** Like Java `Instant.toString()` (what Android writes): no fraction for whole seconds, else three digits. */
const iso = (ms: number) => new Date(ms).toISOString().replace('.000Z', 'Z');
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
const hasBookAnchor = (n: ExportNote) => n.kind === 'book' && !!n.bookId?.trim();

/** Android `BookAnchor.formatLabel()` (the section title is not exported, so "Section N"). */
function bookLabel(n: ExportNote): string {
  const base = n.bookTitle?.trim() ? n.bookTitle : n.bookId!;
  const sec = `Section ${(n.bookSection ?? 0) + 1}`;
  const start = n.bookStart ?? 0;
  const end = n.bookEnd ?? start;
  if (start <= 0) return `${base} · ${sec}`;
  return end > start ? `${base} · ${sec} ¶${start}–${end}` : `${base} · ${sec} ¶${start}`;
}

/** `book:<id>/<section>[:<start>[-<end>]]`, the wikilink target of a book note. */
export function formatBookTarget(bookId: string, section: number, start = 0, end = start): string {
  return `book:${bookId}/${section}${start <= 0 ? '' : end > start ? `:${start}-${end}` : `:${start}`}`;
}

export function refLabel(n: ExportNote, ctx: ExportContext): string | undefined {
  if (hasBookAnchor(n)) return bookLabel(n);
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
  if (n.bookId !== undefined) sb += `book_id: ${yaml(n.bookId)}\n`;
  if (n.bookTitle) sb += `book_title: ${yaml(n.bookTitle)}\n`;
  if (n.bookSection !== undefined) sb += `book_section: ${n.bookSection}\n`;
  if (n.bookStart !== undefined) sb += `book_start: ${n.bookStart}\n`;
  if (n.bookEnd !== undefined) sb += `book_end: ${n.bookEnd}\n`;
  if (n.bookQuote) sb += `book_quote: ${yaml(n.bookQuote)}\n`;
  sb += yamlList('tags', n.tags.map(tagValue));
  sb += yamlList('refs', ref ? [yaml(ref)] : []);
  sb += `---\n\n# ${title.replace(/\n/g, ' ')}\n\n`;
  if (hasBookAnchor(n)) {
    const sec = n.bookSection ?? 0;
    const start = n.bookStart ?? 0;
    sb += `> [[${formatBookTarget(n.bookId!, sec, start, n.bookEnd ?? start)}|${ref}]]\n`;
    const quote = n.bookQuote?.trim() ?? '';
    if (quote) {
      sb += '>\n';
      for (const l of quote.split(/\r\n|\n|\r/)) sb += `> ${l}\n`;
    }
    sb += '\n';
  } else if (hasAnchor(n)) {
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

const ONE_WAY_INTRO = `This folder is written by the Word Bible app. It is a one-way export: Word writes these files,
and edits you make here are not read back (and may be overwritten the next time a note changes).
Copy a note out of \`Notes/\` if you want to keep a hand-edited version.`;

const TWO_WAY_INTRO = `This folder is kept in sync with the Word Bible app in both directions. Edit, add, move or delete
files under \`Notes/\` and Word picks the changes up. If a note changed on both sides, Word keeps its own
version and saves yours next to it as \`{name} (conflict YYYY-MM-DD HHmm).md\`.
\`Highlights/\`, \`Bookmarks.md\` and this file are export only.`;

/** Same text as Android `VaultExporter.readme`. */
export function readme(twoWay = false): string {
  return `---
${MARKER}
type: readme
---

# Word export

${twoWay ? TWO_WAY_INTRO : ONE_WAY_INTRO}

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

Files whose names or frontmatter Word did not write are never modified or deleted.`;
}

/** All files of the export, path (relative to `Word/`) to content. Notes with identical paths get their short id extended. */
export function buildVault(
  notes: ExportNote[],
  highlights: ExportHighlight[],
  bookmarks: ExportBookmark[],
  ctx: ExportContext,
  twoWay = false,
): Map<string, string> {
  const files = new Map<string, string>();
  files.set('README.md', readme(twoWay));
  for (const n of notes) {
    let path = relativePath(n, ctx);
    for (let i = 1; files.has(path); i++) path = path.replace(/\.md$/, `-${i}.md`);
    files.set(path, render(n, ctx));
  }
  for (const [path, content] of aggregateFiles(highlights, bookmarks, ctx)) files.set(path, content);
  return files;
}

/** Highlights per book and Bookmarks.md (no README, no notes), in the order `buildVault` lists them. */
export function aggregateFiles(highlights: ExportHighlight[], bookmarks: ExportBookmark[], ctx: ExportContext): Map<string, string> {
  const files = new Map<string, string>();
  const byBook = new Map<number, ExportHighlight[]>();
  for (const h of highlights) {
    const b = decodeVerseId(h.start).book;
    byBook.set(b, [...(byBook.get(b) ?? []), h]);
  }
  for (const b of [...byBook.keys()].sort((x, y) => x - y)) files.set(highlightPath(b, ctx), highlightsFile(b, byBook.get(b)!, ctx));
  if (bookmarks.length > 0) files.set('Bookmarks.md', bookmarksFile(bookmarks, ctx));
  return files;
}

/** A note rendered to a file: `path` is relative to the `Word/` folder. */
export interface RenderedNote {
  id: string;
  path: string;
  content: string;
  /** SHA-256 of `content`. */
  hash: string;
}

/** What the vault sync wants on disk (Android `ExportSet`): one rendered file per note plus the export-only aggregates. */
export interface ExportSet {
  notes: RenderedNote[];
  /** README.md, Highlights files, Bookmarks.md: path to content. */
  aggregates: Map<string, string>;
}

export function buildExportSet(notes: ExportNote[], highlights: ExportHighlight[], bookmarks: ExportBookmark[], ctx: ExportContext, twoWay = false): ExportSet {
  const rendered = notes.map((n): RenderedNote => {
    const content = render(n, ctx);
    return { id: n.id, path: relativePath(n, ctx), content, hash: sha256(content) };
  });
  const aggregates = new Map<string, string>([['README.md', readme(twoWay)], ...aggregateFiles(highlights, bookmarks, ctx)]);
  return { notes: rendered, aggregates };
}
