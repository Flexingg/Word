import { Canon, bookOf, chapterOf, vid, verseOf } from '../canon';
import { MarkupConverter, formatOf } from '../markupConverter';
import { listZip } from '../zip';
import {
  ImportException,
  extensionOf,
  meta,
  type ImportSource,
  type ModuleImporter,
  type ModuleSink,
  type Progress,
} from '../types';
import { SwordConf } from './conf';
import { ZipSwordFiles, type SwordFiles } from './files';
import { SwordReader, swordDriverOf, type SwordRecord } from './reader';

const isConf = (name: string): boolean => {
  const n = name.toLowerCase();
  return n.startsWith('mods.d/') && n.endsWith('.conf');
};

export const swordIdOf = (moduleName: string): string => moduleName.toLowerCase().replace(/[^a-z0-9_-]/g, '_');

/** Decodes `bytes` with `label`, or by guessing (strict UTF-8, then Windows-1252) when it is null. */
export function decodeSwordBytes(bytes: Uint8Array, label: string | null): string {
  if (label !== null) return new TextDecoder(label).decode(bytes);
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes);
  } catch {
    return new TextDecoder('windows-1252').decode(bytes);
  }
}

function charsetLabelOf(conf: SwordConf): string | null {
  switch (conf.encoding.toUpperCase()) {
    case 'UTF-8':
    case 'UTF8':
      return 'utf-8';
    case 'LATIN-1':
    case 'ISO-8859-1':
    case 'ISO8859-1':
    case 'CP1252':
    case 'WINDOWS-1252':
      return 'windows-1252';
    default:
      return null; // not stated: UTF-8 if it decodes, else Windows-1252
  }
}

/** Throws ImportException for encrypted modules and for drivers, compression or versification we lack. */
export function checkSwordSupported(conf: SwordConf): void {
  if (conf.isEncrypted) {
    throw new ImportException(`${conf.moduleName} is encrypted (it needs an unlock key). Encrypted modules are not supported.`);
  }
  const driver = swordDriverOf(conf.driver);
  if (!driver) {
    const d = conf.driver;
    throw new ImportException(
      ['rawgenbook', 'rawld', 'rawld4', 'zld'].includes(d.toLowerCase())
        ? `The ${d} driver (dictionaries and general books) is not supported yet. Supported: zText, zCom, RawText, RawCom.`
        : d === ''
          ? "This module's .conf has no ModDrv."
          : `The ${d} driver is not supported. Supported: zText, zCom, RawText, RawCom.`,
    );
  }
  if (driver.compressed) {
    const ct = conf.compressType;
    if (ct !== 'ZIP') {
      throw new ImportException(
        ct === '' || ct === 'LZSS'
          ? 'This module uses LZSS compression, which is not supported. Only ZIP-compressed modules can be imported.'
          : `This module uses ${ct} compression, which is not supported. Only ZIP-compressed modules can be imported.`,
      );
    }
  }
  if (conf.versification.toLowerCase() !== 'kjv') {
    throw new ImportException(`The ${conf.versification} versification is not supported yet; only KJV verse numbering is.`);
  }
}

/**
 * Joins consecutive records that point at the same bytes: a commentary entry that covers several verses.
 * For commentaries it also stretches an entry over the empty verses that follow it in the same chapter: modules
 * such as MHCC store "Verses 1-8" and "Verses 9-21" in John 3:1's entry and leave 3:9-21 empty, so without this
 * John 3:16 would show no comment at all.
 */
export class RangeMerger {
  private start: number | null = null;
  private end = 0;
  private key: string | null = null;
  private bytes: Uint8Array = new Uint8Array(0);

  constructor(
    private readonly merge: boolean,
    private readonly emit: (start: number, end: number, bytes: Uint8Array) => void,
  ) {}

