import { describe, expect, it } from 'vitest';
import { MK, MarkupBuilder, parseBlocks, plainTextFromMk } from '../books/markup';
import { MarkupConverter } from './markupConverter';

// Port of Android MarkupTest (the builder tests exercise the shared books/markup implementation).
const osis = (s: string) => new MarkupConverter('OSIS').convert(s);
const plain = plainTextFromMk;

describe('MarkupBuilder', () => {
  it('collapses whitespace and drops empty blocks', () => {
    const b = new MarkupBuilder();
    b.block();
    b.block();
    b.text('  In the \n beginning  ');
    b.block();
    b.text('  second ');
    expect(b.build()).toBe('In the beginning\nsecond');
  });

  it('strips markers from sources', () => {
    const b = new MarkupBuilder();
    b.text(`a${MK.BOLD}b`);
    expect(b.build()).toBe('ab');
  });

  it('styles cover only their text', () => {
    const b = new MarkupBuilder();
    b.text('Thus ');
    b.style(MK.ITALIC, () => b.text('said'));
    b.text(' he');
    b.style(MK.BOLD, () => {});
    const blocks = parseBlocks(b.build());
    expect(blocks).toHaveLength(1);
    expect(blocks[0]!.text).toBe('Thus said he');
    expect(blocks[0]!.spans).toEqual([{ start: 5, end: 9, style: 'italic' }]);
  });

  it('headings and poetry keep their kind', () => {
    const b = new MarkupBuilder();
    b.block('heading');
    b.text('The Creation');
    b.block();
    b.text('In the beginning');
    b.block('poetry');
    b.text('line one');
    expect(parseBlocks(b.build()).map((x) => x.kind)).toEqual(['heading', 'paragraph', 'poetry']);
  });
});

describe('MarkupConverter', () => {
  it('OSIS notes are skipped and styles kept', () => {
    const out = osis('In the <w lemma="strong:H7225">beginning</w> <transChange type="added">God</transChange> created<note type="study">a note <hi type="bold">inside</hi></note> it.');
    expect(plain(out)).toBe('In the beginning God created it.');
    expect(parseBlocks(out)[0]!.spans.map((s) => s.style)).toEqual(['italic']);
  });

  it('OSIS paragraphs and titles', () => {
    const blocks = parseBlocks(osis('<title>Heading</title><p>First para.</p><p>Second &amp; last.</p>'));
    expect(blocks.map((b) => b.text)).toEqual(['Heading', 'First para.', 'Second & last.']);
    expect(blocks[0]!.kind).toBe('heading');
  });

  it('OSIS milestone divs do not break', () => {
    const out = osis('<div type="x-milestone" subType="x-preverse" sID="pv1"/>Hello <div type="x-p" sID="p1"/>world');
    expect(parseBlocks(out).map((b) => b.text)).toEqual(['Hello', 'world']);
  });

  it('OSIS poetry lines', () => {
    const blocks = parseBlocks(osis('<lg><l>The LORD is my shepherd;</l><l>I shall not want.</l></lg>'));
    expect(blocks.map((b) => b.kind)).toEqual(['poetry', 'poetry']);
  });

  it('ThML and entities', () => {
    const out = new MarkupConverter('THML').convert('<p>Faith&mdash;<i>sola</i> <scripRef passage="Rom 3:28">Rom 3:28</scripRef>.<note>skip</note></p>');
    expect(plain(out)).toBe('Faith—sola Rom 3:28.');
  });

  it('GBF tags and footnotes', () => {
    const out = new MarkupConverter('GBF').convert('<TS>Title<Ts>In <FI>the<Fi> beginning<RF>a footnote<Rf> God<WH7225>.<CM>New para');
    const blocks = parseBlocks(out);
    expect(blocks.map((b) => b.text)).toEqual(['Title', 'In the beginning God.', 'New para']);
    expect(blocks[0]!.kind).toBe('heading');
  });

  it('strips unknown tags and keeps stray angle brackets', () => {
    expect(plain(osis('a &lt; b <foo bar="x>y">and</foo> c'))).toBe('a < b and c');
    expect(osis('2 < 3')).not.toContain('<foo');
  });
});
