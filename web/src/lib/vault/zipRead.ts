/** Minimal ZIP reader (stored and deflate, via `DecompressionStream`), so "Import zip" needs no dependency. */

export interface ZipEntry {
  /** Path inside the archive, `/` separated. */
  path: string;
  bytes: Uint8Array;
}

const MAX_ENTRY_BYTES = 8_000_000;
const MAX_ENTRIES = 50_000;

async function inflateRaw(data: Uint8Array): Promise<Uint8Array> {
  const ds = new DecompressionStream('deflate-raw');
  const w = ds.writable.getWriter();
  void w.write(data as unknown as BufferSource).then(() => w.close());
  return new Uint8Array(await new Response(ds.readable).arrayBuffer());
}

/** Reads the entries of `buf` for which `want(path)` is true (directories are skipped). Throws on a broken or zip64 archive. */
export async function readZip(buf: Uint8Array, want: (path: string) => boolean = () => true): Promise<ZipEntry[]> {
  const dv = new DataView(buf.buffer, buf.byteOffset, buf.byteLength);
  let eocd = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 22 - 65_535); i--) {
    if (dv.getUint32(i, true) === 0x06054b50) {
      eocd = i;
      break;
    }
  }
  if (eocd < 0) throw new Error('This is not a zip file');
  const count = dv.getUint16(eocd + 10, true);
  let p = dv.getUint32(eocd + 16, true);
  if (count === 0xffff || p === 0xffffffff) throw new Error('Zip64 archives are not supported');
  if (count > MAX_ENTRIES) throw new Error('The zip has too many files');
  const dec = new TextDecoder();
  const out: ZipEntry[] = [];
  for (let n = 0; n < count; n++) {
    if (dv.getUint32(p, true) !== 0x02014b50) throw new Error('The zip is damaged');
    const flags = dv.getUint16(p + 8, true);
    const method = dv.getUint16(p + 10, true);
    const csize = dv.getUint32(p + 20, true);
    const usize = dv.getUint32(p + 24, true);
    const nameLen = dv.getUint16(p + 28, true);
    const extraLen = dv.getUint16(p + 30, true);
    const commentLen = dv.getUint16(p + 32, true);
    const local = dv.getUint32(p + 42, true);
    const path = dec.decode(buf.subarray(p + 46, p + 46 + nameLen)).replace(/\\/g, '/');
    p += 46 + nameLen + extraLen + commentLen;
    if (path.endsWith('/') || !want(path) || usize > MAX_ENTRY_BYTES) continue;
    if (flags & 1) throw new Error('Encrypted zips are not supported');
    if (dv.getUint32(local, true) !== 0x04034b50) throw new Error('The zip is damaged');
    const start = local + 30 + dv.getUint16(local + 26, true) + dv.getUint16(local + 28, true);
    const raw = buf.subarray(start, start + csize);
    if (method === 0) out.push({ path, bytes: raw });
    else if (method === 8) out.push({ path, bytes: await inflateRaw(raw) });
    else throw new Error(`Unsupported zip compression (${method}) in ${path}`);
  }
  return out;
}
