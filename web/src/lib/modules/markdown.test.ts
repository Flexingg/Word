import { describe, expect, it } from 'vitest';
import { parseBlocks, plainTextFromMk } from '../books/markup';
import { MarkdownImporter } from './markdown';
import { CollectingSink, NO_PROGRESS, utf8Bytes } from './types';

// Port of Android MarkdownTest.
const creed = `# The Apostles' Creed

Lead-in text with **bold** and *italic* words and a [link](http://example.com).

## Article 1

I believe in God, the Father almighty,
creator of heaven and earth.

- first point
- second point

## Article 2

> I believe in Jesus Christ

\`\`\`
# not a heading
\`\`\`
`;

async function run(name: string, text: string): Promise<CollectingSink> {
  const source = { name, data: utf8Bytes(text) };
  const importer = new MarkdownImporter();
  expect(importer.accepts(source)).toBe(true);
  const sink = new CollectingSink();
  await importer.import(source, sink, NO_PROGRESS);
  return sink;
}

describe('MarkdownImporter', () => {
  it('headings make the table of contents', async () => {
    const sink = await run('apostles_creed.md', creed);
    expect(sink.meta!.type).toBe('BOOK');
    expect(sink.meta!.name).toBe("The Apostles' Creed");
    expect(sink.sections.map((s) => [s.level, s.title])).toEqual([[1, "The Apostles' Creed"], [2, 'Article 1'], [2, 'Article 2']]);
  });

  it('the body keeps paragraphs, lists and inline styles', async () => {
    const sink = await run('apostles_creed.md', creed);
    const lead = parseBlocks(sink.sections[0]!.text);
    expect(lead[0]!.text).toBe('Lead-in text with bold and italic words and a link.');
    expect(new Set(lead[0]!.spans.map((s) => s.style))).toEqual(new Set(['bold', 'italic']));
    expect(parseBlocks(sink.sections[1]!.text).map((b) => b.text)).toEqual([
      'I believe in God, the Father almighty, creator of heaven and earth.',
      '• first point',
      '• second point',
    ]);
    expect(plainTextFromMk(sink.sections[2]!.text)).toContain('# not a heading');
  });

  it('plain text without headings is one section', async () => {
    const sink = await run('Nicene.txt', 'We believe in one God.\n\nMaker of heaven and earth.');
    expect(sink.sections).toHaveLength(1);
    expect(sink.sections[0]!.title).toBe('Nicene');
    expect(parseBlocks(sink.sections[0]!.text)).toHaveLength(2);
  });

  it('plain text chapter headings split into sections, with a hash', async () => {
    const txt = `CHAPTER I: On Prayer

Prayer lifts the heart (Psalm 23).

Chapter 2: Humility

See John 3:16 and Rom. 8:28.

III

Third part text.
`;
    const sink = await run('Treatise.txt', txt);
    expect(sink.sections.map((s) => s.title)).toEqual(['CHAPTER I: On Prayer', 'Chapter 2: Humility', 'III']);
    expect(sink.meta!.format).toBe('txt');
    expect(sink.meta!.contentHash).toHaveLength(64);
  });

  it('an empty file is refused', async () => {
    await expect(run('empty.md', '  \n')).rejects.toThrow(/empty/);
  });
});
