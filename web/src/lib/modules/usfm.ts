import { MK, MarkupBuilder, parseBlocks, type BlockKind } from '../books/markup';
import { MarkupConverter } from './markupConverter';
import { Canon, vid, type CanonBook } from './canon';
import { listZip, readZip } from './zip';
import {
  ImportException,
  extensionOf,
  meta,
  utf8,
  type ImportSource,
  type ModuleImporter,
  type ModuleSink,
  type Progress,
} from './types';

/**
 * USFM Bibles: one `.usfm` / `.sfm` file (one book, or several), or a zip of them as ebible.org publishes. Books
 * are recognised by their `\id` line; books outside the 66 (front matter, glossary, apocrypha) are skipped.
 * Footnotes and cross references are dropped, section headings too (the text of a verse stays clean).
 * Port of Android `UsfmImporter.kt`.
 */
const isUsfmName = (name: string): boolean => /\.(usfm|sfm)$/i.test(name);

/** USFM book codes of front/back matter and peripherals, whose `\id` text is not the translation's name. */
const NON_BOOK_IDS = new Set(['FRT', 'BAK', 'OTH', 'INT', 'CNC', 'GLO', 'TDX', 'NDX', 'TOB']);

const stripBom = (s: string): string => s.replace(/^﻿+/, '');

export function idOf(displayName: string): string {
  return displayName.replace(/\.[^.]*$/, '').replace(/_usfm$/, '').toLowerCase().replace(/[^a-z0-9_-]/g, '_');
}

/** ebible.org names zips `<3-letter language><translation>_usfm`. */
export function languageOf(displayName: string): string {
  return /^([a-z]{3})[a-z0-9]+_usfm/i.exec(displayName)?.[1]?.toLowerCase() ?? '';
}

/** The translation's name from an `\id GEN World English Bible` line, ignoring file names some tools put there. */
export function bibleNameOf(text: string): string | null {
  const line = text.split(/\r\n|\r|\n/).find((l) => stripBom(l).startsWith('\\id '));
  if (line === undefined) return null;
  const parts = stripBom(line).slice('\\id '.length).trim().split(/\s+/);
  const code = (parts[0] ?? '').toUpperCase();
  if (NON_BOOK_IDS.has(code) || code.startsWith('XX')) return null;
  const name = parts
    .slice(1)
    .filter((p) => !(p.includes('.') && p.slice(p.lastIndexOf('.') + 1).length <= 4))
    .join(' ')
    .trim();
  return name === '' ? null : name;
}

const htmlToText = (html: string): string =>
  parseBlocks(new MarkupConverter('PLAIN').convert(html))
    .map((b) => b.text)
    .join('\n\n');

export class UsfmImporter implements ModuleImporter {
  accepts(source: ImportSource): boolean {
    const ext = extensionOf(source.name);
    if (ext === 'usfm' || ext === 'sfm') return true;
    if (ext === 'zip') {
      try {
        return listZip(source.data).some(isUsfmName);
      } catch {
        return false;
      }
    }
    return false;
  }

  import(source: ImportSource, sink: ModuleSink, progress: Progress): void {
    const books: [string, string][] = []; // file name to text
    let about = '';
    if (extensionOf(source.name) === 'zip') {
      const files = readZip(source.data, (n) => {
        const base = n.slice(n.lastIndexOf('/') + 1).toLowerCase();
        return isUsfmName(n) || base === 'copr.htm' || base === 'copyright.htm';
      });
      for (const name of Object.keys(files).sort()) {
        const base = name.slice(name.lastIndexOf('/') + 1);
        if (isUsfmName(name)) books.push([base, utf8.decode(files[name]!)]);
        else about = htmlToText(utf8.decode(files[name]!));
      }
    } else {
      books.push([source.name, utf8.decode(source.data)]);
    }
    if (books.length === 0) throw new ImportException('No USFM files (.usfm or .sfm) in this zip.');

    const name =
      books.map(([, t]) => bibleNameOf(t)).find((n) => n !== null) ?? source.name.replace(/\.[^.]*$/, '').replace(/_usfm$/, '');
    sink.begin(
      meta({
        id: idOf(source.name),
        name,
        type: 'BIBLE',
        language: languageOf(source.name),
        about: about.trim() || `Imported from ${source.name}. No license text came with this file; check the source for its terms.`,
        versification: 'KJV',
        format: 'usfm',
      }),
    );
    let verses = 0;
    books.forEach(([, text], i) => {
      verses += new UsfmParser((start, end, body) => sink.entry(start, end, body)).parse(text);
      progress((i + 1) / books.length);
    });
    if (verses === 0) throw new ImportException('No verses found: this does not look like a USFM Bible with \\id, \\c and \\v markers.');
  }
}

