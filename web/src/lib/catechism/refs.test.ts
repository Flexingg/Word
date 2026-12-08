import { describe, expect, it } from 'vitest';
import { decodeVerseId } from '../bible';
import { answerCloze, answerPlainText, rangeOfRef, referencesInAnswer } from './refs';

describe('reference detection in answers', () => {
  it('finds references in a Westminster answer, including en dashes, lists and numbered books', () => {
    const md = 'Man\'s chief end is to glorify God (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26). See also (2 Tim 3:16; Eph 2:20) and 1 John 1:3–4.';
    const refs = referencesInAnswer(md);
    expect(refs.map((r) => r.text)).toEqual(['1 Cor 10:31', 'Ps 73:25–26', '2 Tim 3:16', 'Eph 2:20', '1 John 1:3–4']);
    const ps = rangeOfRef(refs[1]!.ref);
    expect([decodeVerseId(ps.start), decodeVerseId(ps.end)]).toEqual([
      { book: 19, chapter: 73, verse: 25 },
      { book: 19, chapter: 73, verse: 26 },
    ]);
    expect(decodeVerseId(rangeOfRef(refs[0]!.ref).start)).toEqual({ book: 46, chapter: 10, verse: 31 });
  });

  it('ignores prose that only looks like a reference and finds wikilinks', () => {
    expect(referencesInAnswer('Chapter 3 of the book of life, 12 men.')).toEqual([]);
    expect(referencesInAnswer('See [[John 3#16]].').map((r) => r.ref.book)).toEqual([43]);
  });

  it('turns Markdown into the plain text the cloze works on', () => {
    expect(answerPlainText('**Bold** and *it*\n\n- item `x`')).toBe('Bold and it\nitem x');
  });
});

describe('answer cloze', () => {
  const md = 'To glorify God (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26).';
  it('keeps references visible at every stage', () => {
    for (const stage of [1, 2, 3, 4]) {
      const parts = answerCloze(md, stage, 'card');
      expect(parts.map((p) => p.text).join('')).toBe(answerPlainText(md));
      const shown = parts.filter((p) => !p.hidden).map((p) => p.text).join('');
      expect(shown).toContain('1 Cor 10:31');
      expect(shown).toContain('Ps 73:25–26');
      expect(parts.some((p) => p.hidden)).toBe(true);
    }
  });
  it('hides nothing at stage 0', () => {
    expect(answerCloze(md, 0, 'card').some((p) => p.hidden)).toBe(false);
  });
});
