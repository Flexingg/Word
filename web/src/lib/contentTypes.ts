/** Shapes of the static files written by `tools/pipeline/export_web.py` into `public/content/`. */
import type { Book } from './bible/books';

export type { Book };

export interface ContentMeta {
  /** sha256 prefix of every other content file: the cache-busting key. */
  version: string;
  counts: {
    verses: number;
    books: number;
    chapters: number;
    audioChapters: number;
    timedChapters: number;
    lexicon: number;
    plans: number;
  };
  audioBaseUrl: string;
  xrefTopN: number;
  lexiconShard: number;
  bible: string;
  crossRefs: string;
  strongs: string;
}

/**
 * Compact token, exactly as in `bible.db`:
 *  - `"text"`                      untagged words
 *  - `["text", "G1161"]`           words with a Strong's code
 *  - `["text", null, 1]`           translator-supplied words (render italic); the code may be present too
 *  - `[n]`                         line break; the next line starts with flags `n` (see PARA_* below)
 * Spacing is inside the strings: concatenating all texts (a break counts as one space) gives the verse text.
 */
export type RawToken = string | [text: string, strongs: string | null] | [text: string, strongs: string | null, supplied: number] | [flags: number];

export type Token =
  | { kind: 'text'; text: string; strongs?: string; supplied: boolean }
  | { kind: 'break'; flags: number };

/** `para` / break flag bits: 0-2 poetry indent level (0 = prose), 8 starts a new paragraph, 16 blank line before. */
export const PARA_LEVEL_MASK = 0x7;
export const PARA_NEW_PARAGRAPH = 8;
export const PARA_BLANK_BEFORE = 16;

export interface ChapterVerse {
  /** BBCCCVVV */
  id: number;
  /** verse number */
  v: number;
  /** para flags at the start of the verse */
  p: number;
  t: RawToken[];
}

/** Section heading shown BEFORE verse `v`. level: 1 major division, 2 section, 3 sub-heading, 4 acrostic letter. */
export interface ChapterHeading {
  v: number;
  l: number;
  t: string;
}

/** Footnote marker `m` goes after `pos` characters of the verse's plain text. */
export interface ChapterFootnote {
  v: number;
  m: string;
  pos: number;
  t: string;
}

export interface ChapterContent {
  book: number;
  chapter: number;
  verses: ChapterVerse[];
  headings: ChapterHeading[];
  footnotes: ChapterFootnote[];
}

/** `[toStart, toEnd, votes]`; toStart == toEnd for single verses. Sorted by votes, at most `xrefTopN` per verse. */
export type XrefEntry = [toStart: number, toEnd: number, votes: number];
/** Keyed by source verse id as a string. Verses without cross references are absent. */
export type ChapterXrefs = Record<string, XrefEntry[]>;

export interface LexiconEntry {
  /** "H430" */
  strongs: string;
  lemma: string;
  translit: string;
  pron: string;
  /** Markdown, with `[[G25]]` style links to other entries. */
  def: string;
  deriv: string;
  see: string[];
}

export interface PlanSummary {
  id: string;
  name: string;
  description: string;
  totalDays: number;
  icon: string;
}

export interface PlanSection {
  label: string;
  reference: string;
}

/** WordWideWeb plan format (also Android `PlanJson`). */
export interface PlanContent extends PlanSummary {
  startMode: string;
  readings: { day: number; sections: PlanSection[] }[];
}

export interface AudioManifest {
  baseUrl: string;
  /** Preferred first. */
  ext: string[];
  /** Keyed by chapter id BBCCC as a string. d = duration seconds, b = bytes of the opus file. Galatians has no audio yet. */
  chapters: Record<string, { file: string; d: number; b: number }>;
}
