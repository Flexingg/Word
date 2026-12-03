/** Pure formatting-toolbar operations for the note editor (port of Android `MarkdownEdit`). */

/** Text plus selection (start <= end are offsets). */
export interface EditState {
  text: string;
  start: number;
  end: number;
}

const st = (text: string, start: number, end: number): EditState => ({ text, start, end });

export function insert(s: EditState, snippet: string): EditState {
  const t = s.text.slice(0, s.start) + snippet + s.text.slice(s.end);
  const pos = s.start + snippet.length;
  return st(t, pos, pos);
}

function wrap(s: EditState, mark: string): EditState {
  const before = s.text.slice(0, s.start);
  const sel = s.text.slice(s.start, s.end);
  const after = s.text.slice(s.end);
  const doubled = mark === '*' && before.endsWith('**') && after.startsWith('**') && !sel.startsWith('*');
  if (before.endsWith(mark) && after.startsWith(mark) && !doubled) {
    return st(before.slice(0, -mark.length) + sel + after.slice(mark.length), s.start - mark.length, s.end - mark.length);
  }
  if (sel.length >= 2 * mark.length && sel.startsWith(mark) && sel.endsWith(mark)) {
    const inner = sel.slice(mark.length, sel.length - mark.length);
    return st(before + inner + after, s.start, s.start + inner.length);
  }
  const t = before + mark + sel + mark + after;
  return sel === '' ? st(t, s.start + mark.length, s.start + mark.length) : st(t, s.start + mark.length, s.end + mark.length);
}

export const bold = (s: EditState) => wrap(s, '**');
export const italic = (s: EditState) => wrap(s, '*');

const PREFIX = /^(#{1,6}\s+|\s*[-*+]\s+\[[ xX]\]\s+|\s*[-*+]\s+|\s*\d+[.)]\s+|\s{0,3}>\s?)/;
const stripPrefix = (l: string) => l.replace(PREFIX, '');

function transformLines(s: EditState, f: (lines: string[]) => string[]): EditState {
  const lineStart = s.start === 0 ? 0 : s.text.lastIndexOf('\n', s.start - 1) + 1;
  const endSearch = s.end > s.start && s.text[s.end - 1] === '\n' ? s.end - 1 : s.end;
  const nl = s.text.indexOf('\n', endSearch);
  const lineEnd = nl < 0 ? s.text.length : nl;
  const block = s.text.slice(lineStart, lineEnd);
  const oldLines = block.split('\n');
  const newLines = f(oldLines);
  const newBlock = newLines.join('\n');
  const text = s.text.slice(0, lineStart) + newBlock + s.text.slice(lineEnd);
  const firstDelta = newLines[0]!.length - oldLines[0]!.length;
  const totalDelta = newBlock.length - block.length;
  const start = Math.min(Math.max(s.start + firstDelta, lineStart), lineStart + newBlock.length);
  const end = Math.min(Math.max(s.end + totalDelta, start), text.length);
  return st(text, start, end);
}

/** none -> "## " -> "### " -> none on the line(s) touched by the selection. */
export function heading(s: EditState): EditState {
  return transformLines(s, (lines) => {
    const m = /^(#{1,6})\s+/.exec(lines[0]!);
    const level = m ? m[1]!.length : 0;
    const next = level === 0 ? '## ' : level <= 2 ? `${'#'.repeat(level + 1)} ` : '';
    return lines.map((l, i) => (i === 0 ? next + stripPrefix(l) : stripPrefix(l)));
  });
}

function toggleList(s: EditState, detect: RegExp, make: (i: number, l: string) => string): EditState {
  return transformLines(s, (lines) => {
    const nonBlank = lines.filter((l) => l.trim() !== '');
    if (nonBlank.length > 0 && nonBlank.every((l) => detect.test(l))) return lines.map((l) => l.replace(detect, ''));
    let n = 0;
    return lines.map((l) => (l.trim() === '' && lines.length > 1 ? l : make(n++, stripPrefix(l))));
  });
}

export const bullet = (s: EditState) => toggleList(s, /^\s*[-*+]\s+(?!\[[ xX]\])/, (_, l) => `- ${l}`);
export const checklist = (s: EditState) => toggleList(s, /^\s*[-*+]\s+\[[ xX]\]\s+/, (_, l) => `- [ ] ${l}`);
export const numbered = (s: EditState) => toggleList(s, /^\s*\d+[.)]\s+/, (i, l) => `${i + 1}. ${l}`);
export const quote = (s: EditState) => toggleList(s, /^\s{0,3}>\s?/, (_, l) => `> ${l}`);

/** `[label](url)`: wraps the selection as the label and selects the `url` placeholder. */
export function link(s: EditState): EditState {
  const sel = s.text.slice(s.start, s.end);
  const label = sel === '' ? 'text' : sel;
  const snippet = `[${label}](url)`;
  const t = s.text.slice(0, s.start) + snippet + s.text.slice(s.end);
  const urlStart = s.start + label.length + 3;
  return st(t, urlStart, urlStart + 3);
}
