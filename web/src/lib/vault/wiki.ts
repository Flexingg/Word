/** The part of Android `WikiSyntax` the vault needs: inline `#tags` and the normal form used to compare them. */

const LINK = /\[\[([^\]|\n]+)(?:\|([^\]\n]+))?]]/g;
const CODE_SPAN = /`[^`\n]+`/g;
const MD_LINK = /\[[^\]\n]*]\([^)\s]*\)/g;
const URL_RE = /(?:https?:\/\/|www\.)\S+/g;
const BOOK_TARGET = /^book:([^/:#]+)\/(0|[1-9]\d*)(?::(\d+)(?:-(\d+))?)?$/;
const HEADING = /^(#{1,6})\s+(.*?)\s*#*\s*$/;
const TAG_OPENERS = '([{"\'“‘';

type Range = [number, number];

const isLetter = (c: string) => /\p{L}/u.test(c);
export const isTagChar = (c: string): boolean => /[\p{L}\p{Nd}]/u.test(c) || c === '_' || c === '-' || c === '/';

/** Normal form used to compare titles, topics and tags: trimmed, single-spaced, lower case. */
export const key = (s: string): string => s.trim().replace(/\s+/g, ' ').toLowerCase();

const inRanges = (i: number, ranges: Range[]) => ranges.some(([a, b]) => i >= a && i <= b);
const matches = (re: RegExp, s: string) => [...s.matchAll(new RegExp(re.source, 'g'))];

function linkRanges(line: string, code: Range[]): Range[] {
  const out: Range[] = [];
  for (const m of matches(LINK, line)) {
    if (inRanges(m.index!, code)) continue;
    const raw = m[1]!.trim();
    const book = BOOK_TARGET.test(raw);
    const hash = raw.indexOf('#');
    const page = book || hash < 0 ? raw : raw.slice(0, hash).trim();
    if (page === '') continue; // `[[#heading]]` points inside the note itself
    out.push([m.index!, m.index! + m[0].length - 1]);
  }
  return out;
}

function trimEndChars(s: string, chars: string): string {
  let e = s.length;
  while (e > 0 && chars.includes(s[e - 1]!)) e--;
  return s.slice(0, e);
}

function tagsIn(line: string, masks: Range[], out: string[]): void {
  let i = 0;
  while (i < line.length) {
    if (line[i] !== '#' || inRanges(i, masks)) {
      i++;
      continue;
    }
    const boundary = i === 0 || /\s/.test(line[i - 1]!) || TAG_OPENERS.includes(line[i - 1]!);
    let j = i + 1;
    while (j < line.length && isTagChar(line[j]!)) j++;
    const name = trimEndChars(line.slice(i + 1, j), '-/');
    const ok = boundary && [...name].some(isLetter) && !name.split('/').some((p) => p === '');
    if (ok) out.push(name);
    i = Math.max(j, i + 1);
  }
}

/** Inline tag names in the order they appear (repeats included): outside fenced code, headings, code spans, links and URLs. */
export function inlineTags(text: string): string[] {
  const out: string[] = [];
  let inFence = false;
  for (const raw of text.split('\n')) {
    const line = raw.replace(/\r+$/, '');
    if (line.trimStart().startsWith('```')) {
      inFence = !inFence;
      continue;
    }
    if (inFence || line.trim() === '') continue;
    if (HEADING.test(line)) continue;
    const code = matches(CODE_SPAN, line).map((m): Range => [m.index!, m.index! + m[0].length - 1]);
    const masks = [
      ...code,
      ...linkRanges(line, code),
      ...matches(MD_LINK, line).map((m): Range => [m.index!, m.index! + m[0].length - 1]),
      ...matches(URL_RE, line).map((m): Range => [m.index!, m.index! + m[0].length - 1]),
    ];
    tagsIn(line, masks, out);
  }
  return out;
}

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
export const tagNames = (text: string): string[] => distinctNames(inlineTags(text));
