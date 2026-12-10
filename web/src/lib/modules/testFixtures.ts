import { strToU8, zipSync, zlibSync } from 'fflate';
import { KjvIndex, OT_BOOKS, bookOf, vid } from './canon';

/**
 * Builds small SWORD modules (as zips) and other sample files in test code. Port of the Android test `Fixtures.kt`.
 * Used by the unit tests and the e2e specs, never by the app.
 */
export interface Span {
  start: number;
  end: number;
  text: string;
}

export const span = (start: number, text: string, end = start): Span => ({ start, end, text });
export const v = vid;

export function conf(name: string, driver: string, dataPath: string, extra: Record<string, string> = { CompressType: 'ZIP', BlockType: 'BOOK' }): string {
  let s = `[${name}]\nDescription=Test ${name}\nDataPath=${dataPath}\nModDrv=${driver}\nSourceType=OSIS\nEncoding=UTF-8\n`;
  s += 'Lang=en\nAbout=Line one\\par Line two \\u8212? done\nDistributionLicense=Public Domain\n';
  for (const [k, val] of Object.entries(extra)) s += `${k}=${val}\n`;
  return s;
}

/** The bytes of a SWORD verse module's data files for `spans`, keyed by file name. */
export function verseFiles(spans: Span[], compressed: boolean, wide = false): Record<string, Uint8Array> {
  const out: Record<string, Uint8Array> = {};
  for (const testament of [1, 2] as const) {
    const mine = spans.filter((s) => (bookOf(s.start) > OT_BOOKS) === (testament === 2));
    if (mine.length === 0) continue;
    const slotText = new Map<number, [number, number]>(); // slot to (offset, size) in the block
    const chunks: Uint8Array[] = [];
    let size = 0;
    for (const s of mine) {
      const bytes = strToU8(s.text);
      const offset = size;
      chunks.push(bytes);
      size += bytes.length;
      for (let id = s.start; id <= s.end; id++) {
        if (id % 1000 === 0) continue;
        const slot = KjvIndex.slotOf(id);
        if (slot >= 0) slotText.set(slot, [offset, bytes.length]);
      }
    }
    const block = new Uint8Array(size);
    let o = 0;
    for (const c of chunks) {
      block.set(c, o);
      o += c.length;
    }
    const name = testament === 1 ? 'ot' : 'nt';
    const slots = KjvIndex.slots(testament);
    const recSize = compressed ? (wide ? 12 : 10) : wide ? 8 : 6;
    const index = new DataView(new ArrayBuffer(slots * recSize));
    for (let slot = 0; slot < slots; slot++) {
      const [offset, len] = slotText.get(slot) ?? [0, 0];
      let p = slot * recSize;
      if (compressed) {
        index.setUint32(p, 0, true);
        p += 4;
      }
      index.setUint32(p, offset, true);
      p += 4;
      if (wide) index.setUint32(p, len, true);
      else index.setUint16(p, len, true);
    }
    if (compressed) {
      const packed = zlibSync(block);
      const bzs = new DataView(new ArrayBuffer(12));
      bzs.setUint32(0, 0, true);
      bzs.setUint32(4, packed.length, true);
      bzs.setUint32(8, block.length, true);
      out[`${name}.bzv`] = new Uint8Array(index.buffer);
      out[`${name}.bzs`] = new Uint8Array(bzs.buffer);
      out[`${name}.bzz`] = packed;
    } else {
      out[`${name}.vss`] = new Uint8Array(index.buffer);
      out[name] = block;
    }
  }
  return out;
}

export function zip(files: Record<string, Uint8Array | string>): Uint8Array {
  const entries: Record<string, Uint8Array> = {};
  for (const [k, val] of Object.entries(files)) entries[k] = typeof val === 'string' ? strToU8(val) : val;
  return zipSync(entries);
}

/** A SWORD module zip with the given driver and verse spans. */
export function swordZip(
  name: string,
  driver: string,
  spans: Span[],
  extra: Record<string, string> = { CompressType: 'ZIP', BlockType: 'BOOK' },
): Uint8Array {
  const d = driver.toLowerCase();
  const compressed = d.startsWith('z');
  const wide = d.endsWith('4');
  const dir = `modules/texts/${d}/${name.toLowerCase()}/`;
  const files: Record<string, Uint8Array | string> = {
    [`mods.d/${name.toLowerCase()}.conf`]: conf(name, driver, `./${dir}`, extra),
  };
  for (const [n, b] of Object.entries(verseFiles(spans, compressed, wide))) files[`${dir}${n}`] = b;
  return zip(files);
}
