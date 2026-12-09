import { describe, expect, it } from 'vitest';
import { exportCatechismMarkdown, exportFileName, mergeImport, parseCatechismMarkdown } from './markdown';

const SAMPLE = `# Westminster Shorter Catechism
A short catechism.

Second paragraph.

## 1. What is the chief end of man?
Man's chief end is to glorify God (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26).

## 2. What rule hath God given to direct us how we may glorify and enjoy him?
The Word of God, which is contained in the Scriptures of the Old and New Testaments (2 Tim 3:16; Eph 2:20),
is the only rule to direct us how we may glorify and enjoy him (1 John 1:3–4).
`;

describe('catechism Markdown import', () => {
  it('reads the title, description and numbered items', () => {
    const p = parseCatechismMarkdown(SAMPLE);
    expect(p.title).toBe('Westminster Shorter Catechism');
    expect(p.description).toBe('A short catechism.\n\nSecond paragraph.');
    expect(p.found).toBe(2);
    expect(p.items[0]).toEqual({ n: 1, q: 'What is the chief end of man?', a: "Man's chief end is to glorify God (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26)." });
    expect(p.items[1]!.n).toBe(2);
    expect(p.items[1]!.a).toContain('(2 Tim 3:16; Eph 2:20),\nis the only rule');
    expect(p.warnings).toEqual([]);
  });

  it('numbers items in order when the number is missing, and continues after a given number', () => {
    const p = parseCatechismMarkdown('# T\n## First?\na\n## Second?\nb\n## 10. Tenth?\nc\n## Next?\nd');
    expect(p.items.map((i) => i.n)).toEqual([1, 2, 10, 11]);
  });

  it('imports what it can from an unrecognised file and reports the count', () => {
    const none = parseCatechismMarkdown('just some text\n\nwith no headings');
    expect(none.found).toBe(0);
    expect(none.title).toBe('');
    const partial = parseCatechismMarkdown('## 3. Only an item\nanswer\n## \nno question');
    expect(partial.found).toBe(1);
    expect(partial.items[0]!.n).toBe(3);
    expect(partial.warnings).toHaveLength(1);
  });

  it('keeps deeper headings and fenced "## " lines inside the answer, handles CRLF and a BOM', () => {
    const p = parseCatechismMarkdown('﻿# T\r\n## 1. Q?\r\n### Sub\r\n```\r\n## not an item\r\n```\r\ntext');
    expect(p.found).toBe(1);
    expect(p.items[0]!.a).toBe('### Sub\n```\n## not an item\n```\ntext');
  });

  it('gives a duplicate number the next free one', () => {
    const p = parseCatechismMarkdown('# T\n## 1. A?\n## 1. B?\n');
    expect(p.items.map((i) => i.n)).toEqual([1, 2]);
    expect(p.warnings).toHaveLength(1);
  });

  it('cuts to the contract limits', () => {
    const many = Array.from({ length: 520 }, (_, i) => `## ${i + 1}. Q${i}?\na`).join('\n');
    const p = parseCatechismMarkdown(`# T\n${many}`);
    expect(p.items).toHaveLength(500);
    expect(p.warnings.some((w) => w.includes('500'))).toBe(true);
    expect(parseCatechismMarkdown(`## 1. Q?\n${'x'.repeat(9000)}`).items[0]!.a).toHaveLength(8000);
  });
});

describe('catechism Markdown export', () => {
  it('writes the format of the spec', () => {
    const p = parseCatechismMarkdown(SAMPLE);
    expect(exportCatechismMarkdown(p)).toBe(SAMPLE);
  });

  it('round-trips: parse(export(x)) equals x, including tricky answers', () => {
    const cat = {
      title: 'Heidelberg',
      description: 'Line one\n# not a title\n\nLine two',
      items: [
        { n: 1, q: 'What is thy only comfort?', a: 'That I belong (Rom 14:7-8)\n\n- one\n- two\n\n## a heading-looking line\n# another' },
        { n: 7, q: 'Seven?', a: '' },
        { n: 12, q: 'Twelve?', a: 'Some `code` and **bold** text.' },
      ],
    };
    const again = parseCatechismMarkdown(exportCatechismMarkdown(cat));
    expect(again.title).toBe(cat.title);
    expect(again.description).toBe(cat.description);
    expect(again.items).toEqual(cat.items);
    expect(exportCatechismMarkdown(again)).toBe(exportCatechismMarkdown(cat));
  });

  it('names the file after the title', () => {
    expect(exportFileName('Westminster Shorter Catechism')).toBe('westminster-shorter-catechism.md');
    expect(exportFileName('???')).toBe('catechism.md');
  });
});

describe('re-import matches items by number', () => {
  const ids = () => {
    let n = 0;
    return () => `new${++n}`;
  };
  const existing = [
    { id: 'a', n: 1, q: 'Q1?', a: 'A1' },
    { id: 'b', n: 2, q: 'Q2?', a: 'A2' },
    { id: 'c', n: 4, q: 'Q4?', a: 'A4' },
  ];

  it('updates changed items in place (keeping the id), adds new numbers and leaves the rest', () => {
    const r = mergeImport(existing, [{ n: 1, q: 'Q1?', a: 'A1' }, { n: 2, q: 'Q2 better?', a: 'A2 better' }, { n: 3, q: 'Q3?', a: 'A3' }], ids());
    expect(r).toMatchObject({ added: 1, updated: 1, unchanged: 1 });
    expect(r.items.map((i) => [i.n, i.id])).toEqual([[1, 'a'], [2, 'b'], [3, 'new1'], [4, 'c']]);
    expect(r.items[1]).toEqual({ id: 'b', n: 2, q: 'Q2 better?', a: 'A2 better' });
  });

  it('is idempotent for the same file', () => {
    const file = [{ n: 1, q: 'Q1?', a: 'A1' }, { n: 2, q: 'Q2?', a: 'A2' }];
    const r = mergeImport(existing, file, ids());
    expect(r).toMatchObject({ added: 0, updated: 0, unchanged: 2 });
    expect(r.items).toEqual(existing);
  });
});
