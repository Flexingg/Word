import { MK, MarkupBuilder } from '../books/markup';
import {
  ImportException,
  extensionOf,
  meta,
  utf8,
  utf8Bytes,
  type ImportSource,
  type ModuleImporter,
  type ModuleSink,
  type Progress,
} from './types';

/**
 * A Markdown or plain text document as a book: every heading (`#` to `######`) starts a section, and the headings
 * make the table of contents. Supported inline: `**bold**`, `*italic*` / `_italic_`, links (shown as their text),
 * lists and block quotes. A document without headings is one section titled like the file.
 * Port of Android `MarkdownImporter.kt`.
 */
export interface MdSection {
  index: number;
  level: number;
  title: string;
  body: string;
}

const HEADING = /^(#{1,6})\s+(.+?)\s*#*\s*$/;
const TXT_NAMED_HEADING =
  /^(?:(?:CHAPTER|Chapter|BOOK|Book|PART|Part)\s+(?:[IVXLCDM]+|\d+)(?:\s*[:.\-–—]\s*.+)?|(?:PROLOGUE|Prologue|EPILOGUE|Epilogue|PREFACE|Preface|INTRODUCTION|Introduction)(?:\s*[:.\-–—]\s*.+)?)$/;
const TXT_ROMAN = /^[IVXLCDM]{1,7}\.?$/;
const SETEXT_H1 = /^={3,}\s*$/;
const SETEXT_H2 = /^-{3,}\s*$/;
const BULLET = /^([-*+]|\d+[.)])\s+(.*)$/;
const RULE = /^([-*_]\s*){3,}$/;
const LINK = /!?\[([^\]]*)]\([^)]*\)/g;

const trimEnd = (s: string): string => s.replace(/\s+$/, '');
const lines = (text: string): string[] => text.replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n');

function hasMarkdownHeadings(text: string): boolean {
  let inFence = false;
  for (const line of lines(text)) {
    if (line.trimStart().startsWith('```')) inFence = !inFence;
    else if (!inFence && HEADING.test(trimEnd(line))) return true;
  }
  return false;
}

const plainTitle = (raw: string): string => raw.replace(/[*_`]/g, '').replace(/\[([^\]]*)]\([^)]*\)/g, '$1').trim();

/** Splits `text` at headings; text before the first one becomes a section titled `fallbackTitle`. */
export function splitMarkdown(text: string, fallbackTitle: string): MdSection[] {
  const out: MdSection[] = [];
  let level = 1;
  let title = fallbackTitle;
  let body = '';
  let inFence = false;
  let started = false;
  const close = () => {
    const rendered = renderMarkdown(body);
    // The lead-in before the first heading only counts when it has text.
    if (started || rendered.trim() !== '') out.push({ index: out.length, level, title: started ? plainTitle(title) : title, body: rendered });
    body = '';
  };
  for (const line of lines(text)) {
    if (line.trimStart().startsWith('```')) inFence = !inFence;
    const m = inFence ? null : HEADING.exec(trimEnd(line));
    if (m) {
      close();
      level = m[1]!.length;
      title = m[2]!;
      started = true;
    } else {
      body += line + '\n';
    }
  }
  close();
  return out;
}

/** Splits plain `.txt` documents at chapter/book/part/Roman/Setext headings when no `#` headings exist. */
export function splitPlainText(text: string, fallbackTitle: string): MdSection[] {
  const ls = lines(text);
  const out: MdSection[] = [];
  let level = 1;
  let title = fallbackTitle;
  let body = '';
  let started = false;
  const close = () => {
    const rendered = renderMarkdown(body);
    if (started || rendered.trim() !== '') out.push({ index: out.length, level, title: title.slice(0, 200), body: rendered });
    body = '';
  };
  let i = 0;
  while (i < ls.length) {
    const trimmed = ls[i]!.trim();
    const prevBlank = i === 0 || ls[i - 1]!.trim() === '';
    const nextTrimmed = (ls[i + 1] ?? '').trim();
    const nextBlank = i + 1 >= ls.length || nextTrimmed === '';

    const setextOk = prevBlank && trimmed !== '' && trimmed.length <= 120 && !RULE.test(trimmed) && !BULLET.test(trimmed);
    const isSetext1 = setextOk && SETEXT_H1.test(nextTrimmed);
    const isSetext2 = setextOk && SETEXT_H2.test(nextTrimmed);
    if (isSetext1 || isSetext2) {
      close();
      level = isSetext1 ? 1 : 2;
      title = trimmed;
      started = true;
      i += 2;
    } else if (prevBlank && nextBlank && TXT_NAMED_HEADING.test(trimmed)) {
      close();
      level = 1;
      title = trimmed;
      started = true;
      i++;
    } else if (prevBlank && nextBlank && TXT_ROMAN.test(trimmed)) {
      close();
      level = 1;
      title = trimmed.replace(/\.+$/, '');
      started = true;
      i++;
    } else {
      body += ls[i] + '\n';
      i++;
    }
  }
  close();
  return out;
}

