import { describe, expect, it } from 'vitest';
import { plainTextFromMk, parseBlocks } from '../books/markup';
import { OsisImporter } from './osis';
import { OsisRef } from './osisRef';
import { vid } from './canon';
import { CollectingSink, ImportException, NO_PROGRESS, utf8Bytes } from './types';
import { zip } from './testFixtures';

// Port of Android OsisImporterTest and OsisRefTest.
const v = vid;

function run(name: string, xml: string): CollectingSink {
  const source = { name, data: utf8Bytes(xml) };
  const importer = new OsisImporter();
  expect(importer.accepts(source)).toBe(true);
  const sink = new CollectingSink();
  importer.import(source, sink, NO_PROGRESS);
  return sink;
}

const header = `<?xml version="1.0" encoding="UTF-8"?>
<osis xmlns="http://www.bibletechnologies.net/2003/OSIS/namespace"><osisText osisIDWork="TestWork" xml:lang="en" osisRefWork="Bible">
<header><work osisWork="TestWork"><title>Test Work</title><rights>Public Domain, free to share</rights><language type="OSIS">en</language></work></header>`;

describe('OsisImporter', () => {
  it('Bible with container and milestone verses', () => {
    const sink = run(
      'bible.xml',
      `${header}
<div type="book" osisID="Gen"><chapter osisID="Gen.1">
<title>Heading dropped</title>
<verse osisID="Gen.1.1">In the beginning <w lemma="x">God</w> created.<note>note</note></verse>
<verse sID="Gen.1.2" osisID="Gen.1.2"/>The earth was <seg>void</seg>.<verse eID="Gen.1.2"/>
<lg><l><verse osisID="Gen.1.3">Let there be light</verse></l></lg>
</chapter></div></osisText></osis>`,
    );
    const meta = sink.meta!;
    expect(meta.type).toBe('BIBLE');
    expect(meta.name).toBe('Test Work');
    expect(meta.id).toBe('testwork');
    expect(meta.language).toBe('en');
    expect(meta.about).toContain('Public Domain');
    expect(sink.entries).toHaveLength(3);
    expect(plainTextFromMk(sink.textAt(v(1, 1, 1))!)).toBe('In the beginning God created.');
    expect(plainTextFromMk(sink.textAt(v(1, 1, 2))!)).toBe('The earth was void.');
    expect(plainTextFromMk(sink.textAt(v(1, 1, 3))!)).toBe('Let there be light');
  });

  it('commentary sections keyed by annotateRef', () => {
    const sink = run(
      'comm.osis',
      `${header}
<div type="book" osisID="Gen">
<div type="section" annotateRef="Gen.1.1-Gen.1.2" annotateType="commentary"><title>Creation</title><p>God made <hi type="italic">everything</hi>.</p><p>Second thought.</p></div>
<div type="section" annotateRef="Gen.2"><p>Chapter two, whole.</p></div>
</div></osisText></osis>`,
    );
    expect(sink.meta!.type).toBe('COMMENTARY');
    expect(sink.entries).toHaveLength(2);
    const first = sink.entries[0]!;
    expect(first.start).toBe(v(1, 1, 1));
    expect(first.end).toBe(v(1, 1, 2));
    expect(parseBlocks(first.text).map((b) => b.text)).toEqual(['Creation', 'God made everything.', 'Second thought.']);
    expect(sink.entries[1]!.start).toBe(v(1, 2, 0));
    expect(sink.entries[1]!.end).toBe(v(1, 2, 999));
  });

  it('nested divs stay inside their entry', () => {
    const sink = run(
      'nested.xml',
      `${header}<div annotateRef="John.3.16"><div type="paragraph">Inner text.</div><p>After.</p></div><div annotateRef="John.3.17">Next.</div></osisText></osis>`,
    );
    expect(sink.entries).toHaveLength(2);
    expect(parseBlocks(sink.entries[0]!.text).map((b) => b.text)).toEqual(['Inner text.', 'After.']);
  });

  it('files without verses are refused', () => {
    expect(() => run('empty.xml', `${header}<div>Nothing keyed</div></osisText></osis>`)).toThrow(/No verses/);
  });

  it('broken XML gives a readable error', () => {
    const f = () => run('bad.xml', '<osis><osisText><verse osisID="Gen.1.1">oops</osisText>');
    expect(f).toThrow(ImportException);
    expect(f).toThrow(/XML/);
  });

  it('reads an OSIS file inside a zip, and other zips are not accepted', () => {
    const data = zip({ 'bible/web.osis.xml': `${header}<verse osisID="John.3.16">For God so loved.</verse></osisText></osis>` });
    const importer = new OsisImporter();
    const source = { name: 'web.zip', data };
    expect(importer.accepts(source)).toBe(true);
    const sink = new CollectingSink();
    importer.import(source, sink, NO_PROGRESS);
    expect(plainTextFromMk(sink.textAt(v(43, 3, 16))!)).toBe('For God so loved.');
    expect(importer.accepts({ name: 'x.zip', data: zip({ 'a.txt': 'x' }) })).toBe(false);
    expect(importer.accepts({ name: 'notes.xml', data: utf8Bytes('<html/>') })).toBe(false);
  });

  it('streams a large Bible and reports progress without going backwards', () => {
    let xml = `${header}<div type="book" osisID="Ps"><chapter osisID="Ps.119">`;
    for (let i = 1; i <= 176; i++) xml += `<verse osisID="Ps.119.${i}">Verse number ${i} of the long psalm &amp; more text to pad.</verse>\n`;
    xml += '</chapter></div></osisText></osis>';
    const fractions: number[] = [];
    const sink = new CollectingSink();
    new OsisImporter().import({ name: 'ps.xml', data: utf8Bytes(xml) }, sink, (f) => fractions.push(f));
    expect(sink.entries).toHaveLength(176);
    expect(fractions.at(-1)).toBe(1);
    expect([...fractions].sort((a, b) => a - b)).toEqual(fractions);
  });
});

describe('OsisRef', () => {
  it('single verse and ranges', () => {
    expect(OsisRef.parse('John.3.16')).toEqual([v(43, 3, 16), v(43, 3, 16)]);
    expect(OsisRef.parse('Gen.1.1-Gen.1.5')).toEqual([v(1, 1, 1), v(1, 1, 5)]);
    expect(OsisRef.parse('Gen.1.1-5')).toEqual([v(1, 1, 1), v(1, 1, 5)]);
    expect(OsisRef.parse('Gen.1.31-2.3')).toEqual([v(1, 1, 31), v(1, 2, 3)]);
  });

  it('chapters and books cover their introduction too', () => {
    expect(OsisRef.parse('Ps.23')).toEqual([v(19, 23, 0), v(19, 23, 999)]);
    expect(OsisRef.parse('Ps.1-Ps.3')).toEqual([v(19, 1, 0), v(19, 3, 999)]);
    expect(OsisRef.parse('Gen')).toEqual([v(1, 0, 0), v(1, 999, 999)]);
  });

  it('lists span first to last and suffixes are ignored', () => {
    expect(OsisRef.parse('Matt.5.9 Matt.5.3!b')).toEqual([v(40, 5, 3), v(40, 5, 9)]);
    expect(OsisRef.parse('Tob.1.1')).toBeNull();
    expect(OsisRef.parse('')).toBeNull();
  });
});
