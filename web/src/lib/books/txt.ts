/**
 * Plain text (.txt) and Markdown (.md) book importer.
 * Produces Mk-formatted chapters compatible with Android `MarkdownImporter` and Firestore rules.
 */
import { MK, MarkupBuilder, splitMkText } from './markup';
import { bookIdOf, computeContentHash } from './refs';

export interface BookTocEntry {
  idx: number;
  level: number;
  title: string;
}

export interface BookChapter {
  idx: number;
  level: number;
  title: string;
  text: string;
}

export interface ParsedBook {
  id: string;
  title: string;
  author: string;
  language: string;
  about: string;
  format: string;
  contentHash: string;
  toc: BookTocEntry[];
  chapters: BookChapter[];
}

const MD_HEADING = /^(#{1,6})\s+(.+?)\s*#*\s*$/;
const TXT_CHAPTER = /^\s*(?:(?:chapter|chap\.?|part|book|section|letter|sermon|homily|lesson)\s+(?:\d+|[ivxlcdm]+)\b.*|(?:prologue|epilogue|preface|introduction|foreword|conclusion|appendix)\b.*)$/i;

function appendMarkdownInline(b: MarkupBuilder, line: string): void {
  const token = /\*\*(.+?)\*\*|__(.+?)__|(?<![\w*])\*(?=\S)(.+?)(?<=\S)\*(?![\w*])|(?<![\w_])_(?=\S)(.+?)(?<=\S)_(?![\w_])/g;
  let last = 0;
  for (const m of line.matchAll(token)) {
    const idx = m.index ?? 0;
    if (idx > last) b.text(line.slice(last, idx));
    if (m[1] !== undefined || m[2] !== undefined) {
      b.style(MK.BOLD, () => b.text(m[1] ?? m[2]!));
    } else {
      b.style(MK.ITALIC, () => b.text(m[3] ?? m[4]!));
    }
    last = idx + m[0].length;
  }
  if (last < line.length) b.text(line.slice(last));
}

function markdownBodyToMk(lines: string[]): string {
  const b = new MarkupBuilder();
  let para: string[] = [];
  const flushPara = () => {
    if (para.length === 0) return;
    b.block('paragraph');
    appendMarkdownInline(b, para.join(' '));
    para = [];
  };
  for (const raw of lines) {
    const trimmed = raw.trim();
    if (!trimmed) {
      flushPara();
      continue;
    }
    const hm = MD_HEADING.exec(trimmed);
    if (hm) {
      flushPara();
      b.block(hm[1]!.length <= 2 ? 'heading' : 'subheading');
      appendMarkdownInline(b, hm[2]!);
      continue;
    }
    if (trimmed.startsWith('>')) {
      flushPara();
      b.block('poetry');
      appendMarkdownInline(b, trimmed.replace(/^>\s?/, ''));
      continue;
    }
    para.push(trimmed);
  }
  flushPara();
  return b.build();
}

function plainBodyToMk(lines: string[]): string {
  const b = new MarkupBuilder();
  let para: string[] = [];
  const flushPara = () => {
    if (para.length === 0) return;
    b.block('paragraph');
    b.text(para.join(' '));
    para = [];
  };
  for (const raw of lines) {
    const trimmed = raw.trim();
    if (!trimmed) {
      flushPara();
    } else {
      para.push(trimmed);
    }
  }
  flushPara();
  return b.build();
}

export async function parseTextBook(rawText: string, filename: string): Promise<ParsedBook> {
  const clean = rawText.replace(/^\uFEFF/, '').replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  const ext = filename.split('.').pop()?.toLowerCase() ?? 'txt';
  const isMd = ext === 'md' || ext === 'markdown';
  const fallbackTitle = filename.replace(/\.[^.]+$/, '').trim() || 'Book';
  const lines = clean.split('\n');

  interface RawSec {
    level: number;
    title: string;
    lines: string[];
  }

  const rawSections: RawSec[] = [];
  let docTitle = fallbackTitle;

  if (isMd) {
    let cur: RawSec | null = null;
    for (const line of lines) {
      const m = MD_HEADING.exec(line.trim());
      if (m && m[1]!.length <= 2) {
        const level = m[1]!.length;
        const heading = m[2]!.trim().slice(0, 200);
        if (rawSections.length === 0 && !cur && level === 1) {
          docTitle = heading || fallbackTitle;
        }
        cur = { level, title: heading || fallbackTitle, lines: [] };
        rawSections.push(cur);
      } else {
        if (!cur) {
          cur = { level: 1, title: fallbackTitle, lines: [] };
          rawSections.push(cur);
        }
        cur.lines.push(line);
      }
    }
  } else {
    let cur: RawSec | null = null;
    for (let i = 0; i < lines.length; i++) {
      const line = lines[i]!;
      const trimmed = line.trim();
      const prevBlank = i === 0 || lines[i - 1]!.trim() === '';
      if (prevBlank && trimmed.length > 0 && trimmed.length <= 100 && TXT_CHAPTER.test(trimmed)) {
        cur = { level: 1, title: trimmed.slice(0, 200), lines: [] };
        rawSections.push(cur);
      } else {
        if (!cur) {
          cur = { level: 1, title: fallbackTitle, lines: [] };
          rawSections.push(cur);
        }
        cur.lines.push(line);
      }
    }
  }

  const nonEmpty: { level: number; title: string; text: string }[] = [];
  for (const s of rawSections) {
    const mk = isMd ? markdownBodyToMk(s.lines) : plainBodyToMk(s.lines);
    if (!mk) continue;
    const chunks = splitMkText(mk, 180_000);
    chunks.forEach((chunk, idx) => {
      nonEmpty.push({
        level: Math.max(1, s.level),
        title: chunks.length > 1 ? `${s.title} (${idx + 1}/${chunks.length})`.slice(0, 200) : s.title.slice(0, 200),
        text: chunk,
      });
    });
  }

  if (nonEmpty.length === 0) {
    throw new Error('This file has no readable text.');
  }

  const chapters: BookChapter[] = nonEmpty.map((s, idx) => ({
    idx,
    level: s.level,
    title: s.title,
    text: s.text,
  }));
  const toc: BookTocEntry[] = chapters.map((c) => ({ idx: c.idx, level: c.level, title: c.title }));
  const contentHash = await computeContentHash(chapters);

  return {
    id: bookIdOf(docTitle, filename),
    title: docTitle.slice(0, 200),
    author: '',
    language: 'en',
    about: `Imported from ${filename}.`.slice(0, 4000),
    format: isMd ? 'markdown' : 'txt',
    contentHash,
    toc,
    chapters,
  };
}