type Mode = 'TEXT' | 'SKIP_LINE' | 'BOOK_ID' | 'CHAPTER' | 'VERSE';

/** Markers that style or annotate a few words and carry no paragraph meaning; their text stays in the verse. */
const CHARACTER_MARKERS = new Set(['wj', 'ord', 'pn', 'k', 'dc', 'png', 'lit', 'jmp', 'rb', 'sig', 'bk', 'no', 'ndx', 'fr', 'ft']);
/** Paragraph-level markers whose text is part of the reading (a Psalm title, a heading is not). */
const BODY_MARKERS = new Set(['d', 'sp', 'tc1', 'tc2', 'tcr1', 'tcr2']);

const PARA = new Set(['p', 'm', 'mi', 'pi', 'pi1', 'pi2', 'pc', 'pr', 'pm', 'pmo', 'pmc', 'pmr', 'nb', 'b', 'li', 'li1', 'li2', 'li3', 'ph', 'ph1', 'ph2', 'tr']);
const POETRY = new Set(['q', 'q1', 'q2', 'q3', 'q4', 'qr', 'qc', 'qm', 'qm1', 'qm2', 'qm3', 'qd']);
const SKIP_UNTIL = new Set(['f', 'fe', 'ef', 'x', 'ex', 'fig', 'ca', 'va', 'vp', 'fm', 'rq']);

const isAlnum = (c: string | undefined): boolean => c !== undefined && /[\p{L}\p{Nd}]/u.test(c);

/**
 * Parses the USFM text of one or more books. Calls `emit` for each verse (or verse bridge) with marked-up text
 * and returns how many it emitted.
 */
export class UsfmParser {
  private book: CanonBook | null = null;
  private chapter = 0;
  private verseStart = 0;
  private verseEnd = 0;
  private cur = new MarkupBuilder();
  private pendingKind: BlockKind = 'paragraph';
  private mode: Mode = 'TEXT';
  private skipUntil: string | null = null;
  private inWord = false;
  private dropAttributes = false;
  private count = 0;

  constructor(private readonly emit: (start: number, end: number, text: string) => void) {}

  parse(text: string): number {
    let i = 0;
    const n = text.length;
    let sb = '';
    while (i < n) {
      const c = text[i]!;
      if (c === '\\' && i + 1 < n && (isAlnum(text[i + 1]) || text[i + 1] === '+')) {
        if (sb !== '') {
          this.onText(sb);
          sb = '';
        }
        let j = i + 1;
        if (text[j] === '+') j++;
        const start = j;
        while (j < n && isAlnum(text[j])) j++;
        const name = text.slice(start, j);
        const closing = j < n && text[j] === '*';
        if (closing) j++;
        this.onMarker(name, closing);
        i = j;
      } else {
        sb += c;
        i++;
      }
    }
    if (sb !== '') this.onText(sb);
    this.flushVerse();
    return this.count;
  }

