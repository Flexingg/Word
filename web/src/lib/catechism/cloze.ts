/**
 * Progressive cloze, a port of Android `core/model/.../memory/Cloze.kt` (`ProgressiveCloze`). The blanks of a card must be
 * the same on every device, so the shuffle is a bit-exact port of `java.util.Random` + `Collections.shuffle` and the seed is
 * the same 64-bit FNV-1a hash. Pinned by `cloze.test.ts` with vectors computed from the Java algorithms.
 */

export interface ClozePart {
  text: string;
  hidden: boolean;
  hint: string;
}

export const MIN_STAGE = 0;
export const MAX_STAGE = 4;

/** Share of words hidden at stages 0..3; stage 4 hides all (down to the first letter). */
const HIDDEN_SHARE = [0.0, 0.2, 0.5, 0.8, 1.0] as const;

/** Stability (days) a Good or Easy review must reach to leave stage `i` for the next one. */
const STABILITY_TO_ADVANCE = [2.0, 5.0, 12.0, 25.0] as const;

export type Rating = 1 | 2 | 3 | 4;

export function nextStage(stage: number, rating: Rating, stability: number): number {
  const current = Math.min(MAX_STAGE, Math.max(MIN_STAGE, Math.trunc(stage)));
  switch (rating) {
    case 1:
      return Math.max(MIN_STAGE, current - 1);
    case 2:
      return current;
    default:
      return current < MAX_STAGE && stability >= STABILITY_TO_ADVANCE[current]! ? current + 1 : current;
  }
}

export function stageLabel(stage: number): string {
  return ['Read', 'Few blanks', 'Half hidden', 'Mostly hidden', 'Recite'][stage] ?? 'Recite';
}

// ---- java.util.Random -------------------------------------------------------------------------------------------------

const MASK48 = (1n << 48n) - 1n;
const MULT = 0x5deece66dn;

/** `java.util.Random` (48-bit LCG). Only `nextInt(bound)` is needed. */
export class JavaRandom {
  private seed: bigint;
  constructor(seed: bigint) {
    this.seed = (BigInt.asIntN(64, seed) ^ MULT) & MASK48;
  }
  private next(bits: number): number {
    this.seed = (this.seed * MULT + 0xbn) & MASK48;
    return Number(BigInt.asIntN(32, this.seed >> BigInt(48 - bits)));
  }
  nextInt(bound: number): number {
    if (bound <= 0) throw new RangeError('bound must be positive');
    let r = this.next(31);
    const m = bound - 1;
    if ((bound & m) === 0) return Number((BigInt(bound) * BigInt(r)) >> 31n);
    for (let u = r; u - (r = u % bound) + m > 0x7fffffff; u = this.next(31)) {
      /* Java's int-overflow rejection test: u - r + m < 0 */
    }
    return r;
  }
}

/** FNV-1a over the UTF-16 code units, 64 bit (the same as Android's `fnv1a`). */
export function fnv1a(s: string): bigint {
  let h = 0xcbf29ce484222325n;
  for (let i = 0; i < s.length; i++) h = BigInt.asUintN(64, (h ^ BigInt(s.charCodeAt(i))) * 0x100000001b3n);
  return BigInt.asIntN(64, h);
}

/** `Collections.shuffle(list, random)`. */
function shuffled(n: number, random: JavaRandom): number[] {
  const a = Array.from({ length: n }, (_, i) => i);
  for (let i = n; i > 1; i--) {
    const j = random.nextInt(i);
    const t = a[i - 1]!;
    a[i - 1] = a[j]!;
    a[j] = t;
  }
  return a;
}

/** Words too small to be worth memorizing the blank of; they are hidden last. */
const LITTLE_WORDS = new Set(
  (
    'a an the and or but nor of to in on at by for from with as is are was were be been am it its he she they them we you i ' +
    'his her their our your my me him us that this these those who whom which so if then than do does did not no will shall ' +
    'have has had may can upon unto into out up all also there when what how'
  ).split(' '),
);

const isLittle = (word: string) => LITTLE_WORDS.has(word.toLowerCase().replace(/^['’]+|['’]+$/g, ''));

/** Word indices from first-to-hide to last-to-hide: content words in a seeded random order, then little words. */
function ranking(words: readonly string[], seed: string): number[] {
  const order = shuffled(words.length, new JavaRandom(fnv1a(seed)));
  return [...order.filter((i) => !isLittle(words[i]!)), ...order.filter((i) => isLittle(words[i]!))];
}

/** Indices (into the words of the text) hidden at `stage`. */
export function hiddenWords(words: readonly string[], stage: number, seed: string): Set<number> {
  if (stage <= 0 || words.length === 0) return new Set();
  const count = stage >= MAX_STAGE ? words.length : Math.min(words.length, Math.max(1, Math.floor(words.length * HIDDEN_SHARE[stage]! + 0.5)));
  return new Set(ranking(words, seed).slice(0, count));
}

// ---- tokenizing -------------------------------------------------------------------------------------------------------

interface Piece {
  text: string;
  isWord: boolean;
}

const LETTER_OR_DIGIT = /[\p{L}\p{N}]/u;
const isLD = (c: string | undefined) => c !== undefined && LETTER_OR_DIGIT.test(c);
const isInnerMark = (c: string) => c === "'" || c === '’' || c === '-';

/** Words are runs of letters and digits that may contain an inner apostrophe or hyphen (God's, well-known). */
function split(text: string): Piece[] {
  const out: Piece[] = [];
  let i = 0;
  while (i < text.length) {
    const start = i;
    if (isLD(text[i])) {
      while (i < text.length && (isLD(text[i]) || (isInnerMark(text[i]!) && i + 1 < text.length && isLD(text[i + 1]) && i > start))) i++;
      out.push({ text: text.slice(start, i), isWord: true });
    } else {
      while (i < text.length && !isLD(text[i])) i++;
      out.push({ text: text.slice(start, i), isWord: false });
    }
  }
  return out;
}

const MAX_BLANK = 8;

function hint(word: string, stage: number): string {
  if (stage >= MAX_STAGE) return word[0]! + '_'.repeat(Math.min(MAX_BLANK, Math.max(1, word.length - 1)));
  return '_'.repeat(Math.min(MAX_BLANK, Math.max(2, word.length)));
}

/** Splits `text` into words and the punctuation and spaces between them, hiding words for `stage`. */
export function render(text: string, stage: number, seed: string): ClozePart[] {
  const st = Math.min(MAX_STAGE, Math.max(MIN_STAGE, Math.trunc(stage)));
  const pieces = split(text);
  const hide = hiddenWords(
    pieces.filter((p) => p.isWord).map((p) => p.text),
    st,
    seed,
  );
  let wordIndex = 0;
  return pieces.map((p) => {
    if (!p.isWord) return { text: p.text, hidden: false, hint: p.text };
    const i = wordIndex++;
    return hide.has(i) ? { text: p.text, hidden: true, hint: hint(p.text, st) } : { text: p.text, hidden: false, hint: p.text };
  });
}
