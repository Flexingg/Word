import { MarkupBuilder } from '../books/markup';
import { MarkupConverter } from './markupConverter';
import { OsisRef, type VerseRange } from './osisRef';
import { parseXml, XmlError, type XmlEvent } from './xml';
import { listZip, readZip } from './zip';
import {
  ImportException,
  extensionOf,
  type ImportSource,
  type ModuleImporter,
  type ModuleSink,
  type ModuleType,
  type Progress,
  meta,
} from './types';

/**
 * OSIS XML, streamed so a whole-Bible file never becomes a tree.
 *
 * Bibles: `<verse osisID="Gen.1.1">...</verse>` and the milestone form `<verse sID=.../>...<verse eID=.../>`.
 * Commentaries: `<div annotateRef="Gen.1.1-Gen.1.5">...</div>` (also `type="commentary"` divs keyed by osisID).
 * Whatever comes first decides the module's type. Headings between Bible verses are dropped; notes are skipped.
 * Port of Android `OsisImporter.kt`.
 */
const COMMENTARY_TYPES = new Set(['commentary', 'x-commentary']);

const isOsisName = (n: string): boolean => /\.(osis|xml)$/i.test(n);

/** The OSIS entry of a zip (the first .osis/.xml file), found without inflating anything. */
const osisZipEntry = (data: Uint8Array): string | undefined => listZip(data).find(isOsisName);

const peek = (data: Uint8Array): boolean =>
  new TextDecoder('utf-8').decode(data.subarray(0, 4096)).toLowerCase().includes('<osis');

function decodeXml(bytes: Uint8Array): string {
  // Honour a declared encoding other than UTF-8 (`<?xml version="1.0" encoding="ISO-8859-1"?>`).
  const head = new TextDecoder('latin1').decode(bytes.subarray(0, 200));
  const enc = /<\?xml[^>]*encoding\s*=\s*["']([^"']+)["']/i.exec(head)?.[1];
  if (enc && !/^utf-?8$/i.test(enc)) {
    try {
      return new TextDecoder(enc).decode(bytes);
    } catch {
      /* unknown label: fall back to UTF-8 */
    }
  }
  return new TextDecoder('utf-8').decode(bytes);
}

export class OsisImporter implements ModuleImporter {
  accepts(source: ImportSource): boolean {
    const ext = extensionOf(source.name);
    if (ext === 'osis') return true;
    if (ext === 'xml') return peek(source.data);
    if (ext === 'zip') {
      try {
        const name = osisZipEntry(source.data);
        if (!name) return false;
        return peek(readZip(source.data, (n) => n === name)[name]!);
      } catch {
        return false;
      }
    }
    return false;
  }

  import(source: ImportSource, sink: ModuleSink, progress: Progress): void {
    let bytes = source.data;
    if (extensionOf(source.name) === 'zip') {
      const name = osisZipEntry(bytes);
      if (!name) throw new ImportException('No OSIS .xml or .osis file in this zip.');
      bytes = readZip(bytes, (n) => n === name)[name]!;
    }
    parseOsis(decodeXml(bytes), source.name, sink, progress);
  }
}

export function parseOsis(xml: string, displayName: string, sink: ModuleSink, progress: Progress): void {
  const walk = new Walk(displayName, sink);
  const total = Math.max(xml.length, 1);
  let tick = 0;
  try {
    parseXml(xml, (e, offset) => {
      walk.event(e);
      if (++tick % 4096 === 0) progress(Math.min(Math.max(offset / total, 0), 0.99));
    });
  } catch (e) {
    if (e instanceof XmlError) throw new ImportException(`This file is not valid XML: ${e.message.slice(0, 120)}`, { cause: e });
    throw e;
  }
  walk.finish();
  progress(1);
}

/** One pass over the document. */
class Walk {
  private header = new Map<string, string>();
  private headerText: string | null = null;
  private inHeader = false;
  private workLang = '';
  private osisWork = '';

  private type: ModuleType | null = null;
  private range: VerseRange | null = null;
  private builder = new MarkupBuilder();
  private containerVerse = false;
  private divDepth = 0;
  private skipName: string | null = null;
  private skipDepth = 0;
  private readonly styler = new MarkupConverter('OSIS');

  constructor(
    private readonly displayName: string,
    private readonly sink: ModuleSink,
  ) {}

  event(e: XmlEvent): void {
    if (e.type === 'start') this.start(e.name, e.attrs);
    else if (e.type === 'end') this.end(e.name);
    else this.text(e.text);
  }

  finish(): void {
    this.flush();
    if (this.type === null) throw new ImportException('No verses (osisID) or commentary sections (annotateRef) found in this OSIS file.');
  }

