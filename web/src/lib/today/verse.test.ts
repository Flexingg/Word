import { describe, expect, it } from 'vitest';
import { parseReference } from '../bible';
import { verseLabel, VERSE_REFS, verseShareText } from './verse';

describe('verse of the day list', () => {
  it('has a year of entries and every one parses against the shared reference parser', () => {
    expect(VERSE_REFS.length).toBeGreaterThanOrEqual(365);
    const bad = VERSE_REFS.filter((r) => !parseReference(r));
    expect(bad).toEqual([]);
  });
  it('labels and share text', () => {
    expect(verseLabel(43, 3, 16, 16)).toBe('John 3:16');
    expect(verseLabel(19, 23, 1, 4)).toBe('Psalms 23:1-4');
    expect(verseShareText({ text: 'x', label: 'John 3:16' })).toBe('“x”\n— John 3:16 (BSB)');
  });
});
