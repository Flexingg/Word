import { unzlibSync } from 'fflate';
import { KjvIndex } from '../canon';
import { ImportException, type ModuleType } from '../types';
import type { SwordFiles } from './files';

/** The SWORD verse-module drivers this reader understands. */
export interface SwordDriver {
  confName: string;
  type: ModuleType;
  compressed: boolean;
  wide: boolean;
}

export const SWORD_DRIVERS: readonly SwordDriver[] = [
  { confName: 'zText', type: 'BIBLE', compressed: true, wide: false },
  { confName: 'zCom', type: 'COMMENTARY', compressed: true, wide: false },
  { confName: 'zText4', type: 'BIBLE', compressed: true, wide: true },
  { confName: 'zCom4', type: 'COMMENTARY', compressed: true, wide: true },
  { confName: 'RawText', type: 'BIBLE', compressed: false, wide: false },
  { confName: 'RawCom', type: 'COMMENTARY', compressed: false, wide: false },
  { confName: 'RawText4', type: 'BIBLE', compressed: false, wide: true },
  { confName: 'RawCom4', type: 'COMMENTARY', compressed: false, wide: true },
];

export const swordDriverOf = (name: string): SwordDriver | undefined =>
  SWORD_DRIVERS.find((d) => d.confName.toLowerCase() === name.toLowerCase());

/** One non-empty slot of a testament: the verse it belongs to, the identity of its bytes, and the bytes. */
export interface SwordRecord {
  id: number;
  key: string;
  bytes: Uint8Array;
}

function inflate(packed: Uint8Array): Uint8Array {
  try {
    return unzlibSync(packed);
  } catch (e) {
    throw new ImportException('A compressed block in this module is damaged.', { cause: e });
  }
}

/**
 * Reads the verse records of a SWORD module in file order. Index records are little endian:
 * raw modules (`ot`, `ot.vss`): offset u32, size u16 (u32 for the "4" drivers);
 * compressed modules (`ot.bzv`, `ot.bzs`, `ot.bzz`): verse record = block number u32, offset in the unpacked block
 * u32, size u16 (u32); block record = offset in .bzz u32, packed size u32, unpacked size u32.
 * Port of Android `SwordReader.kt`.
 */
export class SwordReader {
  constructor(
    private readonly files: SwordFiles,
    private readonly dataPath: string,
    private readonly driver: SwordDriver,
  ) {}

  /** Streams every non-empty record of `testament` (1 = OT, 2 = NT); false when the module has no such file. */
  read(testament: 1 | 2, onRecord: (rec: SwordRecord) => void): boolean {
    const base = this.dataPath + (testament === 1 ? 'ot' : 'nt');
    return this.driver.compressed ? this.readCompressed(testament, base, onRecord) : this.readRaw(testament, base, onRecord);
  }

  private readRaw(testament: 1 | 2, base: string, onRecord: (rec: SwordRecord) => void): boolean {
    const index = this.files.open(`${base}.vss`);
    const data = this.files.open(base);
    if (!index || !data) return false;
    const recSize = this.driver.wide ? 8 : 6;
    const total = Math.floor(index.length / recSize);
    KjvIndex.walk(testament, (slot, id) => {
      if (slot >= total) return;
      const rec = index.read(slot * recSize, recSize);
      const v = new DataView(rec.buffer, rec.byteOffset, rec.byteLength);
      const offset = v.getUint32(0, true);
      const size = this.driver.wide ? v.getInt32(4, true) : v.getUint16(4, true);
      if (size > 0 && offset + size <= data.length) onRecord({ id, key: `${offset}:${size}`, bytes: data.read(offset, size) });
    });
    return true;
  }

  private readCompressed(testament: 1 | 2, base: string, onRecord: (rec: SwordRecord) => void): boolean {
    const verses = this.files.open(`${base}.bzv`);
    const blocks = this.files.open(`${base}.bzs`);
    const data = this.files.open(`${base}.bzz`);
    if (!verses || !blocks || !data) return false;
    const recSize = this.driver.wide ? 12 : 10;
    const total = Math.floor(verses.length / recSize);
    let cachedNumber = -1;
    let cached: Uint8Array = new Uint8Array(0);
    KjvIndex.walk(testament, (slot, id) => {
      if (slot >= total) return;
      const rec = verses.read(slot * recSize, recSize);
      const v = new DataView(rec.buffer, rec.byteOffset, rec.byteLength);
      const blockNumber = v.getUint32(0, true);
      const start = v.getInt32(4, true);
      const size = this.driver.wide ? v.getInt32(8, true) : v.getUint16(8, true);
      if (size <= 0) return;
      if (blockNumber !== cachedNumber) {
        const br = blocks.read(blockNumber * 12, 12);
        const b = new DataView(br.buffer, br.byteOffset, br.byteLength);
        const offset = b.getUint32(0, true);
        const packed = b.getInt32(4, true);
        cached = inflate(data.read(offset, packed));
        cachedNumber = blockNumber;
      }
      if (start < 0 || start + size > cached.length) return;
      onRecord({ id, key: `${blockNumber}:${start}:${size}`, bytes: cached.slice(start, start + size) });
    });
    return true;
  }
}
