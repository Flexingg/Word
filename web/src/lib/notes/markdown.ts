/**
 * Markdown subset for notes (port of Android `MarkdownDoc`): headings, **bold**, *italic*, `code`, bullet / numbered /
 * task lists, quotes, fenced code, rules, `[text](url)` links and `[[wikilinks]]`. Plain references ("John 3:16") and
 * scripture wikilinks resolve to a `BibleRef`. Output is a plain AST that the UI renders as React elements, so no HTML is
 * ever parsed or injected (no XSS surface).
 */
import { findReferences, parseReference, parseWikilink, type BibleRef } from '../bible';
import { parseBookWikilink, type BookWikilinkRef } from '../books/refs';

export type MdSpan =
  | { t: 'text'; text: string; bold: boolean; italic: boolean }
  | { t: 'code'; text: string }
  | { t: 'link'; label: string; url: string }
  | { t: 'wiki'; target: string; label: string; ref?: BibleRef; bookRef?: BookWikilinkRef }
  | { t: 'ref'; text: string; ref: BibleRef; bold: boolean; italic: boolean };

export type MdBlock =
  | { t: 'heading'; level: number; spans: MdSpan[] }
  | { t: 'p'; spans: MdSpan[] }
  | { t: 'bullet'; depth: number; spans: MdSpan[] }
  | { t: 'num'; number: number; depth: number; spans: MdSpan[] }
  | { t: 'task'; checked: boolean; depth: number; spans: MdSpan[]; line: number }
  | { t: 'quote'; spans: MdSpan[] }
  | { t: 'code'; text: string }
  | { t: 'rule' };

const HEADING = /^(#{1,6})\s+(.*?)\s*#*\s*$/;
const RULE = /^\s*([-*_])(\s*\1){2,}\s*$/;
const TASK = /^(\s*)[-*+]\s+\[([ xX])\]\s+(.*)$/;
const BULLET = /^(\s*)[-*+•]\s+(.*)$/;
const NUMBERED = /^(\s*)(\d{1,4})[.)]\s+(.*)$/;
const QUOTE = /^\s{0,3}>\s?(.*)$/;

const depthOf = (indent: string) => Math.floor(indent.replace(/\t/g, '    ').length / 2);

export function parse(md: string, resolveRefs = true): MdBlock[] {
  const blocks: MdBlock[] = [];
  let para = '';
  let quote = '';
  const flushPara = () => {
    if (para.trim()) blocks.push({ t: 'p', spans: spans(para.trim(), resolveRefs) });
    para = '';
  };
  const flushQuote = () => {
    if (quote.trim()) blocks.push({ t: 'quote', spans: spans(quote.trim(), resolveRefs) });
    quote = '';
  };
  let inFence = false;
  let fence = '';
  md.replace(/\r\n/g, '\n')
    .split('\n')
    .forEach((raw, index) => {
      if (raw.trimStart().startsWith('```')) {
        if (inFence) {
          blocks.push({ t: 'code', text: fence.replace(/\n+$/, '') });
          fence = '';
        } else {
          flushPara();
          flushQuote();
        }
        inFence = !inFence;
        return;
      }
      if (inFence) {
        fence += `${raw}\n`;
        return;
      }
      const line = raw.replace(/\s+$/, '');
      const quoteM = QUOTE.exec(line);
      if (!quoteM) flushQuote();
      let m: RegExpExecArray | null;
      if (line.trim() === '') flushPara();
      else if (quoteM) {
        flushPara();
        if (quote) quote += ' ';
        quote += quoteM[1] ?? '';
      } else if ((m = HEADING.exec(line))) {
        flushPara();
        blocks.push({ t: 'heading', level: m[1]!.length, spans: spans(m[2]!, resolveRefs) });
      } else if (RULE.test(line) && !line.trimStart().startsWith('- ')) {
        flushPara();
        blocks.push({ t: 'rule' });
      } else if ((m = TASK.exec(line))) {
        flushPara();
        blocks.push({ t: 'task', checked: m[2] !== ' ', depth: depthOf(m[1]!), spans: spans(m[3]!, resolveRefs), line: index });
      } else if ((m = BULLET.exec(line))) {
        flushPara();
        blocks.push({ t: 'bullet', depth: depthOf(m[1]!), spans: spans(m[2]!, resolveRefs) });
      } else if ((m = NUMBERED.exec(line))) {
        flushPara();
        blocks.push({ t: 'num', number: Number.parseInt(m[2]!, 10), depth: depthOf(m[1]!), spans: spans(m[3]!, resolveRefs) });
      } else {
        if (para) para += ' ';
        para += line.trim();
      }
    });
  if (inFence && fence) blocks.push({ t: 'code', text: fence.replace(/\n+$/, '') });
  flushPara();
  flushQuote();
  return blocks;
}

const TOKEN = new RegExp(
  '\\[\\[([^\\]|\\n]+)(?:\\|([^\\]\\n]+))?\\]\\]' + // 1 target, 2 label
    '|\\[([^\\]\\n]+)\\]\\(([^)\\s]+)\\)' + // 3 label, 4 url
    '|`([^`\\n]+)`' + // 5 code
    '|\\*\\*(.+?)\\*\\*|__(.+?)__' + // 6, 7 bold
    '|(?<![\\w*])\\*(?=\\S)(.+?)(?<=\\S)\\*(?![\\w*])' + // 8 italic
    '|(?<![\\w_])_(?=\\S)(.+?)(?<=\\S)_(?![\\w_])', // 9 italic
  'g',
);

