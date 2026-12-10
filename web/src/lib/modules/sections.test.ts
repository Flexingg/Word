import { describe, expect, it } from 'vitest';
import { splitLargeSection } from './sections';

// Port of Android ModuleRepositoryTest.oversizedSectionSplitsCleanlyAtNewlinesBelowLimit.
describe('splitLargeSection', () => {
  it('splits an oversized section cleanly at newlines below the limit', () => {
    const para = 'Word '.repeat(40).trim(); // 199 chars
    const huge = Array.from({ length: 1000 }, () => para).join('\n'); // ~200_000 chars
    const parts = splitLargeSection('Long Chapter', huge, 180_000);
    expect(parts.length).toBeGreaterThanOrEqual(2);
    expect(parts[0]![0]).toBe('Long Chapter');
    expect(parts[1]![0]).toBe('Long Chapter (2)');
    expect(parts.every((p) => p[1].length <= 180_000)).toBe(true);
    expect(parts.map((p) => p[1]).join('\n')).toBe(huge);
  });

  it('splits a single enormous line at spaces', () => {
    const parts = splitLargeSection('T', 'abc '.repeat(100).trim(), 100);
    expect(parts.length).toBeGreaterThan(2);
    expect(parts.every((p) => p[1].length <= 100)).toBe(true);
  });

  it('leaves a small section alone', () => {
    expect(splitLargeSection('Title', 'body')).toEqual([['Title', 'body']]);
  });
});
