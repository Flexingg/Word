import { describe, expect, it } from 'vitest';
import { parseBlocks, plainTextFromMk } from '../books/markup';
import { RangeMerger, SwordImporter, decodeSwordBytes } from './sword/importer';
import { SwordConf } from './sword/conf';
import { CollectingSink, ImportException, NO_PROGRESS, utf8Bytes } from './types';
import { Canon } from './canon';
import { conf, span, swordZip, v, zip, type Span } from './testFixtures';

// Port of Android SwordTest, with the SWORD zips built by testFixtures.ts.
function run(data: Uint8Array, name = 'mod.zip'): CollectingSink {
  const importer = new SwordImporter();
  const source = { name, data };
  expect(importer.accepts(source)).toBe(true);
  const sink = new CollectingSink();
  importer.import(source, sink, NO_PROGRESS);
  return sink;
}

function rejection(data: Uint8Array): string {
  try {
    run(data);
  } catch (e) {
    expect(e).toBeInstanceOf(ImportException);
    return (e as Error).message;
  }
  throw new Error('expected the import to be refused');
}

const bible: Span[] = [
  span(v(1, 1, 1), '<w>In the beginning</w> God created the heaven and the earth.'),
  span(v(1, 1, 2), 'And the earth was <transChange type="added">without</transChange> form.'),
  span(v(43, 3, 16), 'For God so loved the world.<note>skip me</note>'),
  span(v(66, 22, 21), 'The grace of our Lord Jesus Christ be with you all. Amen.'),
];

