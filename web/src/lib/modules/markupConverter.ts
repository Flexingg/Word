import { MK, MarkupBuilder, type BlockKind } from '../books/markup';

/**
 * Turns the tag soup of Bible sources (OSIS, ThML, GBF, a little HTML) into Mk markup. It is a lenient scanner,
 * not an XML parser: SWORD stores fragments (a verse is rarely well-formed on its own), so unknown tags are dropped
 * and their content kept, and unbalanced tags do no harm. Notes (footnotes, variant readings) are left out.
 * Port of Android `MarkupConverter.kt`.
 */
export type MarkupFormat = 'OSIS' | 'THML' | 'GBF' | 'PLAIN';

export function formatOf(sourceType: string): MarkupFormat {
  switch (sourceType.toUpperCase()) {
    case 'OSIS':
      return 'OSIS';
    case 'THML':
      return 'THML';
    case 'GBF':
      return 'GBF';
    default:
      return 'PLAIN';
  }
}

const NAMED: Record<string, string> = {
  amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ',
  mdash: '—', ndash: '–', lsquo: '‘', rsquo: '’', ldquo: '“',
  rdquo: '”', hellip: '…', eacute: 'é', egrave: 'è', agrave: 'à',
  aacute: 'á', iacute: 'í', oacute: 'ó', uacute: 'ú', ouml: 'ö',
  uuml: 'ü', auml: 'ä', ccedil: 'ç', ntilde: 'ñ', para: '¶',
  sect: '§', middot: '·', deg: '°', frac12: '½', thinsp: ' ',
};

