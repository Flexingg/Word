/**
 * Wiki syntax of notes (port of Android `WikiSyntax`; Obsidian / Logseq compatible): `[[Target]]`, `[[Target|alias]]`,
 * `[[Target#heading]]` and inline `#tags` (nested `#theme/grace`).
 *
 * A `[[...]]` whose whole target parses as a Bible reference (`[[John 3:16]]`, `[[Romans 8:28-30]]`, and the
 * `[[John 11#35]]` form `RefText` writes) is a verse link; anything else is a note / topic link whose target is the text
 * before the first `#` (the rest is a heading). Nothing here is matched inside code spans, fenced code, Markdown links or
 * bare URLs; `#tag` also never matches on a heading line (`# Title`), inside a word (`a#b`, `John 3#16`) or when it is all
 * digits (`#2024`).
 *
 * Pure functions: every one takes text and returns offsets (UTF-16, as Kotlin) into that text.
 */
import { parseReference, parseWikilink, verseId, type BibleRef } from '../bible';
import type { EditState } from './edit';

/** The two methods of the reference parser the wiki needs (`null` = everything is a note link). */
export interface RefParser {
  parse(input: string): BibleRef | undefined;
  parseWikilink(target: string): BibleRef | undefined;
}
/** The app's reference parser (the built-in book table). */
export const appParser: RefParser = { parse: (s) => parseReference(s), parseWikilink: (s) => parseWikilink(s) };

/** Parsed `[[book:<id>/<section>[:<start>[-<end>]]]]` target inside a wikilink. */
export interface BookWikiRef {
  bookId: string;
  section: number;
  start: number;
  end: number;
}

/** `[[...]]` at raw offsets [start, end). `page` is the note / topic name (or the whole target for a verse / book link). */
export interface Link {
  start: number;
  end: number;
  /** The text between the brackets minus the alias, trimmed: `Page#heading`, `John 3:16`, or `book:id/0:3`. */
  target: string;
  page: string;
  heading: string | undefined;
  alias: string | undefined;
  ref: BibleRef | undefined;
  bookRef: BookWikiRef | undefined;
}
export const isVerse = (l: Link): boolean => l.ref !== undefined;
export const isBook = (l: Link): boolean => l.bookRef !== undefined;
export const linkLabel = (l: Link): string => l.alias ?? l.target;

/** `#name` at raw offsets [start, end) (start is the `#`); `name` excludes the `#`. */
export interface Tag {
  start: number;
  end: number;
  name: string;
}

export interface Scan {
  links: Link[];
  tags: Tag[];
}

type Range = [number, number]; // inclusive, like Kotlin's IntRange

const LINK = /\[\[([^\]|\n]+)(?:\|([^\]\n]+))?]]/g;
const CODE_SPAN = /`[^`\n]+`/g;
const MD_LINK = /\[[^\]\n]*]\([^)\s]*\)/g;
const URL_RE = /(?:https?:\/\/|www\.)\S+/g;
const HEADING = /^(#{1,6})\s+(.*?)\s*#*\s*$/;
const TAG_OPENERS = '([{"\'“‘';

const isLetter = (c: string) => /\p{L}/u.test(c);
export const isTagChar = (c: string): boolean => /[\p{L}\p{Nd}]/u.test(c) || c === '_' || c === '-' || c === '/';

/** Normal form used to compare titles, topics and tags: trimmed, single-spaced, lower case. */
export const key = (s: string): string => s.trim().replace(/\s+/g, ' ').toLowerCase();

const inRanges = (i: number, ranges: readonly Range[]) => ranges.some(([a, b]) => i >= a && i <= b);
const all = (re: RegExp, s: string) => s.matchAll(new RegExp(re.source, 'g'));
const rangesOf = (re: RegExp, s: string): Range[] => [...all(re, s)].map((m): Range => [m.index, m.index + m[0].length - 1]);

function trimEndChars(s: string, chars: string): string {
  let e = s.length;
  while (e > 0 && chars.includes(s[e - 1]!)) e--;
  return s.slice(0, e);
}

/** Calls `block` for every line outside fenced code with its raw offset and whether it is a heading. */
function forEachLine(text: string, block: (line: string, at: number, heading: boolean) => void): void {
  let offset = 0;
  let inFence = false;
  for (const raw of text.split('\n')) {
    const at = offset;
    offset += raw.length + 1;
    const line = raw.replace(/\r+$/, '');
    if (line.trimStart().startsWith('```')) {
      inFence = !inFence;
      continue;
    }
    if (inFence || line.trim() === '') continue;
    block(line, at, HEADING.test(line));
  }
}