export function spans(s: string, resolveRefs = true): MdSpan[] {
  const out: MdSpan[] = [];
  inline(s, false, false, resolveRefs, out);
  return out;
}

function inline(s: string, bold: boolean, italic: boolean, resolveRefs: boolean, out: MdSpan[]): void {
  let last = 0;
  for (const m of s.matchAll(TOKEN)) {
    if (m.index > last) plain(s.slice(last, m.index), bold, italic, resolveRefs, out);
    if (m[1] !== undefined) {
      const target = m[1].trim();
      const label = m[2] || target;
      const bookRef = resolveRefs ? parseBookWikilink(target) : undefined;
      const ref = resolveRefs && !bookRef ? parseWikilink(target) : undefined;
      out.push(bookRef ? { t: 'wiki', target, label, bookRef } : ref ? { t: 'wiki', target, label, ref } : { t: 'wiki', target, label });
    } else if (m[3] !== undefined) out.push({ t: 'link', label: m[3], url: m[4]! });
    else if (m[5] !== undefined) out.push({ t: 'code', text: m[5] });
    else if (m[6] !== undefined) inline(m[6], true, italic, resolveRefs, out);
    else if (m[7] !== undefined) inline(m[7], true, italic, resolveRefs, out);
    else if (m[8] !== undefined) inline(m[8], bold, true, resolveRefs, out);
    else inline(m[9]!, bold, true, resolveRefs, out);
    last = m.index + m[0].length;
  }
  if (last < s.length) plain(s.slice(last), bold, italic, resolveRefs, out);
}

function plain(text: string, bold: boolean, italic: boolean, resolveRefs: boolean, out: MdSpan[]): void {
  if (!text) return;
  if (!resolveRefs) {
    out.push({ t: 'text', text, bold, italic });
    return;
  }
  let last = 0;
  for (const f of findReferences(text)) {
    if (f.start > last) out.push({ t: 'text', text: text.slice(last, f.start), bold, italic });
    out.push({ t: 'ref', text: text.slice(f.start, f.end), ref: f.ref, bold, italic });
    last = f.end;
  }
  if (last < text.length) out.push({ t: 'text', text: text.slice(last), bold, italic });
}

export function plainText(sp: readonly MdSpan[]): string {
  return sp.map((x) => (x.t === 'link' || x.t === 'wiki' ? x.label : x.text)).join('');
}

/** Markdown stripped to prose, blocks separated by two spaces; at most `max` characters. */
export function preview(md: string, max = 200): string {
  let sb = '';
  for (const b of parse(md, false)) {
    let t: string;
    switch (b.t) {
      case 'heading':
      case 'p':
      case 'quote':
        t = plainText(b.spans);
        break;
      case 'bullet':
        t = `• ${plainText(b.spans)}`;
        break;
      case 'num':
        t = `${b.number}. ${plainText(b.spans)}`;
        break;
      case 'task':
        t = `${b.checked ? '☑' : '☐'} ${plainText(b.spans)}`;
        break;
      case 'code':
        t = b.text.replace(/\n/g, ' ');
        break;
      default:
        t = '';
    }
    if (!t.trim()) continue;
    if (sb) sb += '  ';
    sb += t.trim();
    if (sb.length >= max) break;
  }
  return sb.length > max ? `${sb.slice(0, max).trimEnd()}…` : sb;
}

/** Flips the `[ ]` / `[x]` marker on source line `line`; returns `md` unchanged if it is not a task line. */
export function toggleTask(md: string, line: number): string {
  const lines = md.split('\n');
  const l = lines[line];
  if (l === undefined) return md;
  const m = /^(\s*[-*+]\s+\[)([ xX])(\].*)$/.exec(l);
  if (!m) return md;
  lines[line] = `${m[1]}${m[2] === ' ' ? 'x' : ' '}${m[3]}`;
  return lines.join('\n');
}

/** Only http(s), mailto and relative links are followed; anything else (javascript:, data:) renders as text. */
export function safeUrl(url: string): string | undefined {
  const u = url.trim();
  if (/^(https?:\/\/|mailto:)/i.test(u)) return u;
  if (/^(\/|#)/.test(u) && !u.startsWith('//')) return u;
  return undefined;
}

/** Plain text references and wikilinks contained in a body, for the `refs` frontmatter and the book filter. */
export function referencesIn(md: string): BibleRef[] {
  const out: BibleRef[] = [];
  for (const m of md.matchAll(/\[\[([^\]|\n]+)(?:\|[^\]\n]+)?\]\]/g)) {
    const r = parseWikilink(m[1]!.trim()) ?? parseReference(m[1]!.trim());
    if (r) out.push(r);
  }
  for (const f of findReferences(md.replace(/\[\[[^\]\n]*\]\]/g, ' '))) out.push(f.ref);
  return out;
}
