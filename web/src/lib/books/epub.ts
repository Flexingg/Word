/**
 * Pure-TS EPUB 2/3 importer using `fflate` (works in both browser and Node Vitest).
 * Rejects DRM-encrypted EPUBs, extracts OPF metadata, spine order, NCX/nav titles,
 * and converts XHTML chapters into Mk wire markup.
 */
import { unzipSync } from 'fflate';
import { MK, MarkupBuilder, splitMkText } from './markup';
import { bookIdOf, computeContentHash } from './refs';
import type { BookChapter, BookTocEntry, ParsedBook } from './txt';

const decoder = new TextDecoder('utf-8');

function decodeUtf8(bytes: Uint8Array): string {
  return decoder.decode(bytes).replace(/^\uFEFF/, '');
}

function parentDir(path: string): string {
  const i = path.lastIndexOf('/');
  return i >= 0 ? path.slice(0, i) : '';
}

function normalizeZipPath(raw: string): string | null {
  const parts: string[] = [];
  for (const seg of raw.replace(/\\/g, '/').split('/')) {
    if (!seg || seg === '.') continue;
    if (seg === '..') {
      if (parts.length === 0) return null;
      parts.pop();
    } else {
      parts.push(seg);
    }
  }
  return parts.join('/');
}

function resolveRelative(baseDir: string, href: string): string | null {
  const clean = href.split('#')[0]!.split('?')[0]!;
  if (!clean || clean.includes('://') || clean.toLowerCase().startsWith('mailto:')) return null;
  let decoded = clean;
  try {
    decoded = decodeURIComponent(clean);
  } catch {
    /* keep raw */
  }
  const combined = !baseDir || decoded.startsWith('/') ? decoded : `${baseDir}/${decoded}`;
  return normalizeZipPath(combined);
}

const NAMED_ENTITIES: Record<string, string> = {
  amp: '&',
  lt: '<',
  gt: '>',
  quot: '"',
  apos: "'",
  nbsp: ' ',
  mdash: '—',
  ndash: '–',
  hellip: '…',
  lsquo: '‘',
  rsquo: '’',
  ldquo: '“',
  rdquo: '”',
  copy: '©',
  reg: '®',
  trade: '™',
  sect: '§',
  para: '¶',
};

export function decodeEntities(s: string): string {
  return s.replace(/&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);/g, (m, ent: string) => {
    if (ent.startsWith('#x') || ent.startsWith('#X')) {
      const code = Number.parseInt(ent.slice(2), 16);
      return Number.isFinite(code) ? String.fromCodePoint(code) : m;
    }
    if (ent.startsWith('#')) {
      const code = Number.parseInt(ent.slice(1), 10);
      return Number.isFinite(code) ? String.fromCodePoint(code) : m;
    }
    return NAMED_ENTITIES[ent] ?? m;
  });
}

