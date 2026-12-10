import { describe, expect, it } from 'vitest';
import { buildExportSet, buildVault, bookmarksFile, highlightPath, highlightsFile, readme, relativePath, render } from '../notes/export';
import { NOTE_ID, note, T0, TestCtx } from './testCtx';

/** Cases of Android `ExporterTest`, so web exports, Android exports and the vault share one file layout and front matter. */
describe('export format parity with Android', () => {
  it('verse note file', () => {
    expect(render(note(), TestCtx)).toBe(
      [
        '---', `id: "${NOTE_ID}"`, 'kind: verse', 'title: "Jesus wept"', 'created: 2026-10-12T10:00:00Z', 'updated: 2026-10-12T10:01:00Z',
        'tags:', '  - grief', '  - john', 'refs:', '  - "John 11:35"', '---', '', '# Jesus wept', '', '> [[John 11#35]]', '>', '> Jesus wept.', '', 'Shortest verse, deepest grief.', '',
      ].join('\n'),
    );
  });
  it('timestamps print like Java Instant.toString', () => {
    expect(render(note({ created: T0 + 123, updated: T0 + 120 }), TestCtx)).toContain('created: 2026-10-12T10:00:00.123Z\nupdated: 2026-10-12T10:00:00.120Z\n');
  });
  it('ranges, chapters, day and plan notes', () => {
    let md = render(note({ anchorEnd: 43011037 }), TestCtx);
    expect(md).toContain('> [[John 11#35]]–[[John 11#37]]\n');
    expect(md).toContain('> [35] Jesus wept. [36] So the Jews said');
    md = render(note({ anchorStart: 43011037, anchorEnd: 43012001 }), TestCtx);
    expect(md).toContain('[11:37] ');
    expect(md).toContain('"John 11:37-12:1"');
    md = render(note({ kind: 'chapter', title: '', anchorStart: 43011000, anchorEnd: 43012999 }), TestCtx);
    expect(md).toContain('# John 11-12\n');
    expect(md).toContain('> [[John 11]]–[[John 12]]\n');
    expect(md).not.toContain('Jesus wept');
    md = render(note({ kind: 'plan', title: 'Bible in a Year - Day 5', body: '', anchorStart: undefined, anchorEnd: undefined, tags: [], day: '2026-11-09', planId: 'bible-in-a-year', planDay: 5 }), TestCtx);
    expect(md).toContain('date: 2026-11-09\nplan: "bible-in-a-year"\nplan_day: 5\ntags: []\n');
  });
  it('untitled notes, special characters, paths', () => {
    expect(relativePath(note({ kind: 'free', title: '', anchorStart: undefined, anchorEnd: undefined }), TestCtx)).toBe('Notes/2026/untitled--1f0c2a9e.md');
    expect(relativePath(note(), TestCtx)).toBe('Notes/2026/jesus-wept--1f0c2a9e.md');
    expect(relativePath(note({ title: '', anchorEnd: 43011037 }), TestCtx)).toBe('Notes/2026/john-11-35-37--1f0c2a9e.md');
    const md = render(note({ title: 'He said "Why?": a \\ test\nsecond line', tags: ['two words', 'ok-tag', 'a:b'] }), TestCtx);
    expect(md).toContain('title: "He said \\"Why?\\": a \\\\ test\\nsecond line"');
    expect(md).toContain('  - "two words"\n  - ok-tag\n  - "a:b"\n');
    expect(md).toContain('# He said "Why?": a \\ test second line\n');
  });
  it('highlights, bookmarks and the export set', () => {
    expect(
      highlightsFile(43, [{ start: 43011035, end: 43011037, colorId: 'blue' }, { start: 43003016, end: 43003016, colorId: 'yellow' }, { start: 43003017, end: 43003017, colorId: 'green' }], TestCtx),
    ).toBe(
      [
        '---', 'generator: Word', 'type: highlights', 'book: "John"', '---', '', '# John — Highlights', '', '## John 3', '',
        '- **Yellow** — [[John 3#16]]: For God so loved the world that He gave His one and only Son.',
        '- **Green** — [[John 3#17]]: For God did not send His Son into the world to condemn the world.', '', '## John 11', '',
        '- **Blue** — [[John 11#35]]–[[John 11#37]]: [35] Jesus wept. [36] So the Jews said, “See how He loved him!” [37] But some of them asked, “Could not the One who opened the eyes of the blind man have kept this man from dying?”', '',
      ].join('\n'),
    );
    expect(bookmarksFile([{ verseId: 43003016, label: 'Gospel in a verse' }], TestCtx)).toContain('- [[John 3#16]] — **Gospel in a verse**: For God so loved');
    expect(highlightPath(19, TestCtx)).toBe('Highlights/19 Psalms.md');
    const set = buildExportSet([note()], [{ start: 43003016, end: 43003016, colorId: 'red' }], [{ verseId: 43003016, label: '' }], TestCtx);
    expect([...set.aggregates.keys()]).toEqual(['README.md', 'Highlights/43 John.md', 'Bookmarks.md']);
    expect(set.notes[0]!.hash).toHaveLength(64);
    expect(buildExportSet([], [], [], TestCtx).aggregates.size).toBe(1);
    expect(buildVault([note()], [], [], TestCtx).size).toBe(2);
  });
  it('README texts', () => {
    expect(readme()).toContain('one-way export: Word writes these files,\nand edits you make here are not read back (and may be overwritten the next time a note changes).');
    expect(readme(true)).toContain('`{name} (conflict YYYY-MM-DD HHmm).md`.\n`Highlights/`, `Bookmarks.md` and this file are export only.');
    expect(readme().endsWith('Files whose names or frontmatter Word did not write are never modified or deleted.')).toBe(true);
  });
});
