/** Ported from Android `ClozeTest`, plus vectors computed with the JVM (`java.util.Random`, `Collections.shuffle`). */
import { describe, expect, it } from 'vitest';
import { JavaRandom, fnv1a, hiddenWords, nextStage, render } from './cloze';

const verse = 'For God so loved the world, that he gave his only begotten Son, that whoever believes in him should not perish, but have eternal life.';
const isWord = (t: string) => /^[\p{L}\p{N}]/u.test(t);
const words = (parts: ReturnType<typeof render>) => parts.filter((p) => isWord(p.text));

describe('java.util.Random and FNV-1a (bit-exact with the JVM)', () => {
  it('matches Random(42)', () => {
    const r = new JavaRandom(42n);
    expect([r.nextInt(100), r.nextInt(7), r.nextInt(16)]).toEqual([30, 5, 10]);
    expect(r.nextInt(0x7fffffff)).toBeGreaterThanOrEqual(0);
  });
  it('hashes like the Kotlin fnv1a (signed 64 bit)', () => {
    expect(fnv1a('card1')).toBe(-5792211608399316502n);
    expect(fnv1a('')).toBe(-3750763034362895579n);
  });
  it('hides the same words as Android for a seed (vectors from the JVM)', () => {
    const w = 'For God so loved the world that he gave his only begotten Son that whoever believes in him should not perish but have eternal life'.split(' ');
    expect([...hiddenWords(w, 1, 'card1')].sort((a, b) => a - b)).toEqual([1, 11, 18, 20, 23]);
    expect([...hiddenWords(w, 2, 'card1')].sort((a, b) => a - b)).toEqual([1, 3, 5, 8, 10, 11, 12, 14, 15, 18, 20, 23, 24]);
    expect([...hiddenWords(w, 3, 'card1')].sort((a, b) => a - b)).toEqual([1, 3, 4, 5, 6, 8, 9, 10, 11, 12, 13, 14, 15, 17, 18, 20, 21, 22, 23, 24]);
    const seed = '3f2b8c1e-5a4d-4e0b-9c7a-1d2e3f405162';
    expect([...hiddenWords(w, 1, seed)].sort((a, b) => a - b)).toEqual([11, 15, 20, 23, 24]);
    expect([...hiddenWords(w, 3, seed)].sort((a, b) => a - b)).toEqual([0, 1, 2, 3, 5, 6, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 20, 23, 24]);
  });
});

describe('progressive cloze', () => {
  it('shows everything at stage 0', () => {
    const parts = render(verse, 0, 'card');
    expect(parts.some((p) => p.hidden)).toBe(false);
    expect(parts.map((p) => p.text).join('')).toBe(verse);
  });
  it('hides its share of words per stage', () => {
    const n = words(render(verse, 0, 'card')).length;
    const hidden = [1, 2, 3].map((s) => words(render(verse, s, 'card')).filter((p) => p.hidden).length);
    expect(hidden).toEqual([Math.round(n * 0.2), Math.round(n * 0.5), Math.round(n * 0.8)]);
    expect(words(render(verse, 4, 'card')).every((p) => p.hidden)).toBe(true);
  });
  it('keeps punctuation and text, is deterministic per seed, and each stage hides what the one before did', () => {
    for (let st = 0; st <= 4; st++) {
      const parts = render(verse, st, 'card');
      expect(parts.map((p) => p.text).join('')).toBe(verse);
      expect(parts.filter((p) => !isWord(p.text)).some((p) => p.hidden)).toBe(false);
    }
    expect(render(verse, 2, 'abc')).toEqual(render(verse, 2, 'abc'));
    expect(render(verse, 1, 'abc')).not.toEqual(render(verse, 1, 'xyz'));
    const w = words(render(verse, 0, 'k')).map((p) => p.text);
    for (let st = 1; st <= 3; st++) {
      const low = hiddenWords(w, st, 'k');
      const high = hiddenWords(w, st + 1, 'k');
      expect([...low].every((i) => high.has(i))).toBe(true);
    }
  });
  it('hides content words before little words', () => {
    const hidden = words(render(verse, 2, 'k')).filter((p) => p.hidden).map((p) => p.text.toLowerCase());
    expect(hidden.some((h) => ['the', 'he', 'in', 'his', 'but', 'that', 'him', 'for'].includes(h))).toBe(false);
  });
  it('shows first letters at the recite stage and keeps apostrophes and hyphens inside words', () => {
    expect(render('Jesus wept.', 4, 'k').map((p) => p.hint)).toEqual(['J____', ' ', 'w___', '.']);
    expect(words(render("God's well-known “word”", 4, 'k')).map((p) => p.text)).toEqual(["God's", 'well-known', 'word']);
  });
  it('hides at least one word from stage 1 and handles empty text', () => {
    expect(render('Jesus wept.', 1, 'k').filter((p) => p.hidden)).toHaveLength(1);
    expect(render('', 3, 'k')).toEqual([]);
  });
  it('advances the stage on Good/Easy with enough stability and drops on Again', () => {
    expect(nextStage(0, 3, 2.3)).toBe(1);
    expect(nextStage(0, 3, 1.0)).toBe(0);
    expect(nextStage(1, 3, 4.9)).toBe(1);
    expect(nextStage(1, 4, 5.0)).toBe(2);
    expect(nextStage(1, 2, 100)).toBe(1);
    expect(nextStage(1, 1, 100)).toBe(0);
    expect(nextStage(0, 1, 100)).toBe(0);
    expect(nextStage(4, 4, 1000)).toBe(4);
  });
});