  add(rec: SwordRecord): void {
    const s = this.start;
    if (this.merge && s !== null && rec.key === this.key && verseOf(s) > 0 && verseOf(rec.id) > 0) {
      this.end = rec.id;
      return;
    }
    this.flush(rec.id);
    this.start = rec.id;
    this.end = rec.id;
    this.key = rec.key;
    this.bytes = rec.bytes;
  }

  /** Extends a commentary verse entry up to the verse before `next`, or to the chapter's end. */
  private fillGap(next: number | null): void {
    const e = this.end;
    if (!this.merge || this.start === null || verseOf(this.start) === 0 || verseOf(e) === 0) return;
    const last =
      next !== null && bookOf(next) === bookOf(e) && chapterOf(next) === chapterOf(e)
        ? verseOf(next) - 1
        : Canon.verseCount(bookOf(e), chapterOf(e));
    if (last > verseOf(e)) this.end = vid(bookOf(e), chapterOf(e), last);
  }

  /** Emits the pending entry; `next` is the following record, or null at the end of a testament. */
  flush(next: number | null = null): void {
    const s = this.start;
    if (s === null) return;
    this.fillGap(next);
    this.emit(s, this.end, this.bytes);
    this.start = null;
    this.key = null;
  }
}

/**
 * CrossWire SWORD modules as a zip (`mods.d/<name>.conf` plus `modules/...`). Our own reader, no JSword: the
 * four verse drivers (zText, zCom, RawText, RawCom; and their 4-byte "4" variants) with ZIP (zlib) or no
 * compression and the KJV versification. Everything else is refused with a message saying why.
 */
export class SwordImporter implements ModuleImporter {
  accepts(source: ImportSource): boolean {
    if (extensionOf(source.name) !== 'zip') return false;
    try {
      return listZip(source.data).some(isConf);
    } catch {
      return false;
    }
  }

  import(source: ImportSource, sink: ModuleSink, progress: Progress): void {
    let files: ZipSwordFiles;
    try {
      files = new ZipSwordFiles(source.data);
    } catch (e) {
      throw new ImportException('This zip file cannot be opened.', { cause: e });
    }
    const confName = files.list('mods.d/').find(isConf);
    if (confName === undefined) throw new ImportException('No mods.d/*.conf in this zip, so it is not a SWORD module.');
    const conf = SwordConf.parse(decodeSwordBytes(files.readText(confName)!, null));
    importSwordModule(files, conf, sink, progress);
  }
}

export function importSwordModule(files: SwordFiles, conf: SwordConf, sink: ModuleSink, progress: Progress): void {
  checkSwordSupported(conf);
  const driver = swordDriverOf(conf.driver)!;
  const charset = charsetLabelOf(conf);
  const converter = new MarkupConverter(formatOf(conf.sourceType));
  const dp = conf.dataPath.replace(/^\.\//, '').replace(/^\/+|\/+$/g, '');
  const dataPath = dp === '' ? '' : `${dp}/`;

  sink.begin(
    meta({
      id: swordIdOf(conf.moduleName),
      name: conf.description.trim() === '' ? conf.moduleName : conf.description,
      type: driver.type,
      language: conf.lang,
      about: conf.aboutText(),
      versification: 'KJV',
      format: 'sword',
    }),
  );

  const reader = new SwordReader(files, dataPath, driver);
  const merger = new RangeMerger(driver.type === 'COMMENTARY', (start, end, bytes) => {
    const text = converter.convert(decodeSwordBytes(bytes, charset));
    if (text.trim() !== '') sink.entry(start, end, text);
  });
  let found = false;
  for (const testament of [1, 2] as const) {
    const ok = reader.read(testament, (rec) => {
      if (driver.type === 'BIBLE' && verseOf(rec.id) === 0) return;
      merger.add(rec);
      progress(bookOf(rec.id) / 66);
    });
    found = ok || found;
    merger.flush();
  }
  if (!found) throw new ImportException(`The data files named by DataPath (${conf.dataPath}) are not in this zip.`);
  progress(1);
}