export function scan(text: string, parser: RefParser | null = null): Scan {
  const links: Link[] = [];
  const tags: Tag[] = [];
  forEachLine(text, (line, at, heading) => {
    const code = rangesOf(CODE_SPAN, line);
    const lineLinks = linksIn(line, at, parser, code);
    links.push(...lineLinks);
    if (!heading) tagsIn(line, at, masks(line, at, code, lineLinks), tags);
  });
  return { links, tags };
}

function masks(line: string, at: number, code: Range[], links: Link[]): Range[] {
  return [...code, ...links.map((l): Range => [l.start - at, l.end - at - 1]), ...rangesOf(MD_LINK, line), ...rangesOf(URL_RE, line)];
}

export const links = (text: string, parser: RefParser | null = null): Link[] => scan(text, parser).links;

/** Inline tags in the order they appear (repeats included). */
export const tags = (text: string): Tag[] => scan(text).tags;

/** Distinct names (case-insensitive), first spelling kept. */
export function distinctNames(names: Iterable<string>): string[] {
  const seen = new Set<string>();
  return [...names].filter((n) => {
    const k = n.toLowerCase();
    if (seen.has(k)) return false;
    seen.add(k);
    return true;
  });
}

/** Distinct inline tag names of `text` (case-insensitive), first spelling kept. */
export const tagNames = (text: string): string[] => distinctNames(tags(text).map((t) => t.name));

/** Inline tag names in order of appearance, repeats included (vault importer). */
export const inlineTags = (text: string): string[] => tags(text).map((t) => t.name);

/** Tag ranges inside one run of text (a rendered span), where the start of `s` counts as a word boundary. */
export function tagRanges(s: string): Tag[] {
  const out: Tag[] = [];
  const line = s.replace(/\n/g, ' ');
  tagsIn(line, 0, rangesOf(URL_RE, line), out);
  return out;
}