  private onMarker(name: string, closing: boolean): void {
    if (this.skipUntil !== null) {
      if (closing && name === this.skipUntil) this.skipUntil = null;
      return;
    }
    if (closing) {
      this.inWord = false;
      this.dropAttributes = false;
      this.closeChar(name);
      return;
    }
    if (name === 'id') {
      this.flushVerse();
      this.book = null;
      this.chapter = 0;
      this.mode = 'BOOK_ID';
    } else if (name === 'c') {
      this.flushVerse();
      this.mode = 'CHAPTER';
    } else if (name === 'v') {
      this.flushVerse();
      this.mode = 'VERSE';
    } else if (PARA.has(name)) {
      this.mode = 'TEXT';
      this.pendingKind = 'paragraph';
      this.cur.block();
    } else if (POETRY.has(name)) {
      this.mode = 'TEXT';
      this.pendingKind = 'poetry';
      this.cur.block('poetry');
    } else if (SKIP_UNTIL.has(name)) {
      this.skipUntil = name;
    } else if (name === 'w' || name === 'wg' || name === 'wh' || name === 'wa') {
      this.inWord = true;
    } else if (name === 'nd' || name === 'sc') this.cur.style(MK.SMALL_CAPS);
    else if (name === 'add' || name === 'it' || name === 'em' || name === 'tl' || name === 'qs') this.cur.style(MK.ITALIC);
    else if (name === 'bd') this.cur.style(MK.BOLD);
    else if (name === 'bdit') {
      this.cur.style(MK.BOLD);
      this.cur.style(MK.ITALIC);
    } else if (name === 'sup') this.cur.style(MK.SUPER);
    else if (!CHARACTER_MARKERS.has(name)) this.mode = BODY_MARKERS.has(name) ? 'TEXT' : 'SKIP_LINE';
  }

  private closeChar(name: string): void {
    if (name === 'nd' || name === 'sc') this.cur.style(MK.SMALL_CAPS);
    else if (name === 'add' || name === 'it' || name === 'em' || name === 'tl' || name === 'qs') this.cur.style(MK.ITALIC);
    else if (name === 'bd') this.cur.style(MK.BOLD);
    else if (name === 'bdit') {
      this.cur.style(MK.BOLD);
      this.cur.style(MK.ITALIC);
    } else if (name === 'sup') this.cur.style(MK.SUPER);
  }

  private onText(raw: string): void {
    switch (this.mode) {
      case 'SKIP_LINE':
        return;
      case 'BOOK_ID': {
        const code = raw.trim().split(' ')[0]!.split('\n')[0]!.trim();
        this.book = Canon.usfm(code) ?? null;
        this.mode = 'SKIP_LINE';
        return;
      }
      case 'CHAPTER': {
        const digits = /^\d*/.exec(raw.trim())![0];
        const n = parseInt(digits, 10);
        if (!Number.isNaN(n)) this.chapter = n;
        this.mode = 'SKIP_LINE';
        return;
      }
      case 'VERSE': {
        const num = raw.trimStart();
        const digits = /^\d*/.exec(num)![0];
        const parsed = parseInt(digits, 10);
        this.verseStart = Number.isNaN(parsed) ? 0 : parsed;
        this.verseEnd = this.verseStart;
        // A bridge "3-5" (or "3-5a"): the text is shared by the verses 3 to 5.
        const after = num.slice(digits.length);
        const bridge = /^-(\d+)/.exec(after);
        if (bridge) this.verseEnd = parseInt(bridge[1]!, 10);
        this.cur = new MarkupBuilder();
        if (this.pendingKind !== 'paragraph') this.cur.block(this.pendingKind);
        this.mode = 'TEXT';
        const rest = after.replace(/^(-\d+)?[a-z]?\s?/, '');
        if (rest !== '') this.onText(rest);
        return;
      }
      case 'TEXT': {
        if (this.book === null || this.verseStart === 0 || this.skipUntil !== null) return;
        let s = raw;
        if (this.dropAttributes) return;
        const bar = this.inWord ? s.indexOf('|') : -1;
        if (bar >= 0) {
          s = s.slice(0, bar);
          this.dropAttributes = true;
        }
        this.cur.text(s.replace(/~/g, ' ').replace(/\/\//g, ' '));
      }
    }
  }

  private flushVerse(): void {
    const b = this.book;
    if (b !== null && this.verseStart > 0 && this.chapter > 0 && this.chapter <= b.chapters) {
      const text = this.cur.build();
      if (text.trim() !== '') {
        this.emit(vid(b.id, this.chapter, this.verseStart), vid(b.id, this.chapter, Math.max(this.verseStart, this.verseEnd)), text);
        this.count++;
      }
    }
    this.verseStart = 0;
    this.verseEnd = 0;
    this.cur = new MarkupBuilder();
    this.dropAttributes = false;
  }
}
