import { Entities } from './markupConverter';

/**
 * A small streaming XML pull parser (no DOM in a Web Worker, and a whole-Bible OSIS file must not be built into a
 * tree). It yields start/end/text events like Android's XmlPullParser with namespaces off: element names keep their
 * prefix, a self-closing element yields a start followed by an end, comments, processing instructions and the
 * doctype are skipped, CDATA is text. Well-formedness is checked as far as nesting goes: a mismatched or unclosed
 * element throws XmlError. Unknown named entities are kept as typed (lenient, unlike Android).
 */
export class XmlError extends Error {
  constructor(message: string, readonly offset: number) {
    super(message);
    this.name = 'XmlError';
  }
}

export type XmlEvent =
  | { type: 'start'; name: string; attrs: Map<string, string> }
  | { type: 'end'; name: string }
  | { type: 'text'; text: string };

const ATTR = /([^\s=/>]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g;

function decodeText(s: string): string {
  return s.includes('&') ? s.replace(/&(#?\w+);/g, (m, body: string) => Entities.decode(body) ?? m) : s;
}

/** Calls `onEvent(event, offset)` for every event; `offset` is the position just after it in `xml`. */
export function parseXml(xml: string, onEvent: (e: XmlEvent, offset: number) => void): void {
  const stack: string[] = [];
  const n = xml.length;
  let i = 0;
  while (i < n) {
    const lt = xml.indexOf('<', i);
    const textEnd = lt < 0 ? n : lt;
    if (textEnd > i) {
      const text = decodeText(xml.slice(i, textEnd));
      if (stack.length > 0) onEvent({ type: 'text', text }, textEnd);
      else if (text.trim() !== '') throw new XmlError('text outside the root element', i);
    }
    if (lt < 0) break;
    i = lt;
    if (xml.startsWith('<!--', i)) {
      const e = xml.indexOf('-->', i + 4);
      if (e < 0) throw new XmlError('unterminated comment', i);
      i = e + 3;
    } else if (xml.startsWith('<![CDATA[', i)) {
      const e = xml.indexOf(']]>', i + 9);
      if (e < 0) throw new XmlError('unterminated CDATA section', i);
      if (stack.length > 0) onEvent({ type: 'text', text: xml.slice(i + 9, e) }, e + 3);
      i = e + 3;
    } else if (xml.startsWith('<?', i)) {
      const e = xml.indexOf('?>', i + 2);
      if (e < 0) throw new XmlError('unterminated processing instruction', i);
      i = e + 2;
    } else if (xml.startsWith('<!', i)) {
      // DOCTYPE, possibly with an internal subset in [ ... ].
      let depth = 0;
      let j = i + 2;
      for (; j < n; j++) {
        const c = xml[j];
        if (c === '[') depth++;
        else if (c === ']') depth--;
        else if (c === '>' && depth <= 0) break;
      }
      if (j >= n) throw new XmlError('unterminated declaration', i);
      i = j + 1;
    } else if (xml[i + 1] === '/') {
      const e = xml.indexOf('>', i + 2);
      if (e < 0) throw new XmlError('unterminated end tag', i);
      const name = xml.slice(i + 2, e).trim();
      const open = stack.pop();
      if (open !== name) throw new XmlError(`end tag </${name}> does not match <${open ?? 'nothing'}>`, i);
      i = e + 1;
      onEvent({ type: 'end', name }, i);
    } else {
      // Start tag: find the closing '>' outside quoted attribute values.
      let j = i + 1;
      let quote = '';
      for (; j < n; j++) {
        const c = xml[j]!;
        if (quote) {
          if (c === quote) quote = '';
        } else if (c === '"' || c === "'") quote = c;
        else if (c === '>') break;
      }
      if (j >= n) throw new XmlError('unterminated start tag', i);
      let body = xml.slice(i + 1, j);
      const selfClosing = body.endsWith('/');
      if (selfClosing) body = body.slice(0, -1);
      const ws = body.search(/\s/);
      const name = ws < 0 ? body : body.slice(0, ws);
      if (!name) throw new XmlError('element without a name', i);
      const attrs = new Map<string, string>();
      if (ws >= 0) for (const m of body.slice(ws).matchAll(ATTR)) attrs.set(m[1]!, decodeText(m[2] ?? m[3] ?? ''));
      i = j + 1;
      onEvent({ type: 'start', name, attrs }, i);
      if (selfClosing) onEvent({ type: 'end', name }, i);
      else stack.push(name);
    }
  }
  if (stack.length > 0) throw new XmlError(`unclosed element <${stack[stack.length - 1]}>`, n);
}
