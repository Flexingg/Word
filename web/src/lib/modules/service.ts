/**
 * The import / export operations, free of any Worker plumbing: `modules.worker.ts` runs them off the main thread, and
 * tests (or a browser without module workers) call them directly. Port of the import/export half of Android
 * `ModuleRepository.kt`.
 */
import { unzipSync, zipSync, strToU8, strFromU8 } from 'fflate';
import { importSource } from './importers';
import { ModuleWriter, installModule, listSources } from './store';
import { ImportException, extensionOf, type ModuleInfo, type Progress } from './types';

/** Parsing is most of the work (0 to this), writing to the database is the rest. */
const PARSE_SHARE = 0.8;

/** Imports one file. An installed module with the same id is replaced. Throws ImportException with a readable reason. */
export async function importFile(name: string, data: Uint8Array, progress: Progress = () => {}): Promise<ModuleInfo> {
  const writer = new ModuleWriter();
  try {
    await importSource({ name, data }, writer, (f) => progress(f * PARSE_SHARE));
    if (!writer.meta) throw new ImportException('Nothing was imported.');
    progress(PARSE_SHARE);
    const info = await installModule(writer, { name, data }, (f) => progress(PARSE_SHARE + f * (1 - PARSE_SHARE)));
    progress(1);
    return info;
  } catch (e) {
    if (e instanceof ImportException) throw e;
    throw new ImportException(`Import failed: ${e instanceof Error ? e.message : String(e)}`, { cause: e });
  }
}

interface Manifest {
  files: { file: string; name: string }[];
}
const MANIFEST = 'library.json';

/** Writes the kept originals as a zip (plus a manifest naming them), for `importLibraryZip` to read back. */
export async function exportLibraryZip(): Promise<{ bytes: Uint8Array; count: number }> {
  const kept = (await listSources()).filter((s) => s.source.file !== '');
  const files: Record<string, Uint8Array | [Uint8Array, { level: 0 | 6 }]> = {};
  const manifest: Manifest = { files: kept.map(({ info, source }) => ({ file: source.file, name: info.sourceName || source.file })) };
  files[MANIFEST] = strToU8(JSON.stringify(manifest, null, 2));
  for (const { source } of kept) {
    const bytes = new Uint8Array(await source.data.arrayBuffer());
    files[`src/${source.file}`] = [bytes, { level: extensionOf(source.file) === 'zip' ? 0 : 6 }];
  }
  return { bytes: zipSync(files), count: kept.length };
}

/** Re-imports every original in a zip written by `exportLibraryZip`; returns the modules that were restored. */
export async function importLibraryZip(data: Uint8Array, progress: Progress = () => {}): Promise<ModuleInfo[]> {
  let files: Record<string, Uint8Array>;
  try {
    files = unzipSync(data);
  } catch (e) {
    throw new ImportException('This zip file cannot be opened.', { cause: e });
  }
  const manifestBytes = files[MANIFEST];
  if (!manifestBytes) throw new ImportException(`This is not a library export (no ${MANIFEST} inside).`);
  let manifest: Manifest;
  try {
    manifest = JSON.parse(strFromU8(manifestBytes)) as Manifest;
    if (!Array.isArray(manifest.files)) throw new Error('no files');
  } catch (e) {
    throw new ImportException(`This is not a library export (${MANIFEST} is unreadable).`, { cause: e });
  }
  const restored: ModuleInfo[] = [];
  const present = manifest.files.filter((f) => files[`src/${f.file}`]);
  for (const [i, f] of present.entries()) {
    restored.push(await importFile(f.name, files[`src/${f.file}`]!, (p) => progress((i + p) / present.length)));
  }
  progress(1);
  return restored;
}