describe('SWORD', () => {
  it('zText Bible reads the old and new testament', () => {
    const sink = run(swordZip('TestBible', 'zText', bible));
    const meta = sink.meta!;
    expect(meta.id).toBe('testbible');
    expect(meta.type).toBe('BIBLE');
    expect(meta.name).toBe('Test TestBible');
    expect(meta.language).toBe('en');
    expect(meta.about).toContain('Line one\nLine two — done');
    expect(meta.about).toContain('License: Public Domain');
    expect(sink.entries).toHaveLength(4);
    expect(plainTextFromMk(sink.textAt(v(1, 1, 1))!)).toBe('In the beginning God created the heaven and the earth.');
    expect(plainTextFromMk(sink.textAt(v(1, 1, 2))!)).toBe('And the earth was without form.');
    expect(plainTextFromMk(sink.textAt(v(43, 3, 16))!)).toBe('For God so loved the world.');
    expect(plainTextFromMk(sink.textAt(v(66, 22, 21))!).endsWith('Amen.')).toBe(true);
    expect(sink.textAt(v(1, 1, 3))).toBeUndefined();
  });

  it('RawText Bible works without compression', () => {
    const sink = run(swordZip('RawBible', 'RawText', bible, {}));
    expect(sink.entries).toHaveLength(4);
    expect(plainTextFromMk(sink.textAt(v(43, 3, 16))!)).toBe('For God so loved the world.');
  });

  it('wide four-byte drivers work', () => {
    expect(run(swordZip('Wide', 'zText4', bible)).entries).toHaveLength(4);
    const r = run(swordZip('WideRaw', 'RawText4', bible, {}));
    expect(r.entries).toHaveLength(4);
    expect(plainTextFromMk(r.textAt(v(43, 3, 16))!)).toBe('For God so loved the world.');
  });

  it('commentary entries stretch over following empty verses', () => {
    // MHCC-style: John 3:1-8 share one entry that also discusses 3:9-21, 3:9-21 are empty, 3:22 starts a new one.
    const out: [number, number][] = [];
    const m = new RangeMerger(true, (s, e) => out.push([s, e]));
    const a = new Uint8Array(1);
    for (let verse = 1; verse <= 8; verse++) m.add({ id: v(43, 3, verse), key: 'a', bytes: a });
    m.add({ id: v(43, 3, 22), key: 'b', bytes: a });
    m.add({ id: v(43, 4, 1), key: 'c', bytes: a });
    m.flush();
    expect(out).toEqual([
      [v(43, 3, 1), v(43, 3, 21)],
      [v(43, 3, 22), v(43, 3, 36)],
      [v(43, 4, 1), v(43, 4, 54)],
    ]);
  });

  it('commentary ranges are merged and split at chapters', () => {
    const spans: Span[] = [
      span(v(1, 1, 1), '<title>Creation</title><p>Comment on the first days.</p>', v(1, 1, 5)),
      span(v(1, 1, 6), 'Sixth verse comment.'),
      span(v(1, 1, 31), 'A comment across the chapter break.', v(1, 2, 3)),
      span(v(40, 5, 3), 'The beatitudes.', v(40, 5, 12)),
    ];
    const sink = run(swordZip('Comm', 'zCom', spans));
    expect(sink.meta!.type).toBe('COMMENTARY');
    expect(sink.entries).toHaveLength(4);
    const first = sink.entries[0]!;
    expect(first.start).toBe(v(1, 1, 1));
    expect(first.end).toBe(v(1, 1, 5));
    expect(parseBlocks(first.text).map((b) => b.text)).toEqual(['Creation', 'Comment on the first days.']);
    // Empty verses after an entry belong to it, up to the next entry or the chapter's end (Genesis 1 has 31, 2 has 25).
    expect(sink.entries[1]!.end).toBe(v(1, 1, 30));
    expect(sink.entries[2]!.end).toBe(v(1, 2, 25));
    expect(sink.entries[3]!.end).toBe(v(40, 5, 48));
    expect(plainTextFromMk(sink.textAt(v(40, 5, 7))!)).toBe('The beatitudes.');
  });

  it('encrypted modules are refused', () => {
    expect(rejection(swordZip('Locked', 'zText', bible, { CompressType: 'ZIP', CipherKey: '' }))).toContain('encrypted');
  });

  it('LZSS and other compression is refused', () => {
    expect(rejection(swordZip('OldOne', 'zText', bible, { CompressType: 'LZSS' }))).toContain('LZSS');
    expect(rejection(swordZip('NoType', 'zText', bible, {}))).toContain('LZSS');
    expect(rejection(swordZip('Xz', 'zText', bible, { CompressType: 'XZ' }))).toContain('XZ');
    expect(rejection(swordZip('Bz', 'zText', bible, { CompressType: 'BZIP2' }))).toContain('BZIP2');
  });

  it('other drivers and versifications are refused', () => {
    const book = zip({ 'mods.d/creeds.conf': conf('Creeds', 'RawGenBook', './modules/genbook/creeds/', {}) });
    expect(rejection(book)).toContain('RawGenBook');
    const nrsv = swordZip('Nrsv', 'zText', bible, { CompressType: 'ZIP', Versification: 'NRSV' });
    expect(rejection(nrsv)).toContain('NRSV');
  });

  it('missing data files are reported', () => {
    expect(rejection(zip({ 'mods.d/x.conf': conf('X', 'zText', './modules/texts/x/') }))).toContain('DataPath');
  });

  it('non-SWORD zips are not accepted', () => {
    expect(new SwordImporter().accepts({ name: 'other.zip', data: zip({ 'a.txt': 'x' }) })).toBe(false);
    expect(new SwordImporter().accepts({ name: 'other.usfm', data: utf8Bytes('x') })).toBe(false);
  });

  it('conf parsing', () => {
    const c = SwordConf.parse(
      '﻿# comment\n[Mod]\nModDrv=zText\nDataPath=./modules/x/\nAbout=First \\\n second\\par third\nCipherKey=\nLang=en\n[Other]\nModDrv=no\n',
    );
    expect(c.moduleName).toBe('Mod');
    expect(c.driver).toBe('zText');
    expect(c.versification).toBe('KJV');
    expect(c.isEncrypted).toBe(true);
    expect(c.aboutText()).toBe('First\nsecond\nthird');
    expect(c.get('lang')).toBeDefined();
  });

  it('Latin-1 conf and text are decoded', () => {
    expect(decodeSwordBytes(Uint8Array.of(0x63, 0x61, 0x66, 0xe9), null)).toBe('café');
    expect(decodeSwordBytes(utf8Bytes('café'), null)).toBe('café');
  });

  it('a full-size module (every slot of both testaments) imports', () => {
    // A real KJV has 31102 verses: make sure indexing the whole canon is fast and exact.
    const spans: Span[] = [];
    for (const b of Canon.books) {
      b.verses.forEach((n, c) => {
        for (let verse = 1; verse <= n; verse++) spans.push(span(v(b.id, c + 1, verse), `${b.osis} ${c + 1}:${verse}`));
      });
    }
    const sink = run(swordZip('Full', 'zText', spans));
    expect(sink.entries).toHaveLength(31102);
    expect(plainTextFromMk(sink.textAt(v(19, 119, 176))!)).toBe('Ps 119:176');
    expect(plainTextFromMk(sink.textAt(v(66, 22, 21))!)).toBe('Rev 22:21');
  });
});
