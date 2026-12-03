/**
 * Pure conversion of a chapter into reader blocks (port of Android `ReaderBlocks`): headings, prose paragraphs and
 * poetry stanzas, each made of lines of runs (verse numbers, words, footnote markers).
 */
import { PARA_BLANK_BEFORE, PARA_LEVEL_MASK, parseTokens, type ChapterContent, type ChapterVerse } from '../content';

export type Run =
  | { kind: 'num'; verse: number; v: number }
  | { kind: 'words'; verse: number; text: string; strongs?: string; supplied: boolean }
  | { kind: 'note'; verse: number; marker: string; note: string };

export interface Line {
  level: number;
  runs: Run[];
}

export type Block =
  | { kind: 'heading'; key: string; level: number; text: string; verse: number }
  | { kind: 'para'; key: string; poetry: boolean; blankBefore: boolean; lines: Line[] };

export interface BuildOptions {
  /** false = one verse per block (verse-per-line mode). */
  paragraphs: boolean;
}

const levelOf = (flags: number) => flags & PARA_LEVEL_MASK;

class Builder {
  blocks: Block[] = [];
  private poetry = false;
  private blank = false;
  private lines: Line[] = [];
  private current: Run[] | null = null;
  private currentLevel = 0;
  private lastLevel = 0;
  private index = 0;

  constructor(private readonly prefix: string) {}

  get isEmpty() {
    return this.current === null;
  }

  heading(level: number, text: string, verse: number, i: number) {
    this.blocks.push({ kind: 'heading', key: `${this.prefix}-s${verse}-${i}`, level, text, verse });
  }

  startLine(flags: number) {
    const effective = flags === 0 ? this.lastLevel : levelOf(flags);
    const isPoetry = effective > 0;
    const newBlock = this.current === null || !isPoetry || !this.poetry || (flags & PARA_BLANK_BEFORE) !== 0;
    if (newBlock) {
      this.flush();
      this.poetry = isPoetry;
      this.blank = isPoetry && (flags & PARA_BLANK_BEFORE) !== 0;
    } else {
      this.closeLine();
    }
    this.lastLevel = effective;
    this.currentLevel = effective;
    this.current = [];
  }

  run(r: Run) {
    if (!this.current) this.current = [];
    this.current.push(r);
  }

  private closeLine() {
    if (this.current && this.current.length) this.lines.push({ level: this.currentLevel, runs: this.current });
    this.current = null;
  }

  flush() {
    this.closeLine();
    if (this.lines.length) {
      this.blocks.push({ kind: 'para', key: `${this.prefix}-p${this.index++}`, poetry: this.poetry, blankBefore: this.blank, lines: this.lines });
    }
    this.lines = [];
    this.current = null;
    this.poetry = false;
    this.blank = false;
  }
}

function appendVerse(b: Builder, verse: ChapterVerse, notes: { m: string; pos: number; t: string }[], breaks: boolean) {
  let off = 0;
  let n = 0;
  const emitNotes = (limit: number) => {
    while (n < notes.length && notes[n]!.pos <= limit) {
      b.run({ kind: 'note', verse: verse.id, marker: notes[n]!.m, note: notes[n]!.t });
      n++;
    }
  };
  for (const t of parseTokens(verse.t)) {
    if (t.kind === 'break') {
      emitNotes(off);
      if (breaks) b.startLine(t.flags);
      else b.run({ kind: 'words', verse: verse.id, text: ' ', supplied: false });
      off += 1;
      continue;
    }
    emitNotes(off);
    let local = 0;
    const words = (text: string) => {
      if (text) b.run({ kind: 'words', verse: verse.id, text, strongs: t.strongs, supplied: t.supplied });
    };
    while (n < notes.length && notes[n]!.pos < off + t.text.length) {
      const cut = Math.min(t.text.length, Math.max(local, notes[n]!.pos - off));
      if (cut > local) words(t.text.slice(local, cut));
      local = cut;
      b.run({ kind: 'note', verse: verse.id, marker: notes[n]!.m, note: notes[n]!.t });
      n++;
    }
    words(t.text.slice(local));
    off += t.text.length;
  }
  emitNotes(Number.MAX_SAFE_INTEGER);
}

export function buildBlocks(chapter: ChapterContent, opts: BuildOptions = { paragraphs: true }): Block[] {
  const b = new Builder(`${chapter.book}-${chapter.chapter}`);
  const headings = new Map<number, ChapterContent['headings']>();
  for (const h of chapter.headings) headings.set(h.v, [...(headings.get(h.v) ?? []), h]);
  const notes = new Map<number, ChapterContent['footnotes']>();
  for (const f of chapter.footnotes) notes.set(f.v, [...(notes.get(f.v) ?? []), f]);

  for (const verse of chapter.verses) {
    const hs = headings.get(verse.v);
    if (hs?.length) {
      b.flush();
      hs.forEach((h, i) => b.heading(h.l, h.t, verse.v, i));
    }
    if (opts.paragraphs) {
      if (verse.p !== 0 || b.isEmpty) b.startLine(verse.p);
    } else {
      b.flush();
      b.startLine(verse.p === 0 ? 8 : verse.p);
    }
    b.run({ kind: 'num', verse: verse.id, v: verse.v });
    appendVerse(b, verse, [...(notes.get(verse.v) ?? [])].sort((x, y) => x.pos - y.pos), opts.paragraphs);
  }
  b.flush();
  return b.blocks;
}

/** Distinct verse ids of a block, in order. */
export function blockVerses(b: Block): number[] {
  if (b.kind === 'heading') return [];
  const out: number[] = [];
  for (const l of b.lines) for (const r of l.runs) if (out[out.length - 1] !== r.verse && !out.includes(r.verse)) out.push(r.verse);
  return out;
}

/** Splits a line's runs into consecutive same-verse groups (the unit that is highlighted/selected). */
export function groupByVerse(runs: Run[]): { verse: number; runs: Run[] }[] {
  const out: { verse: number; runs: Run[] }[] = [];
  for (const r of runs) {
    const last = out[out.length - 1];
    if (last && last.verse === r.verse) last.runs.push(r);
    else out.push({ verse: r.verse, runs: [r] });
  }
  return out;
}

/** Word count of a chapter (for the reading-time estimate). */
export function wordCount(chapter: ChapterContent): number {
  let n = 0;
  for (const v of chapter.verses) {
    for (const t of parseTokens(v.t)) if (t.kind === 'text') n += t.text.split(/\s+/).filter(Boolean).length;
  }
  return n;
}
