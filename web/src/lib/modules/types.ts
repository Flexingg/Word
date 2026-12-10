/**
 * Model of the device-local module library. Port of Android `core/modules/.../Model.kt`.
 * Verse ids are the same numbers as everywhere else in the app (book * 1_000_000 + chapter * 1_000 + verse).
 */

export type ModuleType = 'BIBLE' | 'COMMENTARY' | 'BOOK';

/** What an importer learned about a module before (or while) reading its text. */
export interface ModuleMeta {
  id: string;
  name: string;
  type: ModuleType;
  /** BCP 47-ish language code ("en", "grc"), or empty when the source does not say. */
  language: string;
  /** The license / About text shown before and after import. */
  about: string;
  /** "KJV" for verse-keyed modules; empty for books. */
  versification: string;
  /** The format of the original: "sword", "usfm", "osis", "markdown" or "txt". */
  format: string;
  author: string;
  contentHash: string;
}

export function meta(m: Partial<ModuleMeta> & Pick<ModuleMeta, 'id' | 'name' | 'type'>): ModuleMeta {
  return { language: '', about: '', versification: '', format: '', author: '', contentHash: '', ...m };
}

/** An installed module as listed in the library. Kept in IndexedDB on this device only. */
export interface ModuleInfo {
  id: string;
  name: string;
  type: ModuleType;
  language: string;
  about: string;
  versification: string;
  format: string;
  /** Bytes of text stored for the module (UTF-8). */
  sizeBytes: number;
  entryCount: number;
  importedAt: number;
  /** File name of the kept original (inside the exported library zip); empty when there is none. */
  sourceFile: string;
  /** The name the file had when it was imported (importers read ids and languages from it). */
  sourceName: string;
  author: string;
  contentHash: string;
  /** Widest entry, as verse id distance: lets a verse lookup stay a short index range scan. */
  maxSpan: number;
  /** Storage generation: a re-import writes a new one and drops the old one afterwards. */
  gen: number;
}

/** One verse or verse range of a Bible or commentary. A verse number of 0 is a chapter introduction. */
export interface ModuleEntry {
  start: number;
  end: number;
  text: string;
}

/** One section of a book, in reading order. `level` is 1 for the top level of the table of contents. */
export interface BookSection {
  index: number;
  level: number;
  title: string;
  text: string;
}

/** Where an importer writes what it reads. Calls come in order: begin first, then entries or sections. */
export interface ModuleSink {
  begin(meta: ModuleMeta): void;
  /** `text` is in the markup of Mk (use MarkupBuilder). */
  entry(start: number, end: number, text: string): void;
  section(level: number, title: string, text: string): void;
}

/** Fraction is 0..1; importers report coarsely and never go backwards. */
export type Progress = (fraction: number) => void;
export const NO_PROGRESS: Progress = () => {};

/** A file to import: `data` holds the bytes, `name` is the name the user knows it by. */
export interface ImportSource {
  name: string;
  data: Uint8Array;
}

export function extensionOf(name: string): string {
  const dot = name.lastIndexOf('.');
  return dot < 0 ? '' : name.slice(dot + 1).toLowerCase();
}

/** A reason an import cannot proceed, worded for the user. */
export class ImportException extends Error {
  constructor(message: string, options?: { cause?: unknown }) {
    super(message, options);
    this.name = 'ImportException';
  }
}

export interface ModuleImporter {
  /** Cheap check by name and a peek at the content; false lets the next importer try. */
  accepts(source: ImportSource): boolean;
  /** Reads `source` and feeds `sink`. Throws ImportException for input that cannot be used. */
  import(source: ImportSource, sink: ModuleSink, progress: Progress): Promise<void> | void;
}

/** A sink that collects what an importer produces (used by tests and by the storage writer). */
export class CollectingSink implements ModuleSink {
  meta: ModuleMeta | null = null;
  entries: ModuleEntry[] = [];
  sections: BookSection[] = [];
  begin(m: ModuleMeta): void {
    this.meta = m;
  }
  entry(start: number, end: number, text: string): void {
    this.entries.push({ start, end, text });
  }
  section(level: number, title: string, text: string): void {
    this.sections.push({ index: this.sections.length, level, title, text });
  }
  textAt(id: number): string | undefined {
    return this.entries.find((e) => id >= e.start && id <= e.end)?.text;
  }
}

export const utf8 = new TextDecoder('utf-8');
export const utf8Bytes = (s: string): Uint8Array => new TextEncoder().encode(s);
