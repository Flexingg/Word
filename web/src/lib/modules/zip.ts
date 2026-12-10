import { unzipSync, type Unzipped } from 'fflate';

/** Names of the files (not directories) in a zip, in archive order, without inflating anything. */
export function listZip(data: Uint8Array): string[] {
  const names: string[] = [];
  unzipSync(data, {
    filter: (f) => {
      if (!f.name.endsWith('/')) names.push(f.name);
      return false;
    },
  });
  return names;
}

/** Inflates only the entries `wanted` accepts. */
export function readZip(data: Uint8Array, wanted: (name: string) => boolean): Unzipped {
  return unzipSync(data, { filter: (f) => !f.name.endsWith('/') && wanted(f.name) });
}
