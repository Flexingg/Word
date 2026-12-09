/**
 * Wire markup format for imported books, matching Android `core/modules/.../Markup.kt` (`Mk`).
 * Single private-use code points (\uE001..\uE007) carry block kinds and toggling inline styles.
 */

export const MK = {
  BOLD: '\uE001',
  ITALIC: '\uE002',
  SMALL_CAPS: '\uE003',
  SUPER: '\uE004',
  HEADING: '\uE005',
  SUBHEADING: '\uE006',
  POETRY: '\uE007',
  FIRST: '\uE000',
  LAST: '\uE0FF',
} as const;

export function isMarker(ch: string): boolean {
  if (!ch) return false;
  const code = ch.charCodeAt(0);
  return code >= 0xe000 && code <= 0xe0ff;
}

export type Style = 'bold' | 'italic' | 'smallCaps' | 'super';
export type BlockKind = 'paragraph' | 'heading' | 'subheading' | 'poetry';

export interface StyleSpan {
  start: number;
  end: number;
  style: Style;
}

export interface BookBlock {
  kind: BlockKind;
  text: string;
  spans: StyleSpan[];
}

const STYLE_OF: Record<string, Style> = {
  [MK.BOLD]: 'bold',
  [MK.ITALIC]: 'italic',
  [MK.SMALL_CAPS]: 'smallCaps',
  [MK.SUPER]: 'super',
};

/** Parses raw Mk wire text into non-blank styled blocks (1-indexed by callers as 1..N). */
export function parseBlocks(raw: string): BookBlock[] {
  const out: BookBlock[] = [];
  for (const line of raw.split('\n')) {
    let kind: BlockKind = 'paragraph';
    let rest = line;
    const first = line[0];
    if (first === MK.HEADING) {
      kind = 'heading';
      rest = line.slice(1);
    } else if (first === MK.SUBHEADING) {
      kind = 'subheading';
      rest = line.slice(1);
    } else if (first === MK.POETRY) {
      kind = 'poetry';
      rest = line.slice(1);
    }
    let text = '';
    const spans: StyleSpan[] = [];
    const openAt = new Map<Style, number>();
    for (let i = 0; i < rest.length; i++) {
      const c = rest[i]!;
      const style = STYLE_OF[c];
      if (!style) {
        if (!isMarker(c)) text += c;
      } else if (openAt.has(style)) {
        const from = openAt.get(style)!;
        openAt.delete(style);
        if (text.length > from) spans.push({ start: from, end: text.length, style });
      } else {
        openAt.set(style, text.length);
      }
    }
    for (const [style, from] of openAt) {
      if (text.length > from) spans.push({ start: from, end: text.length, style });
    }
    if (text.trim().length > 0) {
      out.push({ kind, text, spans });
    }
  }
  return out;
}

/** Plain text with all styling stripped and blocks separated by single spaces. */
export function plainTextFromMk(raw: string): string {
  return parseBlocks(raw)
    .map((b) => b.text)
    .join(' ');
}

/** Strips every PUA markup marker from arbitrary text. */
export function stripMk(s: string): string {
  let out = '';
  for (let i = 0; i < s.length; i++) {
    const c = s[i]!;
    if (!isMarker(c)) out += c;
  }
  return out;
}

/**
 * Builds Mk wire text. Collapses whitespace, drops empty blocks, and avoids emitting style markers
 * around spaces or empty runs — mirrors Android `MarkupBuilder`.
 */
export class MarkupBuilder {
  private out = '';
  private wanted = new Set<string>();
  private emitted = new Set<string>();
  private prefix: string | null = null;
  private blockHasText = false;
  private pendingSpace = false;

  text(s: string): void {
    for (let i = 0; i < s.length; i++) {
      const c = s[i]!;
      if (isMarker(c)) continue;
      if (/\s/.test(c) || c === '\u00A0') {
        if (this.blockHasText) this.pendingSpace = true;
      } else {
        if (!this.blockHasText) this.startText();
        this.closeStyles();
        if (this.pendingSpace) {
          this.out += ' ';
          this.pendingSpace = false;
        }
        this.openStyles();
        this.out += c;
      }
    }
  }

  style(marker: string, run?: () => void): void {
    if (run) {
      this.toggleStyle(marker);
      run();
      this.toggleStyle(marker);
    } else {
      this.toggleStyle(marker);
    }
  }

  private toggleStyle(marker: string): void {
    if (this.wanted.has(marker)) this.wanted.delete(marker);
    else this.wanted.add(marker);
  }

  block(kind: BlockKind = 'paragraph'): void {
    this.endBlock();
    switch (kind) {
      case 'paragraph':
        this.prefix = null;
        break;
      case 'heading':
        this.prefix = MK.HEADING;
        break;
      case 'subheading':
        this.prefix = MK.SUBHEADING;
        break;
      case 'poetry':
        this.prefix = MK.POETRY;
        break;
    }
  }

  get isEmpty(): boolean {
    return this.out.length === 0 && !this.blockHasText;
  }

  private startText(): void {
    if (this.prefix) this.out += this.prefix;
    this.blockHasText = true;
    this.pendingSpace = false;
  }

  private closeStyles(): void {
    for (const m of [...this.emitted]) {
      if (!this.wanted.has(m)) {
        this.out += m;
        this.emitted.delete(m);
      }
    }
  }

  private openStyles(): void {
    for (const m of this.wanted) {
      if (!this.emitted.has(m)) {
        this.emitted.add(m);
        this.out += m;
      }
    }
  }

  private endBlock(): void {
    if (!this.blockHasText) {
      this.pendingSpace = false;
      return;
    }
    for (const m of this.emitted) this.out += m;
    this.emitted.clear();
    this.out += '\n';
    this.blockHasText = false;
    this.pendingSpace = false;
    this.prefix = null;
  }

  build(): string {
    this.endBlock();
    return this.out.replace(/\n+$/, '');
  }
}

/** Splits an Mk text into chunks each <= maxChars on paragraph ('\n') boundaries. */
export function splitMkText(raw: string, maxChars = 180_000): string[] {
  if (raw.length <= maxChars) return [raw];
  const lines = raw.split('\n');
  const parts: string[] = [];
  let cur = '';
  for (const line of lines) {
    if (line.length > maxChars) {
      if (cur) {
        parts.push(cur);
        cur = '';
      }
      for (let i = 0; i < line.length; i += maxChars) {
        parts.push(line.slice(i, i + maxChars));
      }
      continue;
    }
    const nextLen = cur ? cur.length + 1 + line.length : line.length;
    if (nextLen > maxChars && cur) {
      parts.push(cur);
      cur = line;
    } else {
      cur = cur ? `${cur}\n${line}` : line;
    }
  }
  if (cur) parts.push(cur);
  return parts.length ? parts : [''];
}
