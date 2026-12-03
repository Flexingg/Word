import { describe, expect, it } from 'vitest';
import { buildFtsQuery, classifyQuery, matchTerms, referenceOf, scopeRange, tokenize } from './query';
import { ALL_SCOPE } from './types';

describe('tokenize', () => {
  it('splits words and keeps quoted phrases together', () => {
    expect(tokenize('love "lamp to my feet" light')).toEqual([
      { text: 'love', phrase: false },
      { text: 'lamp to my feet', phrase: true },
      { text: 'light', phrase: false },
    ]);
  });
  it('tolerates an unterminated quote and strips punctuation', () => {
    expect(tokenize('"the Lord is, my')).toEqual([{ text: 'the Lord is my', phrase: true }]);
    expect(tokenize("God's (love)")).toEqual([
      { text: "God's", phrase: false },
      { text: 'love', phrase: false },
    ]);
  });
  it('recognises a bare OR', () => {
    expect(tokenize('faith OR hope')).toEqual([{ text: 'faith', phrase: false }, 'OR', { text: 'hope', phrase: false }]);
  });
});

describe('buildFtsQuery', () => {
  it('quotes every word, ANDs them and prefixes the last while typing', () => {
    expect(buildFtsQuery('lamp to my fe')).toBe('"lamp" "to" "my" "fe"*');
  });
  it('does not prefix after a space or a closed phrase, or a single letter', () => {
    expect(buildFtsQuery('lamp ')).toBe('"lamp"');
    expect(buildFtsQuery('"lamp to my feet"')).toBe('"lamp to my feet"');
    expect(buildFtsQuery('a')).toBe('"a"');
  });
  it('supports OR and trims dangling operators', () => {
    expect(buildFtsQuery('faith OR hope ')).toBe('"faith" OR "hope"');
    expect(buildFtsQuery('OR faith OR')).toBe('"faith"');
  });
  it('can never emit FTS syntax from user input', () => {
    expect(buildFtsQuery('NEAR(a b) AND col:x -y "')).toBe('"NEAR" "a" "b" "AND" "col" "x" "y"');
    expect(buildFtsQuery('   ')).toBeNull();
    expect(buildFtsQuery('***')).toBeNull();
  });
  it('can switch prefixing off', () => {
    expect(buildFtsQuery('love', { prefix: false })).toBe('"love"');
  });
});

describe('scopeRange', () => {
  it('covers the testaments and single books', () => {
    expect(scopeRange(ALL_SCOPE)).toEqual({ min: 1_000_000, max: 66_999_999 });
    expect(scopeRange({ kind: 'ot' })).toEqual({ min: 1_000_000, max: 39_999_999 });
    expect(scopeRange({ kind: 'nt' })).toEqual({ min: 40_000_000, max: 66_999_999 });
    expect(scopeRange({ kind: 'book', book: 43 })).toEqual({ min: 43_000_000, max: 43_999_999 });
  });
});

describe('classifyQuery / referenceOf', () => {
  it('detects Strong numbers', () => {
    expect(classifyQuery('g26')).toEqual({ kind: 'strongs', code: 'G26' });
    expect(classifyQuery(' H2617 ')).toEqual({ kind: 'strongs', code: 'H2617' });
    expect(classifyQuery('love')).toEqual({ kind: 'text' });
    expect(classifyQuery('  ')).toEqual({ kind: 'empty' });
  });
  it('detects references but not ordinary words or Strong numbers', () => {
    expect(referenceOf('rom 8 28')).toEqual({ book: 45, chapter: 8, verseStart: 28 });
    expect(referenceOf('jn 3:16-18')).toMatchObject({ book: 43, chapter: 3, verseStart: 16, verseEnd: 18 });
    expect(referenceOf('lamp to my feet')).toBeUndefined();
    expect(referenceOf('g26')).toBeUndefined();
    expect(referenceOf('')).toBeUndefined();
  });
});

describe('matchTerms', () => {
  it('lower-cases words and keeps phrases whole', () => {
    expect(matchTerms('Grace "Faith Hope"')).toEqual(['grace', 'faith hope']);
  });
});
