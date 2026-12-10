import { ImportException } from '../types';

/** A parsed `mods.d/` `.conf` file: the first section's keys (names case-insensitive; repeated keys keep every value). */
export class SwordConf {
  constructor(
    readonly moduleName: string,
    private readonly values: ReadonlyMap<string, string[]>,
  ) {}

  get(key: string): string | undefined {
    return this.values.get(key.toLowerCase())?.[0];
  }
  has(key: string): boolean {
    return this.values.has(key.toLowerCase());
  }

  get driver(): string {
    return this.get('ModDrv') ?? '';
  }
  get dataPath(): string {
    return this.get('DataPath') ?? '';
  }
  get compressType(): string {
    return (this.get('CompressType') ?? '').toUpperCase();
  }
  get blockType(): string {
    return (this.get('BlockType') ?? '').toUpperCase();
  }
  get versification(): string {
    return this.get('Versification') ?? 'KJV';
  }
  get sourceType(): string {
    return (this.get('SourceType') ?? '').toUpperCase();
  }
  get description(): string {
    return this.get('Description') ?? '';
  }
  get lang(): string {
    return this.get('Lang') ?? '';
  }
  get encoding(): string {
    return this.get('Encoding') ?? '';
  }

  /** True for modules that need an unlock key (a `CipherKey` entry, filled in or not). */
  get isEncrypted(): boolean {
    return this.has('CipherKey');
  }

  /** About, license and copyright lines in readable form. */
  aboutText(): string {
    const parts: string[] = [];
    const about = this.get('About');
    if (about !== undefined) parts.push(rtfToText(about));
    const license = this.get('DistributionLicense');
    if (license !== undefined) parts.push(`License: ${license}`);
    const copyright = this.get('Copyright');
    if (copyright !== undefined) parts.push(`Copyright: ${copyright}`);
    const short = this.get('ShortCopyright');
    if (short !== undefined && copyright === undefined) parts.push(`Copyright: ${short}`);
    const holder = this.get('CopyrightHolder');
    if (holder !== undefined) parts.push(`Holder: ${holder}`);
    const notes = this.get('DistributionNotes');
    if (notes !== undefined) parts.push(rtfToText(notes));
    return parts.join('\n\n').trim();
  }

  static parse(text: string): SwordConf {
    let name: string | null = null;
    const values = new Map<string, string[]>();
    const lines = text.replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n');
    let i = 0;
    while (i < lines.length) {
      let line = lines[i++]!;
      if (line.startsWith('﻿')) line = line.slice(1);
      const t = line.trim();
      if (t === '' || t.startsWith('#')) continue;
      if (t.startsWith('[') && t.endsWith(']')) {
        if (name !== null) break; // only the first module of a file
        name = t.slice(1, -1);
        continue;
      }
      const eq = t.indexOf('=');
      if (eq <= 0 || name === null) continue;
      const key = t.slice(0, eq).trim().toLowerCase();
      let value = t.slice(eq + 1).trim();
      // A trailing backslash continues the value on the next line (kept as a newline).
      while (value.endsWith('\\') && i < lines.length) {
        value = value.slice(0, -1) + '\n' + lines[i++]!.trim();
      }
      const list = values.get(key);
      if (list) list.push(value);
      else values.set(key, [value]);
    }
    if (name === null) throw new ImportException("This module's .conf file has no [name] section.");
    return new SwordConf(name, values);
  }
}

/** Decodes the RTF-like escapes SWORD About texts use (\par, 舒? and friends). */
export function rtfToText(s: string): string {
  let sb = '';
  let i = 0;
  while (i < s.length) {
    const c = s[i]!;
    if (c !== '\\') {
      sb += c;
      i++;
      continue;
    }
    const rest = s.slice(i + 1);
    const word = /^[a-zA-Z]+/.exec(rest)?.[0];
    if (rest.startsWith('\\')) {
      sb += '\\';
      i += 2;
    } else if (word === 'par' || word === 'pard') {
      sb += '\n';
      i += 1 + word.length;
      if (s[i] === ' ') i++;
    } else if (word === 'u') {
      const m = /^u(-?\d+)\??/.exec(rest);
      if (m) {
        let code = parseInt(m[1]!, 10);
        if (code < 0) code += 65536;
        sb += String.fromCharCode(code);
        i += 1 + m[0].length;
      } else i += 2;
    } else if (word !== undefined) {
      i += 1 + word.length;
      if (s[i] === ' ') i++;
    } else if (rest.startsWith('\n')) {
      sb += '\n';
      i += 2;
    } else i++;
  }
  return sb
    .split('\n')
    .map((l) => l.replace(/\s+$/, ''))
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}
