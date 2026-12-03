import { describe, expect, it } from 'vitest';
import { findMostRecentReferenceAbove, tryExpand } from './shorthand';
import { insertAtCursor, insertBelow, quote, typedReferenceAt } from './verseInsert';

describe('verse shorthand', () => {
  it('expands v3 using the most recent reference above', () => {
    const text = 'Reading John 3:16 today.\nv5 ';
    const r = tryExpand(text, text.length);
    expect(r?.text).toBe('Reading John 3:16 today.\nJohn 3:5 ');
    expect(r?.start).toBe(r?.text.length);
  });

  it('expands ranges and keeps a newline delimiter', () => {
    const text = '[[Romans 8]]\nv28-30\n';
    const r = tryExpand(text, text.length);
    expect(r?.text).toBe('[[Romans 8]]\nRomans 8:28-30\n');
  });

  it('uses the nearest reference, not the first', () => {
    const text = 'Genesis 1:1 then Psalm 23 and v4 ';
    expect(tryExpand(text, text.length)?.text).toBe('Genesis 1:1 then Psalm 23 and Psalms 23:4 ');
  });

  it('does nothing without a prior reference, a delimiter, or a v token', () => {
    expect(tryExpand('v3 ', 3)).toBeNull();
    expect(tryExpand('John 3 v3', 9)).toBeNull();
    expect(tryExpand('John 3 hello ', 13)).toBeNull();
    expect(findMostRecentReferenceAbove('   ')).toBeUndefined();
  });
});

describe('verse insert', () => {
  it('finds a verse reference ending at the cursor', () => {
    const t = typedReferenceAt('John 3:16', 9);
    expect(t?.ref).toMatchObject({ book: 43, chapter: 3, verseStart: 16 });
    expect(t?.wholeLine).toBe(true);
    expect(typedReferenceAt('Jn 3:16-18.', 11)?.ref.verseEnd).toBe(18);
    expect(typedReferenceAt('as in [[John 3#16]] ', 20)?.wholeLine).toBe(false);
  });

  it('ignores chapters, quotes and already-quoted verses', () => {
    expect(typedReferenceAt('John 3', 6)).toBeUndefined();
    expect(typedReferenceAt('> John 3:16', 11)).toBeUndefined();
    expect(typedReferenceAt('John 3:16\n> For God', 9)).toBeUndefined();
  });

  it('inserts the quote below the line', () => {
    const text = 'John 3:16\nnext';
    const typed = typedReferenceAt(text, 9)!;
    const r = insertBelow(text, typed, quote('For God so\nloved', 'x'));
    expect(r.text).toBe('John 3:16\n> For God so loved — x\nnext');
    expect(insertBelow('John 3:16', typedReferenceAt('John 3:16', 9)!, '> q').text).toBe('John 3:16\n> q\n');
    expect(insertAtCursor({ text: 'abc', start: 3, end: 3 }, '> q').text).toBe('abc\n> q\n');
  });
});
