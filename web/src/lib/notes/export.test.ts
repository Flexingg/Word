import { describe, expect, it } from 'vitest';
import { buildVault, defaultContext, highlightsFile, render, safeFileName, shortId, slugify, yaml, type ExportNote } from './export';
import { crc32, zipFiles } from './zip';
import * as RefText from './refText';

const ctx = defaultContext((start, end, limit) => {
  const out: [number, string][] = [];
  for (let id = start; id <= end && out.length < limit; id++) out.push([id, `text ${id % 1000}`]);
  return out;
});
const T = Date.UTC(2026, 10, 9, 12, 0, 0);
const note = (o: Partial<ExportNote> = {}): ExportNote => ({
  id: 'ab12cd34-0000-4000-8000-000000000000',
  kind: 'verse',
  title: '',
  body: 'My thoughts',
  anchorStart: 43003016,
  anchorEnd: 43003017,
  tags: ['faith', 'two words'],
  created: T,
  updated: T + 1000,
  ...o,
});

describe('ref text', () => {
  it('labels and links', () => {
    expect(RefText.label(43011035)).toBe('John 11:35');
    expect(RefText.label(43011035, 43011037)).toBe('John 11:35-37');
    expect(RefText.label(43011050, 43012003)).toBe('John 11:50-12:3');
    expect(RefText.label(1001000, 1009999)).toBe('Genesis 1-9');
    expect(RefText.label(43011000, 43011999)).toBe('John 11');
    expect(RefText.wikilink(43011035, 43011037)).toBe('[[John 11#35]]–[[John 11#37]]');
    expect(RefText.wikilink(43011000)).toBe('[[John 11]]');
    expect(RefText.quoteText([[43003016, ' a '], [43003017, 'b']])).toBe('[16] a [17] b');
    expect(RefText.quoteText([[43003016, 'a']], true)).toBe('a …');
  });
});

describe('export formatting', () => {
  it('renders frontmatter, wikilink and quote', () => {
    const md = render(note(), ctx);
    expect(md).toBe(
      [
        '---',
        'id: "ab12cd34-0000-4000-8000-000000000000"',
        'kind: verse',
        'title: "John 3:16-17"',
        'created: 2026-11-09T12:00:00.000Z',
        'updated: 2026-11-09T12:00:01.000Z',
        'tags:',
        '  - faith',
        '  - "two words"',
        'refs:',
        '  - "John 3:16-17"',
        '---',
        '',
        '# John 3:16-17',
        '',
        '> [[John 3#16]]–[[John 3#17]]',
        '>',
        '> [16] text 16 [17] text 17',
        '',
        'My thoughts',
        '',
      ].join('\n'),
    );
  });

  it('free notes have no refs or quote; day notes add date', () => {
    const md = render(note({ kind: 'day', title: 'Journal', day: '2026-11-09', anchorStart: undefined, anchorEnd: undefined, tags: [] }), ctx);
    expect(md).toContain('date: 2026-11-09\ntags: []\nrefs: []\n---\n\n# Journal\n\nMy thoughts\n');
  });

  it('escapes yaml and file names', () => {
    expect(yaml('a "b"\n\\')).toBe('"a \\"b\\"\\n\\\\"');
    expect(safeFileName('a/b:c?')).toBe('a-b-c-');
    expect(slugify('Café — Psalm 23!')).toBe('cafe-psalm-23');
    expect(slugify('!!!')).toBe('note');
    expect(shortId('AB12CD34-0000')).toBe('ab12cd34');
  });

  it('builds the vault with highlights per book', () => {
    const files = buildVault(
      [note({ title: 'Hello' }), note({ title: 'Hello', id: 'ab12cd34-1111' })],
      [{ start: 43003016, end: 43003016, colorId: 'yellow' }, { start: 19023001, end: 19023002, colorId: 'blue' }],
      [{ verseId: 43001001, label: 'start' }],
      ctx,
    );
    expect([...files.keys()]).toEqual([
      'README.md',
      'Notes/2026/hello--ab12cd34.md',
      'Notes/2026/hello--ab12cd34-1.md',
      'Highlights/19 Psalms.md',
      'Highlights/43 John.md',
      'Bookmarks.md',
    ]);
    expect(files.get('Highlights/43 John.md')).toContain('- **Yellow** — [[John 3#16]]: text 16');
    expect(highlightsFile(19, [{ start: 19023001, end: 19023002, colorId: 'blue' }], ctx)).toContain('## Psalms 23');
    expect(files.get('Bookmarks.md')).toContain('- [[John 1#1]] — **start**: text 1');
  });
});

describe('zip', () => {
  it('computes crc32 and writes a readable archive structure', () => {
    expect(crc32(new TextEncoder().encode('123456789'))).toBe(0xcbf43926);
    const z = zipFiles({ 'b.md': 'B', 'a/x.md': 'héllo' });
    const dv = new DataView(z.buffer);
    expect(dv.getUint32(0, true)).toBe(0x04034b50);
    expect(dv.getUint32(z.length - 22, true)).toBe(0x06054b50);
    expect(dv.getUint16(z.length - 22 + 10, true)).toBe(2);
    expect(new TextDecoder().decode(z)).toContain('Word/a/x.md');
  });
});