export const Entities = {
  /** The text an entity body (the part between `&` and `;`) stands for, or null when unknown. */
  decode(body: string): string | null {
    if (body.startsWith('#')) {
      const hex = body.startsWith('#x') || body.startsWith('#X');
      const digits = hex ? body.slice(2) : body.slice(1);
      if (!(hex ? /^[0-9a-fA-F]+$/ : /^[0-9]+$/).test(digits)) return null;
      const code = parseInt(digits, hex ? 16 : 10);
      return code >= 1 && code <= 0x10ffff ? String.fromCodePoint(code) : null;
    }
    return Object.prototype.hasOwnProperty.call(NAMED, body) ? NAMED[body]! : null;
  },

  decodeAll(s: string): string {
    if (!s.includes('&')) return s;
    return s.replace(/&([#\w]+);/g, (m, body: string) => Entities.decode(body) ?? m);
  },
};

const NOTE_TAGS = new Set(['note', 'rdg', 'figure', 'head', 'script', 'style', 'header']);
const PARAGRAPH_TYPES = new Set(['x-p', 'paragraph']);
/** OSIS title types that repeat the book name and add nothing inside an entry. */
const RUNNING_TITLES = new Set(['x-ms', 'runningHead']);

const ATTR = /([A-Za-z_:][-\w:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)')/g;

class Tag {
  constructor(
    readonly rawName: string,
    readonly closing: boolean,
    readonly selfClosing: boolean,
    private readonly attrs: ReadonlyMap<string, string>,
  ) {}
  get name(): string {
    return this.rawName.toLowerCase();
  }
  attr(key: string): string | undefined {
    return this.attrs.get(key);
  }
  /** OSIS milestone-style `<div sID=.../>` or `<div eID=.../>` marks a boundary, not a block. */
  isMilestone(): boolean {
    return this.selfClosing || this.attrs.has('eID') || this.attrs.has('sID');
  }

  static parse(body: string, caseSensitive: boolean): Tag {
    let s = body.trim();
    const closing = s.startsWith('/');
    if (closing) s = s.slice(1).trim();
    const selfClosing = s.endsWith('/');
    if (selfClosing) s = s.slice(0, -1).trim();
    const ws = s.search(/\s/);
    const nameEnd = ws < 0 ? s.length : ws;
    const raw = s.slice(0, nameEnd);
    const attrs = new Map<string, string>();
    if (nameEnd < s.length) {
      for (const m of s.slice(nameEnd).matchAll(ATTR)) {
        const k = m[1]!;
        const key = caseSensitive || k === 'sID' || k === 'eID' ? k : k.toLowerCase();
        attrs.set(key, Entities.decodeAll(m[2] || m[3] || ''));
      }
    }
    return new Tag(raw, closing, selfClosing, attrs);
  }
}

/** What to skip: from a start tag to its end (a matching close for markup, the lower case twin for GBF). */
class Skip {
  private readonly rawName: string;
  private readonly name: string;
  private depth = 1;
  constructor(start: Tag, private readonly gbf: boolean) {
    this.rawName = start.rawName;
    this.name = start.name;
  }
  ends(tag: Tag): boolean {
    if (this.gbf) return tag.rawName === this.rawName.slice(0, 1) + this.rawName.slice(1).toLowerCase();
    if (tag.name !== this.name) return false;
    if (!tag.closing) {
      if (!tag.selfClosing) this.depth++;
      return false;
    }
    return --this.depth === 0;
  }
}

const isLetter = (c: string): boolean => /\p{L}/u.test(c);

export class MarkupConverter {
  constructor(private readonly format: MarkupFormat) {}

  convert(raw: string): string {
    const b = new MarkupBuilder();
    let skip: Skip | null = null;
    let i = 0;
    const n = raw.length;
    while (i < n) {
      const c = raw[i]!;
      if (c === '<') {
        const end = findTagEnd(raw, i);
        if (end > 0) {
          const tag = Tag.parse(raw.slice(i + 1, end), this.format === 'GBF');
          i = end + 1;
          if (skip) {
            if (skip.ends(tag)) skip = null;
            continue;
          }
          if (this.apply(tag, b) && !tag.selfClosing) skip = new Skip(tag, this.format === 'GBF');
          continue;
        }
      }
      if (skip) {
        i++;
        continue;
      }
      if (c === '&') {
        const semi = raw.indexOf(';', i);
        if (semi >= i + 2 && semi <= i + 10) {
          const decoded = Entities.decode(raw.slice(i + 1, semi));
          if (decoded !== null) {
            b.text(decoded);
            i = semi + 1;
            continue;
          }
        }
      }
      // Copy the plain run up to the next tag or entity in one go.
      let j = i + 1;
      while (j < n && raw[j] !== '<' && raw[j] !== '&') j++;
      b.text(raw.slice(i, j));
      i = j;
    }
    return b.build();
  }

  /**
   * Applies one element event of an XML parser (OSIS, ThML) to `b`: `name` opened or, when `closing`, ended, with
   * its `attrs`. Returns true when the element's content is to be skipped (a note, say) until it ends.
   */
  applyElement(name: string, closing: boolean, attrs: ReadonlyMap<string, string> | Record<string, string>, b: MarkupBuilder): boolean {
    const map = attrs instanceof Map ? attrs : new Map(Object.entries(attrs));
    return this.applyMarkup(new Tag(name, closing, false, map), b);
  }

  private apply(tag: Tag, b: MarkupBuilder): boolean {
    return this.format === 'GBF' ? this.applyGbf(tag, b) : this.applyMarkup(tag, b);
  }

  private applyMarkup(tag: Tag, b: MarkupBuilder): boolean {
    if (tag.closing && NOTE_TAGS.has(tag.name)) return false;
    const name = tag.name;
    if (NOTE_TAGS.has(name)) return true;
    switch (name) {
      case 'p': case 'lg': case 'br': case 'lb': case 'list': case 'ul': case 'ol': case 'tr': case 'blockquote':
        b.block();
        break;
      case 'div':
        if (!tag.isMilestone() || PARAGRAPH_TYPES.has(tag.attr('type') ?? '')) b.block();
        break;
      case 'l':
        b.block(tag.closing ? 'paragraph' : 'poetry');
        break;
      case 'li': case 'item':
        b.block();
        break;
      case 'title': case 'h1': case 'h2': case 'h3': case 'h4': case 'h5': case 'h6': {
        if (name === 'title' && !tag.closing && RUNNING_TITLES.has(tag.attr('type') ?? '')) return true;
        const kind: BlockKind = tag.closing ? 'paragraph' : name === 'h4' || name === 'h5' || name === 'h6' ? 'subheading' : 'heading';
        b.block(kind);
        break;
      }
      case 'b': case 'strong':
        b.style(MK.BOLD);
        break;
      case 'i': case 'em': case 'emph': case 'foreign': case 'cite':
        b.style(MK.ITALIC);
        break;
      case 'transchange':
        if (this.format === 'OSIS') b.style(MK.ITALIC);
        break;
      case 'sc': case 'divinename':
        b.style(MK.SMALL_CAPS);
        break;
      case 'sup':
        b.style(MK.SUPER);
        break;
      case 'hi':
        switch (tag.attr('type')?.toLowerCase()) {
          case 'bold': b.style(MK.BOLD); break;
          case 'italic': case 'emphasis': b.style(MK.ITALIC); break;
          case 'small-caps': b.style(MK.SMALL_CAPS); break;
          case 'super': b.style(MK.SUPER); break;
        }
        break;
    }
    return false;
  }

  /** GBF: two-letter tags, an upper case one opens and the matching lower case one closes. */
  private applyGbf(tag: Tag, b: MarkupBuilder): boolean {
    switch (tag.rawName) {
      case 'FI': case 'Fi': b.style(MK.ITALIC); break;
      case 'FB': case 'Fb': b.style(MK.BOLD); break;
      case 'FS': case 'Fs': b.style(MK.SUPER); break;
      case 'CM': case 'CL': case 'PP': case 'PI': case 'BA': case 'BB': b.block(); break;
      case 'TS': case 'TS1': case 'TS2': case 'TS3': b.block('heading'); break;
      case 'Ts': b.block(); break;
      case 'RF': case 'RX': return true; // footnotes and cross references, up to <Rf> / <Rx>
    }
    return false;
  }
}

/** Index of the `>` closing the tag that starts at `from`, honouring quoted attribute values; -1 if none. */
function findTagEnd(s: string, from: number): number {
  let quote = '';
  let i = from + 1;
  if (i >= s.length || !(isLetter(s[i]!) || s[i] === '/' || s[i] === '!' || s[i] === '?')) return -1;
  while (i < s.length) {
    const c = s[i]!;
    if (quote) {
      if (c === quote) quote = '';
    } else if (c === '"' || c === "'") quote = c;
    else if (c === '>') return i;
    i++;
  }
  return -1;
}