const BOOK_TARGET = /^book:([^/:#]+)\/(0|[1-9]\d*)(?::(\d+)(?:-(\d+))?)?$/;

/** Parses `book:<bookId>/<section>[:<start>[-<end>]]` wikilink targets, or undefined. */
export function parseBookTarget(target: string): BookWikiRef | undefined {
  const m = BOOK_TARGET.exec(target.trim());
  if (!m) return undefined;
  const bookId = m[1]!.trim();
  if (!bookId) return undefined;
  const section = Number(m[2]);
  const start = m[3] !== undefined ? Number(m[3]) : 0;
  const e = m[4] !== undefined ? Number(m[4]) : undefined;
  return { bookId, section, start, end: e !== undefined && e >= start ? e : start };
}

export function formatBookTarget(bookId: string, section: number, start = 0, end = start): string {
  return `book:${bookId}/${section}${start <= 0 ? '' : end > start ? `:${start}-${end}` : `:${start}`}`;
}

/** The reference a wikilink target names, or undefined (a note link). Chapters and verses; a bare book name is no verse. */
export function verseRef(parser: RefParser, target: string): BibleRef | undefined {
  const t = target.trim();
  if (!t || !/\d$/.test(t)) return undefined;
  return parser.parseWikilink(t) ?? parser.parse(t);
}

/** Verse id of a reference's first verse (verse 0 for a whole chapter): the key verse links are grouped under. */
export const verseKey = (ref: BibleRef): number => verseId(ref.book, ref.chapter, ref.verseStart ?? 0);

function linksIn(line: string, at: number, parser: RefParser | null, code: Range[]): Link[] {
  const out: Link[] = [];
  for (const m of all(LINK, line)) {
    if (inRanges(m.index, code)) continue;
    const raw = m[1]!.trim();
    const alias = (m[2] ?? '').trim() || undefined;
    const bookRef = parseBookTarget(raw);
    const ref = !bookRef && parser ? verseRef(parser, raw) : undefined;
    const hash = raw.indexOf('#');
    const page = bookRef || ref || hash < 0 ? raw : raw.slice(0, hash).trim();
    const heading = !bookRef && !ref && hash >= 0 ? raw.slice(hash + 1).trim() || undefined : undefined;
    if (page === '') continue; // `[[#heading]]` points inside the note itself
    out.push({ start: at + m.index, end: at + m.index + m[0].length, target: raw, page, heading, alias, ref, bookRef });
  }
  return out;
}

function tagsIn(line: string, at: number, mask: Range[], out: Tag[]): void {
  let i = 0;
  while (i < line.length) {
    if (line[i] !== '#' || inRanges(i, mask)) {
      i++;
      continue;
    }
    const boundary = i === 0 || /\s/.test(line[i - 1]!) || TAG_OPENERS.includes(line[i - 1]!);
    let j = i + 1;
    while (j < line.length && isTagChar(line[j]!)) j++;
    const name = trimEndChars(line.slice(i + 1, j), '-/');
    const ok = boundary && [...name].some(isLetter) && !name.split('/').some((p) => p === '');
    if (ok) out.push({ start: at + i, end: at + i + 1 + name.length, name });
    i = Math.max(j, i + 1);
  }
}

// ----- editor helpers ---------------------------------------------------------------------------------------------

/** An unfinished `[[query` before the cursor. `start` is the `[[`; `end` also swallows `]]` already after the cursor. */
export interface OpenLink {
  start: number;
  end: number;
  query: string;
}

export function openLinkAt(text: string, cursor: number): OpenLink | undefined {
  if (cursor < 0 || cursor > text.length) return undefined;
  const lineStart = text.lastIndexOf('\n', cursor - 1) + 1;
  const before = text.slice(lineStart, cursor);
  const open = before.lastIndexOf('[[');
  if (open < 0) return undefined;
  const query = before.slice(open + 2);
  if (/[\][|]/.test(query)) return undefined;
  const end = text.startsWith(']]', cursor) ? cursor + 2 : cursor;
  return { start: lineStart + open, end, query };
}

/** An unfinished `#query` before the cursor (`start` is the `#`). Not on heading lines or inside code spans. */
export interface OpenTag {
  start: number;
  query: string;
}

export function openTagAt(text: string, cursor: number): OpenTag | undefined {
  if (cursor < 0 || cursor > text.length) return undefined;
  const lineStart = text.lastIndexOf('\n', cursor - 1) + 1;
  const before = text.slice(lineStart, cursor);
  const hash = before.lastIndexOf('#');
  if (hash < 0) return undefined;
  const query = before.slice(hash + 1);
  if (![...query].every(isTagChar)) return undefined;
  const boundary = hash > 0 && (/\s/.test(before[hash - 1]!) || TAG_OPENERS.includes(before[hash - 1]!));
  if (!boundary && !(hash === 0 && query.length > 0)) return undefined;
  if ((before.split('`').length - 1) % 2 === 1) return undefined;
  if (HEADING.test(before)) return undefined;
  const lastOpen = before.lastIndexOf('[[');
  if (lastOpen >= 0 && !before.slice(lastOpen).includes(']]')) return undefined;
  return { start: lineStart + hash, query };
}

/** `text` with [start, end) replaced by `replacement` and the cursor right after it. */
export function replace(text: string, start: number, end: number, replacement: string): EditState {
  const pos = start + replacement.length;
  return { text: text.slice(0, start) + replacement + text.slice(end), start: pos, end: pos };
}

// ----- snippets, rewriting and plain mentions ---------------------------------------------------------------------

const LIST_PREFIX = /^\s*(?:[-*+]\s+(?:\[[ xX]]\s+)?|\d{1,4}[.)]\s+|#{1,6}\s+|>\s*)/;
const WIKI_MARKUP = /\[\[(?:[^\]|\n]+\|)?([^\]\n]+)]]/g;

/** The line holding [start, end) with list / heading markers and `[[ ]]` brackets removed, cut around the match. */
export function snippet(text: string, start: number, end: number, radius = 70): string {
  const s = Math.min(Math.max(start, 0), text.length);
  const lineStart = text.lastIndexOf('\n', s - 1) + 1;
  const nl = text.indexOf('\n', s);
  const lineEnd = nl < 0 ? text.length : nl;
  const line = text.slice(lineStart, lineEnd).replace(/\r+$/, '');
  const prefix = LIST_PREFIX.exec(line)?.[0].length ?? 0;
  const from = Math.max(prefix, s - lineStart - radius);
  const to = Math.min(line.length, Math.max(end - lineStart, from) + radius);
  const clean = line.slice(from, to).replace(WIKI_MARKUP, (_, g: string) => g).trim();
  return (from > prefix ? '…' : '') + clean + (to < line.length ? '…' : '');
}

