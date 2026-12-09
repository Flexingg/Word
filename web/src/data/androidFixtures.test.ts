/**
 * Parity with the Android sync fixtures (core/sync/src/test/resources/fixtures): the web codecs must read every doc Android
 * writes for catechisms and memory cards, and write the same fields back (ignoring nulls and the sync envelope).
 */
import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { codecs } from './codec';

const dir = resolve(__dirname, '../../../core/sync/src/test/resources/fixtures');
const ENVELOPE = new Set(['created', 'updated', 'deleted']);

for (const name of ['catechisms', 'memoryCards', 'memoryReviews'] as const) {
  const file = resolve(dir, `${name}.json`);
  describe.skipIf(!existsSync(file))(`Android fixture ${name}.json`, () => {
    const docs = JSON.parse(readFileSync(file, 'utf8')) as { id: string; fields: Record<string, unknown> }[];
    it('has docs', () => expect(docs.length).toBeGreaterThan(0));
    for (const d of docs) {
      it(`${d.id} parses and re-encodes to the same fields`, () => {
        const codec = codecs[name] as { parse(r: Record<string, unknown>): unknown; encode(d: unknown): Record<string, unknown> };
        const parsed = codec.parse(d.fields);
        expect(parsed).not.toBeNull();
        const expected = Object.fromEntries(Object.entries(d.fields).filter(([k, v]) => !ENVELOPE.has(k) && v !== null));
        expect(codec.encode(parsed)).toEqual(expected);
      });
    }
  });
}

describe('card conventions shared with Android', () => {
  it('a catechism card has kind, catechismId and itemId and zero verse ids; a verse card has none of the three', async () => {
    const { newCatechismCard, newVerseCard } = await import('../lib/catechism/cards');
    expect(newCatechismCard('c', 'i', 1)).toMatchObject({ kind: 'catechism', catechismId: 'c', itemId: 'i', verseStart: 0, verseEnd: 0 });
    const verse = newVerseCard(43003016, 43003016, 1);
    expect(['kind', 'catechismId', 'itemId'].some((k) => k in verse)).toBe(false);
  });
});
