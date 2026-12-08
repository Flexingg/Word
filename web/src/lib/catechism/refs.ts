/** References inside catechism answers, and the cloze of an answer (references always stay visible as hints). */
import { findReferences, refRange, type BibleRef } from '../bible';
import { parse, plainText, spans } from '../notes/markdown';
import { render, type ClozePart } from './cloze';

/** Bible references found in an answer's Markdown (plain references and `[[wikilinks]]`), in reading order, with the text they matched. */
export interface AnswerRef {
  text: string;
  ref: BibleRef;
}

export function referencesInAnswer(md: string): AnswerRef[] {
  const out: AnswerRef[] = [];
  const walk = (sp: ReturnType<typeof spans>) => {
    for (const s of sp) {
      if (s.t === 'ref') out.push({ text: s.text, ref: s.ref });
      else if (s.t === 'wiki' && s.ref) out.push({ text: s.label, ref: s.ref });
    }
  };
  for (const b of parse(md)) if ('spans' in b) walk(b.spans);
  return out;
}

/** The verse id range of a reference (what the verse sheet shows). */
export const rangeOfRef = (ref: BibleRef): { start: number; end: number } => refRange(ref);

/** The answer as plain text: Markdown marks removed, blocks on their own lines. This is the text the cloze works on. */
export function answerPlainText(md: string): string {
  return parse(md, false)
    .map((b) => {
      if (b.t === 'code') return b.text;
      if (b.t === 'rule') return '';
      return plainText(b.spans);
    })
    .filter((l) => l.length > 0)
    .join('\n');
}

/**
 * The cloze parts of an answer at `stage`. Blanks are chosen over the whole plain text exactly like a verse's, then every
 * word that is part of a Bible reference is shown again, because the references are the hints.
 */
export function answerCloze(md: string, stage: number, seed: string): ClozePart[] {
  const text = answerPlainText(md);
  const parts = render(text, stage, seed);
  if (stage <= 0) return parts;
  const refs = findReferences(text);
  if (refs.length === 0) return parts;
  let pos = 0;
  return parts.map((p) => {
    const start = pos;
    pos += p.text.length;
    if (!p.hidden) return p;
    const inRef = refs.some((r) => start < r.end && pos > r.start);
    return inRef ? { text: p.text, hidden: false, hint: p.text } : p;
  });
}