export interface Rewrite {
  text: string;
  count: number;
}

/** Rewrites every note link to `oldTitle` (case-insensitive) to point at `newTitle`; headings and aliases stay. */
export function renameLinks(text: string, oldTitle: string, newTitle: string, parser: RefParser | null = null): Rewrite {
  const old = key(oldTitle);
  const hits = links(text, parser).filter((l) => !isVerse(l) && !isBook(l) && key(l.page) === old);
  if (hits.length === 0) return { text, count: 0 };
  let out = text;
  for (const l of [...hits].reverse()) {
    const target = newTitle.trim() + (l.heading !== undefined ? `#${l.heading}` : '');
    out = `${out.slice(0, l.start)}[[${target}${l.alias !== undefined ? `|${l.alias}` : ''}]]${out.slice(l.end)}`;
  }
  return { text: out, count: hits.length };
}

/** A plain-text occurrence of a title: raw offsets [start, end). */
export interface PlainMention {
  start: number;
  end: number;
}

/**
 * The first place `title` appears as ordinary words (whole words, any case) outside links, tags, code and URLs, or
 * undefined. Titles under 3 characters are never matched.
 */
export function findPlainMention(text: string, title: string, parser: RefParser | null = null): PlainMention | undefined {
  const needle = title.trim();
  if (needle.length < 3) return undefined;
  const lowNeedle = needle.toLowerCase();
  let found: PlainMention | undefined;
  forEachLine(text, (line, at) => {
    if (found) return;
    const low = line.toLowerCase();
    // A few characters change length when lower-cased; then compare case-sensitively rather than mis-align offsets.
    const hay = low.length === line.length && lowNeedle.length === needle.length ? low : line;
    const n = hay === low ? lowNeedle : needle;
    if (!hay.includes(n)) return;
    const code = rangesOf(CODE_SPAN, line);
    const mask = masks(line, at, code, linksIn(line, at, parser, code));
    let from = 0;
    for (;;) {
      const i = hay.indexOf(n, from);
      if (i < 0) break;
      from = i + 1;
      const end = i + n.length;
      const wordBefore = i > 0 && (/[\p{L}\p{Nd}]/u.test(line[i - 1]!) || line[i - 1] === '#' || line[i - 1] === '[');
      const wordAfter = end < line.length && (/[\p{L}\p{Nd}]/u.test(line[end]!) || line[end] === ']');
      if (wordBefore || wordAfter || inRanges(i, mask) || inRanges(end - 1, mask)) continue;
      found = { start: at + i, end: at + end };
      return;
    }
  });
  return found;
}

/** Wraps the plain mention `m` of `title` in `text` as a link: `[[Title]]`, or `[[Title|as written]]`. */
export function linkMention(text: string, m: PlainMention, title: string): string {
  const written = text.slice(m.start, m.end);
  const link = written === title.trim() ? `[[${written}]]` : `[[${title.trim()}|${written}]]`;
  return text.slice(0, m.start) + link + text.slice(m.end);
}

// ----- headings (web addition: `[[Note#Heading]]` autocomplete and anchors) --------------------------------------------

/** Heading texts of a note body, outside fenced code, in order. */
export function headingsOf(body: string): string[] {
  const out: string[] = [];
  let inFence = false;
  for (const raw of body.split('\n')) {
    const line = raw.replace(/\r+$/, '');
    if (line.trimStart().startsWith('```')) {
      inFence = !inFence;
      continue;
    }
    if (inFence) continue;
    const m = HEADING.exec(line);
    if (m && m[2]!.trim()) out.push(m[2]!.trim());
  }
  return out;
}

/** The id a heading gets in the rendered note, and what `[[Note#Heading]]` scrolls to: `key()` with spaces as dashes. */
export const headingSlug = (heading: string): string => key(heading).replace(/[^\p{L}\p{Nd}_ -]/gu, '').replace(/ /g, '-');
