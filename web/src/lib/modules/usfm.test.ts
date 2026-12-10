import { describe, expect, it } from 'vitest';
import { parseBlocks, plainTextFromMk } from '../books/markup';
import { UsfmImporter, UsfmParser, bibleNameOf } from './usfm';
import { CollectingSink, NO_PROGRESS, utf8Bytes, type ModuleEntry } from './types';
import { v, zip } from './testFixtures';

// Port of Android UsfmTest.
const gen = `\\id GEN World English Bible (WEB)
\\ide UTF-8
\\h Genesis
\\toc1 The First Book of Moses
\\mt1 Genesis
\\c 1
\\s1 The Beginning
\\p
\\v 1 \\w In|strong="H8064"\\w* the \\w beginning|strong="H7225"\\w*, \\nd God\\nd*\\f + \\fr 1:1 \\ft A footnote with \\+wh Elohim\\+wh*.\\f* created the heavens and the earth.
\\v 2 The earth was \\add formless\\add* and empty.
\\q1
\\v 3 First line
\\q2 second line
\\p
\\v 4-5 Bridged verses.
\\c 2
\\p
\\v 1 Chapter two.
`;

function parse(text: string): ModuleEntry[] {
  const out: ModuleEntry[] = [];
  new UsfmParser((start, end, t) => out.push({ start, end, text: t })).parse(text);
  return out;
}

describe('USFM', () => {
  it('verses, footnotes and word attributes', () => {
    const entries = parse(gen);
    expect(entries).toHaveLength(5);
    expect(plainTextFromMk(entries[0]!.text)).toBe('In the beginning, God created the heavens and the earth.');
    expect(parseBlocks(entries[0]!.text)[0]!.spans.map((s) => s.style)).toEqual(['smallCaps']);
    expect(plainTextFromMk(entries[1]!.text)).toBe('The earth was formless and empty.');
    expect(entries.at(-1)!.start).toBe(v(1, 2, 1));
  });

  it('poetry and bridges', () => {
    const entries = parse(gen);
    const third = parseBlocks(entries[2]!.text);
    expect(third.map((b) => b.text)).toEqual(['First line', 'second line']);
    expect(third[1]!.kind).toBe('poetry');
    expect(entries[3]!.start).toBe(v(1, 1, 4));
    expect(entries[3]!.end).toBe(v(1, 1, 5));
  });

  it('unknown books are skipped', () => {
    const entries = parse('\\id GLO Glossary\n\\c 1\n\\p\n\\v 1 not scripture\n\\id MAT\n\\c 5\n\\v 3 Blessed.');
    expect(entries).toHaveLength(1);
    expect(entries[0]!.start).toBe(v(40, 5, 3));
  });

  it('a zip of books imports with name, language and license', () => {
    const data = zip({
      '02-GENengtest.usfm': gen,
      '41-MATengtest.usfm': '\\id MAT 41-MAT-test.sfm Test Bible\n\\c 5\n\\p\n\\v 3 Blessed are the poor in spirit.',
      'copr.htm': '<html><head><style>p{}</style></head><body><h1>Test Bible</h1><p>Public Domain.</p></body></html>',
    });
    const sink = new CollectingSink();
    const source = { name: 'engtest_usfm.zip', data };
    const importer = new UsfmImporter();
    expect(importer.accepts(source)).toBe(true);
    importer.import(source, sink, NO_PROGRESS);
    const meta = sink.meta!;
    expect(meta.name).toBe('World English Bible (WEB)');
    expect(meta.id).toBe('engtest');
    expect(meta.language).toBe('eng');
    expect(meta.about).toContain('Public Domain.');
    expect(sink.entries).toHaveLength(6);
    expect(plainTextFromMk(sink.textAt(v(40, 5, 3))!)).toBe('Blessed are the poor in spirit.');
  });

  it('the name ignores file names in the id line', () => {
    expect(bibleNameOf('\\id MAT 40-MAT-web.sfm World English Bible (WEB) \n')).toBe('World English Bible (WEB)');
    expect(bibleNameOf('﻿\\id GEN Berean\n')).toBe('Berean');
    // ebible.org zips start with front matter (\id FRT Preface ...), which must not name the module.
    expect(bibleNameOf('\\id FRT Preface to the World English Bible\n')).toBeNull();
    expect(bibleNameOf('\\id XXA Extra\n')).toBeNull();
  });

  it('non-USFM text is refused', () => {
    const importer = new UsfmImporter();
    expect(() => importer.import({ name: 'notes.usfm', data: utf8Bytes('just some words') }, new CollectingSink(), NO_PROGRESS)).toThrow(/No verses/);
  });
});
