import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { books } from '../bible';
import { parsePlan } from './json';
import { makeWeights } from './catalog';
import { dayChapters, totalDays } from './model';
import { split, toPlan } from './splitter';

const bookId = (n: string) => books.find(n)?.id;
const max = (id: number) => books.chapterCount(id);
const dirs = [join(__dirname, 'bundled'), join(__dirname, '../../../public/content/plans')];

describe('every bundled plan parses with the shared book table', () => {
  for (const dir of dirs) {
    if (!existsSync(dir)) continue;
    for (const f of readdirSync(dir).filter((x) => x.endsWith('.json') && x !== 'index.json')) {
      it(`${dir.includes('bundled') ? 'bundled' : 'content'}/${f}`, () => {
        const p = parsePlan(readFileSync(join(dir, f), 'utf8'), bookId, max);
        expect(totalDays(p)).toBeGreaterThan(0);
        expect(p.days.some((d) => dayChapters(d).length > 0)).toBe(true);
      });
    }
  }
});

describe('weights', () => {
  it('falls back to verse-based minutes without a manifest and uses durations with one', () => {
    const none = makeWeights(null);
    expect(none.verses({ book: 43, chapter: 3 })).toBe(36);
    expect(none.minutes({ book: 43, chapter: 3 })).toBeCloseTo((36 * 9000) / 60000, 6);
    const w = makeWeights({ chapters: { '43003': { file: 'x', d: 360, b: 1 } } });
    expect(w.minutes({ book: 43, chapter: 3 })).toBeCloseTo(6, 6);
    expect(w.minutes({ book: 43, chapter: 4 })).toBeGreaterThan(0);
  });
  it('a custom plan of the whole of John by 21 days is balanced by verses', () => {
    const chapters = Array.from({ length: 21 }, (_, i) => ({ book: 43, chapter: i + 1 }));
    const w = makeWeights(null);
    const groups = split(chapters, 7, w.verses);
    expect(groups.length).toBe(7);
    const plan = toPlan('x', 'John', '', 'edit_note', groups, (id) => books.name(id));
    expect(plan.days[0]!.sections[0]!.reference.startsWith('John 1')).toBe(true);
  });
});
