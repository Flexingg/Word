/** Minimal Markdown subset of the lexicon (port of Android `Markdown`): paragraphs, "- " bullets, *italic*, **bold**, [[G906]] links. */
export type Inline =
  | { kind: 'text'; text: string }
  | { kind: 'italic'; text: string }
  | { kind: 'bold'; text: string }
  | { kind: 'link'; code: string };

export interface MdBlock {
  kind: 'p' | 'li';
  inlines: Inline[];
}

const TOKEN = /\[\[([HG]\d+[a-z]?)\]\]|\*\*(.+?)\*\*|(?<![\w*])[*_](?=\S)(.+?)(?<=\S)[*_](?![\w*])/g;

export function parseInline(s: string): Inline[] {
  const out: Inline[] = [];
  let last = 0;
  for (const m of s.matchAll(TOKEN)) {
    const at = m.index ?? 0;
    if (at > last) out.push({ kind: 'text', text: s.slice(last, at) });
    if (m[1] !== undefined) out.push({ kind: 'link', code: m[1] });
    else if (m[2] !== undefined) out.push({ kind: 'bold', text: m[2] });
    else out.push({ kind: 'italic', text: m[3] ?? '' });
    last = at + m[0].length;
  }
  if (last < s.length) out.push({ kind: 'text', text: s.slice(last) });
  return out;
}

export function parseMarkdown(md: string): MdBlock[] {
  const blocks: MdBlock[] = [];
  let para = '';
  const flush = () => {
    if (para.trim()) blocks.push({ kind: 'p', inlines: parseInline(para.trim()) });
    para = '';
  };
  for (const raw of md.split(/\r?\n/)) {
    const line = raw.trim();
    if (!line) flush();
    else if (/^(- |\* |• )/.test(line)) {
      flush();
      blocks.push({ kind: 'li', inlines: parseInline(line.slice(2).trim()) });
    } else para += (para ? ' ' : '') + line;
  }
  flush();
  return blocks;
}
