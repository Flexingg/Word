import { listZip, readZip } from '../zip';

/** Random access to a file's bytes. */
export interface Blob {
  readonly length: number;
  read(offset: number, size: number): Uint8Array;
}

export class BytesBlob implements Blob {
  constructor(private readonly bytes: Uint8Array) {}
  get length(): number {
    return this.bytes.length;
  }
  read(offset: number, size: number): Uint8Array {
    if (offset < 0 || offset + size > this.bytes.length) throw new Error('Read past the end of the file');
    return this.bytes.subarray(offset, offset + size);
  }
}

/** The files of a SWORD module, looked up by path relative to the module library root (case-insensitive). */
export interface SwordFiles {
  open(path: string): Blob | null;
  list(prefix: string): string[];
  readText(path: string): Uint8Array | null;
}

/** A SWORD zip: entries are inflated when first opened, so only the module's data files are ever in memory. */
export class ZipSwordFiles implements SwordFiles {
  private readonly byName = new Map<string, string>();
  private readonly opened = new Map<string, Uint8Array>();

  constructor(private readonly zip: Uint8Array) {
    for (const name of listZip(zip)) this.byName.set(name.toLowerCase().replace(/^\/+/, ''), name);
  }

  list(prefix: string): string[] {
    const p = prefix.toLowerCase();
    return [...this.byName.entries()].filter(([k]) => k.startsWith(p)).map(([, v]) => v);
  }

  private bytes(path: string): Uint8Array | null {
    const key = path.toLowerCase();
    const cached = this.opened.get(key);
    if (cached) return cached;
    const real = this.byName.get(key);
    if (real === undefined) return null;
    const out = readZip(this.zip, (n) => n === real)[real];
    if (!out) return null;
    this.opened.set(key, out);
    return out;
  }

  readText(path: string): Uint8Array | null {
    return this.bytes(path);
  }

  open(path: string): Blob | null {
    const b = this.bytes(path);
    return b ? new BytesBlob(b) : null;
  }
}
