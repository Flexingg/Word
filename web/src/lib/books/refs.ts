/**
 * Scripture reference scanning, book id / content hash derivation, and `[[book:...]]` wikilink parsing.
 */
import { findReferences, refRange } from '../bible';
import { parseBlocks } from './markup';

export interface BookScriptureRef {
  bookId: string;
  sectionIdx: number;
  /** 1-based paragraph index matching Android `block_idx`. */
  blockIdx: number;
  startOff: number;
  endOff: number;
  verseStart: number;
  verseEnd: number;
}

export interface BookWikilinkRef {
  bookId: string;
  section: number;
  start?: number;
  end?: number;
}

/** Scans a single section's Mk text for Scripture citations, returning 1-based block indices. */
export function scanSectionRefs(bookId: string, sectionIdx: number, rawMk: string): BookScriptureRef[] {
  const blocks = parseBlocks(rawMk);
  const out: BookScriptureRef[] = [];
  blocks.forEach((b, i) => {
    const blockIdx = i + 1;
    for (const found of findReferences(b.text)) {
      const range = refRange(found.ref);
      out.push({
        bookId,
        sectionIdx,
        blockIdx,
        startOff: found.start,
        endOff: found.end,
        verseStart: range.start,
        verseEnd: range.end,
      });
    }
  });
  return out;
}

/** Derives a canonical book id matching Android `EpubImporter.idOf`. */
export function bookIdOf(title: string, displayName: string): string {
  const fallback = displayName.replace(/\.[^.]+$/, '');
  const base = (title.trim() || fallback)
    .toLowerCase()
    .replace(/[^a-z0-9_-]+/g, '_')
    .replace(/^_+|_+$/g, '');
  return (base || 'book').slice(0, 64);
}

/**
 * Parses `book:<id>/<section>[:<start>[-<end>]]` wikilink targets.
 * Returns undefined if `target` is not a book wikilink.
 */
export function parseBookWikilink(target: string): BookWikilinkRef | undefined {
  const m = /^book:([A-Za-z0-9_-]{1,128})\/(\d+)(?::(\d+)(?:-(\d+))?)?$/.exec(target.trim());
  if (!m) return undefined;
  const bookId = m[1]!;
  const section = Number.parseInt(m[2]!, 10);
  if (!Number.isFinite(section) || section < 0) return undefined;
  const start = m[3] !== undefined ? Number.parseInt(m[3], 10) : undefined;
  const endRaw = m[4] !== undefined ? Number.parseInt(m[4], 10) : undefined;
  const end = start !== undefined && endRaw !== undefined && endRaw >= start ? endRaw : start;
  return {
    bookId,
    section,
    ...(start !== undefined ? { start } : {}),
    ...(end !== undefined ? { end } : {}),
  };
}

/** Computes SHA-256 hex digest over sections matching Android `EpubImporter`/`MarkdownImporter`. */
export async function computeContentHash(sections: readonly { title: string; text: string }[]): Promise<string> {
  const encoder = new TextEncoder();
  const chunks: Uint8Array[] = [];
  let total = 0;
  for (const s of sections) {
    const bytes = encoder.encode(`${s.title}\n${s.text}\n`);
    chunks.push(bytes);
    total += bytes.length;
  }
  const combined = new Uint8Array(total);
  let off = 0;
  for (const c of chunks) {
    combined.set(c, off);
    off += c.length;
  }
  if (typeof globalThis.crypto !== 'undefined' && globalThis.crypto.subtle) {
    const digest = await globalThis.crypto.subtle.digest('SHA-256', combined);
    return toHex(new Uint8Array(digest));
  }
  return toHex(sha256Fallback(combined));
}

function toHex(bytes: Uint8Array): string {
  let out = '';
  for (let i = 0; i < bytes.length; i++) {
    out += bytes[i]!.toString(16).padStart(2, '0');
  }
  return out;
}

const K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
]);

function sha256Fallback(data: Uint8Array): Uint8Array {
  let h0 = 0x6a09e667;
  let h1 = 0xbb67ae85;
  let h2 = 0x3c6ef372;
  let h3 = 0xa54ff53a;
  let h4 = 0x510e527f;
  let h5 = 0x9b05688c;
  let h6 = 0x1f83d9ab;
  let h7 = 0x5be0cd19;

  const bitLen = data.length * 8;
  const paddedLen = Math.ceil((data.length + 9) / 64) * 64;
  const buf = new Uint8Array(paddedLen);
  buf.set(data);
  buf[data.length] = 0x80;
  const view = new DataView(buf.buffer);
  view.setUint32(paddedLen - 8, Math.floor(bitLen / 0x100000000), false);
  view.setUint32(paddedLen - 4, bitLen >>> 0, false);

  const w = new Uint32Array(64);
  for (let off = 0; off < paddedLen; off += 64) {
    for (let i = 0; i < 16; i++) w[i] = view.getUint32(off + i * 4, false);
    for (let i = 16; i < 64; i++) {
      const s0 = ((w[i - 15]! >>> 7) | (w[i - 15]! << 25)) ^ ((w[i - 15]! >>> 18) | (w[i - 15]! << 14)) ^ (w[i - 15]! >>> 3);
      const s1 = ((w[i - 2]! >>> 17) | (w[i - 2]! << 15)) ^ ((w[i - 2]! >>> 19) | (w[i - 2]! << 13)) ^ (w[i - 2]! >>> 10);
      w[i] = (w[i - 16]! + s0 + w[i - 7]! + s1) >>> 0;
    }
    let a = h0;
    let b = h1;
    let c = h2;
    let d = h3;
    let e = h4;
    let f = h5;
    let g = h6;
    let h = h7;
    for (let i = 0; i < 64; i++) {
      const S1 = ((e >>> 6) | (e << 26)) ^ ((e >>> 11) | (e << 21)) ^ ((e >>> 25) | (e << 7));
      const ch = (e & f) ^ (~e & g);
      const t1 = (h + S1 + ch + K[i]! + w[i]!) >>> 0;
      const S0 = ((a >>> 2) | (a << 30)) ^ ((a >>> 13) | (a << 19)) ^ ((a >>> 22) | (a << 10));
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const t2 = (S0 + maj) >>> 0;
      h = g;
      g = f;
      f = e;
      e = (d + t1) >>> 0;
      d = c;
      c = b;
      b = a;
      a = (t1 + t2) >>> 0;
    }
    h0 = (h0 + a) >>> 0;
    h1 = (h1 + b) >>> 0;
    h2 = (h2 + c) >>> 0;
    h3 = (h3 + d) >>> 0;
    h4 = (h4 + e) >>> 0;
    h5 = (h5 + f) >>> 0;
    h6 = (h6 + g) >>> 0;
    h7 = (h7 + h) >>> 0;
  }

  const out = new Uint8Array(32);
  const outView = new DataView(out.buffer);
  [h0, h1, h2, h3, h4, h5, h6, h7].forEach((v, i) => outView.setUint32(i * 4, v, false));
  return out;
}
