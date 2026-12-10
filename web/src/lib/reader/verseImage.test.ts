import { describe, expect, it } from 'vitest';
import { layoutVerse, verseImageFileName, wrapLines } from './verseImage';

const mono = (fs: number, s: string) => s.length * fs * 0.5;

describe('wrapLines', () => {
  it('wraps greedily and keeps explicit breaks', () => {
    expect(wrapLines('aa bb cc dd', 5, (s) => s.length)).toEqual(['aa bb', 'cc dd']);
    expect(wrapLines('a\nb', 10, (s) => s.length)).toEqual(['a', 'b']);
  });
  it('never drops an over-long word', () => expect(wrapLines('abcdefghij kl', 3, (s) => s.length)).toEqual(['abcdefghij', 'kl']));
});

describe('layoutVerse', () => {
  it('keeps a short verse at the largest size, centred above the rule', () => {
    const l = layoutVerse('For God so loved the world', mono);
    expect(l.fontSize).toBeCloseTo(64.8);
    expect(l.textTop + l.lines.length * l.lineHeight).toBeLessThan(l.ruleY);
  });
  it('shrinks a long passage until it fits, never below 3%', () => {
    const long = Array.from({ length: 120 }, (_, i) => `word${i}`).join(' ');
    const l = layoutVerse(long, mono);
    expect(l.fontSize).toBeLessThan(64.8);
    expect(l.fontSize).toBeGreaterThan(32.4 - 2.2); // Android steps by 0.2% and may end one step under the 3% floor
    const huge = layoutVerse(long.repeat(20), mono);
    expect(huge.fontSize).toBeLessThanOrEqual(32.4);
    expect(huge.fontSize).toBeGreaterThan(32.4 - 2.2);
  });
  it('matches the Android geometry for rule, reference and signature', () => {
    const l = layoutVerse('x', mono);
    expect(l.ruleY).toBeCloseTo(1080 - 280.8 + 32.4);
    expect(l.refY).toBeCloseTo(l.ruleY + 81);
    expect(l.sigY).toBeCloseTo(1026);
  });
});

describe('verseImageFileName', () => {
  it('slugs the reference', () => expect(verseImageFileName('John 3:16-18')).toBe('john-3-16-18.png'));
});