  private start(name: string, attrs: Map<string, string>): void {
    if (this.inHeader) {
      this.headerText = '';
      return;
    }
    switch (name) {
      case 'header':
        this.inHeader = true;
        break;
      case 'osisText':
        this.workLang = attrs.get('xml:lang') ?? '';
        this.osisWork = attrs.get('osisIDWork') ?? '';
        break;
      case 'verse':
        this.startVerse(attrs);
        break;
      case 'div':
        if (this.type === 'COMMENTARY' && this.range !== null) {
          this.divDepth++;
          this.element(name, attrs);
        } else if (!this.startDiv(attrs)) this.element(name, attrs);
        break;
      default:
        this.element(name, attrs);
    }
  }

  private startVerse(attrs: Map<string, string>): void {
    if (this.type === 'COMMENTARY') return;
    if (attrs.has('eID')) {
      this.flush();
      return;
    }
    const ref = attrs.get('osisID') ?? attrs.get('sID');
    if (ref === undefined) return;
    const r = OsisRef.parse(ref);
    if (!r) return;
    this.flush();
    this.beginModule('BIBLE');
    this.range = r;
    this.containerVerse = !attrs.has('sID');
  }

  /** Starts a commentary entry on a div that names verses; false when this div is not one. */
  private startDiv(attrs: Map<string, string>): boolean {
    if (this.type === 'BIBLE') return false;
    const annotate = attrs.get('annotateRef');
    const keyedId = attrs.get('osisID');
    const keyed = keyedId !== undefined && COMMENTARY_TYPES.has(attrs.get('type') ?? '') ? keyedId : undefined;
    const ref = annotate ?? keyed;
    if (ref === undefined) return false;
    const r = OsisRef.parse(ref);
    if (!r) return false;
    this.flush();
    this.beginModule('COMMENTARY');
    this.range = r;
    this.containerVerse = false;
    this.divDepth = 1;
    return true;
  }

  private element(name: string, attrs: Map<string, string>): void {
    if (this.range === null) return;
    if (this.skipName !== null) {
      if (name === this.skipName) this.skipDepth++;
      return;
    }
    if (this.styler.applyElement(name, false, attrs, this.builder)) {
      this.skipName = name;
      this.skipDepth = 1;
    }
  }

  private text(s: string): void {
    if (this.inHeader) {
      if (this.headerText !== null) this.headerText += s;
      return;
    }
    if (this.range !== null && this.skipName === null) this.builder.text(s);
  }

  private end(name: string): void {
    if (this.inHeader) {
      if (name === 'header') this.inHeader = false;
      else if (this.headerText !== null && !this.header.has(name)) this.header.set(name, this.headerText.trim());
      this.headerText = null;
      return;
    }
    if (this.skipName !== null) {
      if (name === this.skipName && --this.skipDepth === 0) this.skipName = null;
      return;
    }
    if (this.range === null) return;
    if (name === 'verse') {
      if (this.containerVerse) this.flush();
    } else if (name === 'div' && this.type === 'COMMENTARY' && !this.containerVerse) {
      if (--this.divDepth <= 0) this.flush();
      else this.styler.applyElement(name, true, new Map(), this.builder);
    } else {
      this.styler.applyElement(name, true, new Map(), this.builder);
    }
  }

  private flush(): void {
    const r = this.range;
    if (!r) return;
    const text = this.builder.build();
    this.range = null;
    this.containerVerse = false;
    this.divDepth = 0;
    this.builder = new MarkupBuilder();
    if (text.trim() === '') return;
    if (this.type === 'BIBLE' && r[0] % 1000 === 0) return;
    this.sink.entry(r[0], r[1], text);
  }

  private beginModule(t: ModuleType): void {
    if (this.type !== null) return;
    this.type = t;
    const base = this.displayName.replace(/\.[^.]*$/, '');
    const id = (this.osisWork || base).toLowerCase().replace(/[^a-z0-9_-]/g, '_');
    const h = (k: string): string | undefined => {
      const v = this.header.get(k);
      return v ? v : undefined;
    };
    const parts = [
      h('description'),
      h('rights') && `Rights: ${h('rights')}`,
      h('publisher') && `Publisher: ${h('publisher')}`,
      h('identifier') && `Identifier: ${h('identifier')}`,
    ].filter((x): x is string => !!x);
    this.sink.begin(
      meta({
        id,
        name: h('title') ?? (this.osisWork || base),
        type: t,
        language: h('language') ?? this.workLang,
        about: parts.join('\n\n') || 'No license text in this file; check the source for its terms.',
        versification: 'KJV',
        format: 'osis',
      }),
    );
  }
}