/** An underscore only styles at a word edge, so snake_case stays as it is. */
function isWordEdge(s: string, i: number): boolean {
  const before = s[i - 1];
  const after = s[i + 1];
  const alnum = (c: string) => /[\p{L}\p{Nd}]/u.test(c);
  return before === undefined || !alnum(before) || after === undefined || !alnum(after);
}

/** Handles `**`, `*`, `_` and links within one line. */
function inline(line: string, b: MarkupBuilder): void {
  const s = line.replace(LINK, '$1').replace(/`/g, '');
  let i = 0;
  while (i < s.length) {
    if (s.startsWith('**', i) || s.startsWith('__', i)) {
      b.style(MK.BOLD);
      i += 2;
    } else if (s[i] === '*' || (s[i] === '_' && isWordEdge(s, i))) {
      b.style(MK.ITALIC);
      i++;
    } else if (s[i] === '\\' && i + 1 < s.length) {
      b.text(s[i + 1]!);
      i += 2;
    } else {
      // Whole code points: a surrogate pair split over two text() calls would still concatenate correctly.
      b.text(s[i]!);
      i++;
    }
  }
}

/** Markdown body to Mk markup: blank lines separate paragraphs, quotes are indented. */
export function renderMarkdown(md: string): string {
  const b = new MarkupBuilder();
  let inParagraph = false;
  let inQuote = false;
  for (const raw of md.split('\n')) {
    const line = raw.trim();
    const bullet = BULLET.exec(line);
    if (line === '' || line.startsWith('```') || RULE.test(line)) {
      b.block();
      inParagraph = false;
      inQuote = false;
    } else if (bullet) {
      b.block();
      inParagraph = false;
      inQuote = false;
      const mark = bullet[1]!;
      b.text(/\d/.test(mark[0]!) ? `${mark} ` : '• ');
      inline(bullet[2]!, b);
    } else if (line.startsWith('>')) {
      if (!inQuote) b.block('poetry');
      inQuote = true;
      inParagraph = false;
      b.text(' ');
      inline(line.replace(/^[> ]+/, ''), b);
    } else {
      if (!inParagraph) b.block();
      inParagraph = true;
      inQuote = false;
      b.text(' ');
      inline(line, b);
    }
  }
  return b.build();
}

async function sha256Hex(parts: string[]): Promise<string> {
  const chunks = parts.map(utf8Bytes);
  const out = new Uint8Array(chunks.reduce((n, c) => n + c.length, 0));
  let o = 0;
  for (const c of chunks) {
    out.set(c, o);
    o += c.length;
  }
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', out));
  return Array.from(digest, (x) => x.toString(16).padStart(2, '0')).join('');
}

export class MarkdownImporter implements ModuleImporter {
  accepts(source: ImportSource): boolean {
    return ['md', 'markdown', 'txt'].includes(extensionOf(source.name));
  }

  async import(source: ImportSource, sink: ModuleSink, progress: Progress): Promise<void> {
    const text = utf8.decode(source.data).replace(/^﻿/, '');
    if (text.trim() === '') throw new ImportException('This file is empty.');
    const title = source.name.replace(/\.[^.]*$/, '');
    const useMarkdown = hasMarkdownHeadings(text);
    const sections = useMarkdown ? splitMarkdown(text, title) : splitPlainText(text, title);
    // A document with a single top level heading is named by it, otherwise by its file.
    const topLevel = sections.filter((s) => s.level === 1);
    const docTitle = useMarkdown && text.trimStart().startsWith('#') && topLevel.length === 1 ? topLevel[0]!.title : title;
    const contentHash = await sha256Hex(sections.flatMap((s) => [s.title, '\n', s.body, '\n']));
    sink.begin(
      meta({
        id: title.toLowerCase().replace(/[^a-z0-9_-]/g, '_'),
        name: docTitle,
        type: 'BOOK',
        about: `Imported from ${source.name}. No license text came with this file; check the source for its terms.`,
        format: extensionOf(source.name) === 'txt' ? 'txt' : 'markdown',
        contentHash,
      }),
    );
    sections.forEach((s, i) => {
      sink.section(s.level, s.title, s.body);
      progress((i + 1) / sections.length);
    });
  }
}
