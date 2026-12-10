import { describe, expect, it } from 'vitest';
import { safeFileName, sha256, shortId, slugify } from './slugs';

describe('slugs (Android ExporterTest.slugs)', () => {
  it('slugifies', () => {
    expect(slugify('Jesus wept!')).toBe('jesus-wept');
    expect(slugify('Café naïve')).toBe('cafe-naive');
    expect(slugify('a / b \\ c')).toBe('a-b-c');
    expect(slugify('…—?!')).toBe('note');
    expect(slugify('', 60, 'untitled')).toBe('untitled');
    expect(slugify('1 Corinthians 13:4')).toBe('1-corinthians-13-4');
    const long = slugify('word '.repeat(40));
    expect(long.length <= 60 && !long.endsWith('-')).toBe(true);
    expect(shortId('1f0c2a9e-aaaa')).toBe('1f0c2a9e');
    expect(shortId('')).toBe('00000000');
    expect(safeFileName('43 John')).toBe('43 John');
    expect(safeFileName('a/b')).toBe('a-b');
    expect(safeFileName('...')).toBe('untitled');
  });

  it('hashes like SHA-256', () => {
    expect(sha256('')).toBe('e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855');
    expect(sha256('abc')).toBe('ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad');
    expect(sha256('héllo ☕')).toHaveLength(64);
    // multi-block input (> 55 bytes) and the 64 byte boundary
    expect(sha256('abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq')).toBe('248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1');
    expect(sha256('a'.repeat(64))).toBe('ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb');
  });
});
