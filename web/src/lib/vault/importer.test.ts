import { describe, expect, it } from 'vitest';
import { highlightsFile, render, type ExportNote } from '../notes/export';
import { allTags, isGenerated, normalizeBody, parse, sameContentAs, withId } from './importer';
import { displayTitle } from '../notes/export';
import { NOTE_ID, note, T0, TestCtx } from './testCtx';

const roundTrip = (n: ExportNote) => parse(render(n, TestCtx));

function assertRoundTrips(n: ExportNote) {
  const p = roundTrip(n);
  expect(p.body).toBe(normalizeBody(n.body));
  expect(p.id).toBe(n.id);
  expect(p.kind).toBe(n.kind);
  expect(p.title).toBe(displayTitle(n, TestCtx));
  expect(p.created).toBe(T0);
  expect(p.updated).toBe(T0 + 60_000);
  expect(p.tags).toEqual(n.tags);
  expect(sameContentAs(p, n, TestCtx), 'same content as itself').toBe(true);
}

describe('NoteImporter (Android NoteImporterTest)', () => {
  it('every kind round-trips', () => {
    assertRoundTrips(note());
    assertRoundTrips(note({ anchorStart: 43011035, anchorEnd: 43011037, body: 'A range.' }));
    assertRoundTrips(note({ kind: 'chapter', title: '', anchorStart: 43011000, anchorEnd: 43011000 }));
    assertRoundTrips(note({ kind: 'chapter', title: '', anchorStart: 43011000, anchorEnd: 43012999, body: 'Two chapters.' }));
    assertRoundTrips(note({ kind: 'free', title: 'Ideas', anchorStart: undefined, anchorEnd: undefined, body: 'Plain.' }));
    assertRoundTrips(note({ kind: 'day', title: 'Journal', anchorStart: undefined, anchorEnd: undefined, day: '2026-11-09' }));
    assertRoundTrips(note({ kind: 'plan', title: 'Day 5', anchorStart: undefined, anchorEnd: undefined, day: '2026-11-09', planId: 'bible-in-a-year', planDay: 5 }));
  });

  it('dated fields round-trip', () => {
    const p = roundTrip(note({ kind: 'plan', anchorStart: undefined, anchorEnd: undefined, day: '2026-11-09', planId: 'bible-in-a-year', planDay: 5 }));
    expect([p.day, p.planId, p.planDay]).toEqual(['2026-11-09', 'bible-in-a-year', 5]);
  });

  it('book notes round-trip their anchor fields', () => {
    const n = note({ kind: 'book', title: 'On grief', anchorStart: undefined, anchorEnd: undefined, bookId: 'b1', bookTitle: 'Letters', bookSection: 2, bookStart: 3, bookEnd: 5, bookQuote: 'A quote\nover two lines' });
    const md = render(n, TestCtx);
    expect(md).toContain('book_id: "b1"\nbook_title: "Letters"\nbook_section: 2\nbook_start: 3\nbook_end: 5\nbook_quote: "A quote\\nover two lines"\ntags:');
    expect(md).toContain('  - "Letters · Section 3 ¶3–5"');
    expect(md).toContain('> [[book:b1/2:3-5|Letters · Section 3 ¶3–5]]\n>\n> A quote\n> over two lines\n\nShortest verse');
    const p = parse(md);
    expect([p.bookId, p.bookTitle, p.bookSection, p.bookStart, p.bookEnd, p.bookQuote]).toEqual(['b1', 'Letters', 2, 3, 5, 'A quote\nover two lines']);
    expect(p.body).toBe('Shortest verse, deepest grief.');
  });

  it('awkward bodies round-trip', () => {
    const bodies = [
      '', '# Starts with a heading\n\nand more', '> starts with a quote\n> second line', '> [[John 3:16]]\n\nstarts like a quote block',
      '---\nnot: frontmatter\n---\ntext', 'Unicode: Ελληνικά, עברית, 日本語, émoji 🙏\n\n- list\n- items',
      'See [[John 3:16]] and [[Other note|alias]] with #tag and #theme/grace', '```kotlin\n# not a heading\n> not a quote\nval x = 1\n```\n\nafter code',
      'line one\n\n\n\nline five after blank lines', '  indented first line\n\ttabbed', 'Ends with spaces   \nand a hash #', '# a\n# b\n> c',
    ];
    for (const kind of ['verse', 'free', 'chapter'] as const)
      for (const b of bodies) {
        const anchored = kind !== 'free';
        assertRoundTrips(note({ kind, body: b, anchorStart: anchored ? 43011035 : undefined, anchorEnd: anchored ? 43011035 : undefined, title: kind === 'chapter' ? '' : 'Title' }));
      }
  });

  it('normalises Windows line endings in the body', () => {
    expect(roundTrip(note({ kind: 'free', anchorStart: undefined, anchorEnd: undefined, body: 'a\r\nb\r\n' })).body).toBe('a\nb');
  });

  it('tricky titles and tags round-trip', () => {
    assertRoundTrips(note({ title: 'Learning C#', tags: ['grief'] }));
    assertRoundTrips(note({ title: 'Colon: quote "inside" and \\ backslash', tags: [] }));
    assertRoundTrips(note({ title: 'Two\nlines', tags: ['a b', 'ünï', 'x/y'] }));
    assertRoundTrips(note({ title: 'Ends with ##', tags: ['t'] }));
  });

  it('a title falling back to the reference is not a real title', () => {
    const n = note({ title: '' });
    const p = roundTrip(n);
    expect(p.title).toBe('John 11:35');
    expect(sameContentAs(p, n, TestCtx)).toBe(true);
  });

  it('inline tags are added to front matter tags', () => {
    expect(allTags(parse('---\ntags: [a]\n---\n\nBody with #b and #A and #theme/grace\n'))).toEqual(['a', 'b', 'theme/grace']);
  });

  it('does not see tags in headings, code, links, urls or numbers', () => {
    const p = parse('Intro\n\n# Heading #nope\n\n`#code` and https://x.org/#frag and [l](http://a/#b) and [[Page#sec]] and #2024 and a#b and #real\n\n```\n#fenced\n```\n');
    expect(allTags(p)).toEqual(['real']);
  });

  // ----- hand-written files -----

  it('plain file without front matter', () => {
    const p = parse('Just some text\nwith lines\n');
    expect(p.hasFrontMatter).toBe(false);
    expect(p.id).toBeUndefined();
    expect(p.title).toBeUndefined();
    expect(p.body).toBe('Just some text\nwith lines');
  });

  it('the first heading becomes the title when there is no title key', () => {
    const p = parse('# My idea\n\nBody\n\n# Second heading\n');
    expect(p.title).toBe('My idea');
    expect(p.body).toBe('Body\n\n# Second heading');
  });

  it('a heading different from the title key stays in the body', () => {
    const p = parse('---\ntitle: Real\n---\n# Other\ntext\n');
    expect(p.title).toBe('Real');
    expect(p.body).toBe('# Other\ntext');
  });

  it('tolerates missing id and dates', () => {
    const p = parse('---\ntitle: Hi\n---\nBody');
    expect([p.id, p.created, p.updated, p.kind]).toEqual([undefined, undefined, undefined, undefined]);
    expect(p.body).toBe('Body');
  });

  it('BOM and Windows line endings', () => {
    const p = parse('﻿---\r\nid: abc\r\ntitle: T\r\ntags:\r\n  - one\r\n  - two\r\n---\r\n\r\n# T\r\n\r\nline1\r\nline2\r\n');
    expect([p.id, p.title, p.tags, p.body]).toEqual(['abc', 'T', ['one', 'two'], 'line1\nline2']);
  });

  it('tag formats', () => {
    const tags = (fm: string) => parse(`---\n${fm}\n---\nx`).tags;
    expect(tags('tags: [a, "b c"]')).toEqual(['a', 'b c']);
    expect(tags('tags: [a, b]')).toEqual(['a', 'b']);
    expect(tags("tags: [#a, 'b']")).toEqual(['a', 'b']);
    expect(tags('tags:\n- a\n- b')).toEqual(['a', 'b']);
    expect(tags('tags: a, b')).toEqual(['a', 'b']);
    expect(tags('tags: solo')).toEqual(['solo']);
    expect(tags('tags: []')).toEqual([]);
    expect(tags('tags:')).toEqual([]);
  });

  it('keeps unknown keys', () => {
    const p = parse('---\naliases:\n  - Alt name\n  - Other\ncssclass: wide\nid: x1\n---\nbody');
    expect(p.extra['aliases']).toEqual(['Alt name', 'Other']);
    expect(p.extra['cssclass']).toEqual(['wide']);
    expect(p.id).toBe('x1');
  });

  it('dates in several shapes', () => {
    expect(parse('---\ncreated: 2026-10-12T10:00:00Z\n---\n').created).toBe(T0);
    expect(parse('---\ncreated: 2026-10-12 10:00\n---\n').created).toBe(T0);
    expect(parse('---\ncreated: 2026-10-12T10:00:00.250Z\n---\n').created).toBe(T0 + 250);
    expect(parse('---\ncreated: 2026-10-12T12:00:00+02:00\n---\n').created).toBe(T0);
    expect(parse('---\ncreated: 2026-10-12\n---\n').created).toBe(T0 - 10 * 3600_000);
    expect(parse('---\ncreated: yesterday\n---\n').created).toBeUndefined();
  });

  it('unterminated front matter is just text', () => {
    const p = parse('---\ntitle: nope\nno closing line');
    expect(p.hasFrontMatter).toBe(false);
    expect(p.body.startsWith('---')).toBe(true);
  });

  it('recognises generated aggregates', () => {
    expect(isGenerated(parse(highlightsFile(43, [{ start: 43003016, end: 43003016, colorId: 'yellow' }], TestCtx)))).toBe(true);
    expect(isGenerated(roundTrip(note()))).toBe(false);
  });

  // ----- writing the id back -----

  it('withId adds front matter to a plain file', () => {
    const out = withId('Hello\n', 'abc');
    expect(out).toBe('---\nid: "abc"\n---\n\nHello\n');
    expect(parse(out).id).toBe('abc');
    expect(parse(out).body).toBe('Hello');
  });

  it('withId inserts into existing front matter and keeps the rest', () => {
    expect(withId('---\ntitle: T\ntags: [a]\n---\n\nbody\n', 'abc')).toBe('---\nid: "abc"\ntitle: T\ntags: [a]\n---\n\nbody\n');
  });

  it('withId replaces an existing id', () => {
    const out = withId('---\nid: old\ntitle: T\n---\nbody', 'new');
    expect(out).toBe('---\nid: "new"\ntitle: T\n---\nbody');
    expect(parse(out).id).toBe('new');
  });

  it('withId keeps Windows line endings and BOM', () => {
    const out = withId('﻿---\r\ntitle: T\r\n---\r\nbody\r\n', 'abc');
    expect(out).toBe('﻿---\r\nid: "abc"\r\ntitle: T\r\n---\r\nbody\r\n');
    expect(parse(out).id).toBe('abc');
  });

  it('withId is stable for exported files', () => {
    const md = render(note(), TestCtx);
    expect(withId(md, NOTE_ID)).toBe(md);
  });

  it('sameContent detects edits', () => {
    const n = note();
    expect(sameContentAs(parse(render({ ...n, body: 'Changed.' }, TestCtx)), n, TestCtx)).toBe(false);
    expect(sameContentAs(parse(render({ ...n, title: 'Other' }, TestCtx)), n, TestCtx)).toBe(false);
    expect(sameContentAs(parse(render({ ...n, tags: ['grief'] }, TestCtx)), n, TestCtx)).toBe(false);
  });
});