function parseAttrs(raw: string): Record<string, string> {
  const out: Record<string, string> = {};
  for (const m of raw.matchAll(/([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g)) {
    out[m[1]!.toLowerCase()] = decodeEntities(m[2] ?? m[3] ?? '');
  }
  return out;
}

function firstTagText(xml: string, localName: string): string {
  const re = new RegExp(`<(?:[\\w-]+:)?${localName}\\b[^>]*>([\\s\\S]*?)<\\/(?:[\\w-]+:)?${localName}>`, 'i');
  const m = re.exec(xml);
  if (!m) return '';
  return decodeEntities(m[1]!.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim());
}

function hasDrmEncryption(entries: Record<string, Uint8Array>): boolean {
  const encBytes = entries['META-INF/encryption.xml'];
  if (!encBytes) return false;
  const xml = decodeUtf8(encBytes);
  // Check for EncryptedData referencing non-font resources (font obfuscation is benign).
  const blocks = xml.match(/<(?:\w+:)?EncryptedData\b[\s\S]*?<\/(?:\w+:)?EncryptedData>/gi) ?? [];
  for (const block of blocks) {
    const uriMatch = /URI\s*=\s*["']([^"']+)["']/i.exec(block);
    const uri = (uriMatch?.[1] ?? '').toLowerCase();
    const isFont = /\.(ttf|otf|woff|woff2)$/i.test(uri) || /font-mangling|idpf\.org\/2008\/embedding|adobe\.com\/pdf\/enc/i.test(block);
    if (!isFont) return true;
  }
  return false;
}

function parseNcxTitles(xml: string, ncxDir: string): Map<string, string> {
  const map = new Map<string, string>();
  const re = /<(?:\w+:)?navPoint\b[\s\S]*?<(?:\w+:)?navLabel\b[\s\S]*?<(?:\w+:)?text[^>]*>([\s\S]*?)<\/(?:\w+:)?text>[\s\S]*?<(?:\w+:)?content\b([^>]*?)\/?\s*>/gi;
  for (const m of xml.matchAll(re)) {
    const label = decodeEntities(m[1]!.replace(/<[^>]+>/g, '').replace(/\s+/g, ' ').trim());
    const attrs = parseAttrs(m[2] ?? '');
    const src = attrs.src;
    if (!label || !src) continue;
    const path = resolveRelative(ncxDir, src);
    if (path && !map.has(path)) map.set(path, label);
  }
  return map;
}

function parseNavTitles(html: string, navDir: string): Map<string, string> {
  const map = new Map<string, string>();
  const navMatch = /<nav\b[^>]*epub:type\s*=\s*["'][^"']*toc[^"']*["'][^>]*>([\s\S]*?)<\/nav>/i.exec(html);
  const scope = navMatch ? navMatch[1]! : html;
  for (const m of scope.matchAll(/<a\b([^>]*)>([\s\S]*?)<\/a>/gi)) {
    const attrs = parseAttrs(m[1] ?? '');
    const href = attrs.href;
    const label = decodeEntities(m[2]!.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim());
    if (!href || !label) continue;
    const path = resolveRelative(navDir, href);
    if (path && !map.has(path)) map.set(path, label);
  }
  return map;
}

const SKIP_TAGS = new Set(['script', 'style', 'head', 'title', 'svg', 'noscript']);
const BLOCK_TAGS = new Set(['p', 'div', 'li', 'dt', 'dd', 'tr', 'section', 'article', 'aside', 'header', 'footer', 'figure', 'figcaption']);
const HEADING_TAGS = new Set(['h1', 'h2', 'h3']);
const SUBHEADING_TAGS = new Set(['h4', 'h5', 'h6']);
const POETRY_TAGS = new Set(['blockquote', 'pre']);
const INLINE_STYLE: Record<string, string> = {
  b: MK.BOLD,
  strong: MK.BOLD,
  i: MK.ITALIC,
  em: MK.ITALIC,
  cite: MK.ITALIC,
  sup: MK.SUPER,
  small: MK.SMALL_CAPS,
};

/** Converts an XHTML chapter document into Mk wire text and extracts its first heading if any. */
export function xhtmlToMk(html: string): { title: string; text: string } {
  const bodyMatch = /<body\b[^>]*>([\s\S]*?)<\/body>/i.exec(html);
  const src = (bodyMatch ? bodyMatch[1]! : html).replace(/<!--[\s\S]*?-->/g, '');
  const titleMatch = /<h[1-3]\b[^>]*>([\s\S]*?)<\/h[1-3]>/i.exec(src);
  const extractedTitle = titleMatch ? decodeEntities(titleMatch[1]!.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim()) : '';

  const b = new MarkupBuilder();
  const skipStack: string[] = [];
  const styleStack: string[] = [];

  const tokenRe = /<(\/)?([a-zA-Z][\w:-]*)([^>]*?)(\/)?>|([^<]+)/g;
  for (const m of src.matchAll(tokenRe)) {
    const textChunk = m[5];
    if (textChunk !== undefined) {
      if (skipStack.length === 0) b.text(decodeEntities(textChunk));
      continue;
    }
    const isClose = Boolean(m[1]);
    const rawName = m[2]!.toLowerCase();
    const tag = rawName.includes(':') ? rawName.split(':').pop()! : rawName;
    const isSelfClose = Boolean(m[4]);

    if (SKIP_TAGS.has(tag)) {
      if (isClose) {
        if (skipStack[skipStack.length - 1] === tag) skipStack.pop();
      } else if (!isSelfClose) {
        skipStack.push(tag);
      }
      continue;
    }
    if (skipStack.length > 0) continue;

    if (tag === 'br') {
      b.block('paragraph');
      continue;
    }

    const styleMarker = INLINE_STYLE[tag];
    if (styleMarker) {
      if (!isSelfClose) {
        if (!isClose) {
          styleStack.push(styleMarker);
          b.style(styleMarker);
        } else {
          const idx = styleStack.lastIndexOf(styleMarker);
          if (idx >= 0) {
            styleStack.splice(idx, 1);
            b.style(styleMarker);
          }
        }
      }
      continue;
    }

    if (HEADING_TAGS.has(tag)) {
      if (!isClose) b.block('heading');
      else b.block('paragraph');
    } else if (SUBHEADING_TAGS.has(tag)) {
      if (!isClose) b.block('subheading');
      else b.block('paragraph');
    } else if (POETRY_TAGS.has(tag)) {
      if (!isClose) b.block('poetry');
      else b.block('paragraph');
    } else if (BLOCK_TAGS.has(tag)) {
      b.block('paragraph');
    }
  }

  return { title: extractedTitle, text: b.build() };
}

export async function parseEpubBook(bytes: Uint8Array, filename: string): Promise<ParsedBook> {
  let entries: Record<string, Uint8Array>;
  try {
    entries = unzipSync(bytes);
  } catch {
    throw new Error('Could not open this EPUB archive.');
  }

  if (hasDrmEncryption(entries)) {
    throw new Error('This EPUB is DRM-encrypted and cannot be imported.');
  }

  const containerBytes = entries['META-INF/container.xml'];
  if (!containerBytes) {
    throw new Error('Invalid EPUB: missing META-INF/container.xml.');
  }
  const containerXml = decodeUtf8(containerBytes);
  const rootfileMatch = /full-path\s*=\s*["']([^"']+)["']/i.exec(containerXml);
  const opfPath = rootfileMatch ? normalizeZipPath(rootfileMatch[1]!) : null;
  if (!opfPath || !entries[opfPath]) {
    throw new Error('Invalid EPUB: OPF package document not found.');
  }

  const opfXml = decodeUtf8(entries[opfPath]!);
  const opfDir = parentDir(opfPath);

  const fallbackTitle = filename.replace(/\.[^.]+$/, '').trim() || 'Book';
  const title = (firstTagText(opfXml, 'title') || fallbackTitle).slice(0, 200);
  const author = firstTagText(opfXml, 'creator').slice(0, 200);
  const language = (firstTagText(opfXml, 'language') || 'en').slice(0, 32);
  const description = firstTagText(opfXml, 'description');

  // Manifest items
  const manifest = new Map<string, { href: string; mediaType: string; properties: string }>();
  for (const m of opfXml.matchAll(/<(?:\w+:)?item\b([^>]*?)\/?\s*>/gi)) {
    const attrs = parseAttrs(m[1] ?? '');
    if (attrs.id && attrs.href) {
      manifest.set(attrs.id, {
        href: attrs.href,
        mediaType: attrs['media-type'] ?? '',
        properties: attrs.properties ?? '',
      });
    }
  }

  // TOC titles from EPUB3 nav or EPUB2 NCX
  let tocTitles = new Map<string, string>();
  for (const item of manifest.values()) {
    if (item.properties.split(/\s+/).includes('nav')) {
      const navPath = resolveRelative(opfDir, item.href);
      if (navPath && entries[navPath]) {
        tocTitles = parseNavTitles(decodeUtf8(entries[navPath]!), parentDir(navPath));
        break;
      }
    }
  }
  if (tocTitles.size === 0) {
    for (const item of manifest.values()) {
      if (item.mediaType === 'application/x-dtbncx+xml' || item.href.toLowerCase().endsWith('.ncx')) {
        const ncxPath = resolveRelative(opfDir, item.href);
        if (ncxPath && entries[ncxPath]) {
          tocTitles = parseNcxTitles(decodeUtf8(entries[ncxPath]!), parentDir(ncxPath));
          break;
        }
      }
    }
  }

  // Spine order
  const spineIds: string[] = [];
  for (const m of opfXml.matchAll(/<(?:\w+:)?itemref\b([^>]*?)\/?\s*>/gi)) {
    const attrs = parseAttrs(m[1] ?? '');
    if (attrs.idref && attrs.linear !== 'no') spineIds.push(attrs.idref);
  }

  const rawChapters: { level: number; title: string; text: string }[] = [];
  for (const idref of spineIds) {
    const item = manifest.get(idref);
    if (!item) continue;
    const path = resolveRelative(opfDir, item.href);
    if (!path || !entries[path]) continue;
    const html = decodeUtf8(entries[path]!);
    const parsed = xhtmlToMk(html);
    if (!parsed.text) continue;
    const chTitle = (tocTitles.get(path) || parsed.title || `Section ${rawChapters.length + 1}`).slice(0, 200);
    const chunks = splitMkText(parsed.text, 180_000);
    chunks.forEach((chunk, i) => {
      rawChapters.push({
        level: 1,
        title: chunks.length > 1 ? `${chTitle} (${i + 1}/${chunks.length})`.slice(0, 200) : chTitle,
        text: chunk,
      });
    });
  }

  if (rawChapters.length === 0) {
    throw new Error('This EPUB contained no readable chapters.');
  }

  const chapters: BookChapter[] = rawChapters.map((c, idx) => ({ idx, ...c }));
  const toc: BookTocEntry[] = chapters.map((c) => ({ idx: c.idx, level: c.level, title: c.title }));
  const contentHash = await computeContentHash(chapters);
  const about = (description || `${author ? `By ${author}. ` : ''}Imported from ${filename}.`).slice(0, 4000);

  return {
    id: bookIdOf(title, filename),
    title,
    author,
    language,
    about,
    format: 'epub',
    contentHash,
    toc,
    chapters,
  };
}
