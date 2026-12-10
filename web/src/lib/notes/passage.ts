/** Attaching a note to a passage (Android `NoteEditorViewModel.attach` / `detach`) and the `[[` / `#` autocomplete picks. */
import { END_OF_CHAPTER, decodeVerseId, verseId, type BibleRef } from '../bible';
import type { NoteKind } from '../../data/schema';
import * as RefText from './refText';
import { headingsOf, key, type RefParser } from './wikiSyntax';
import type { WikiIndex } from './wikiIndex';

/**
 * The anchor a reference stores: verses start at their first verse, whole chapters at verse 0 of the chapter. The end
 * follows Android `BibleRef.endId`: a run of chapters ("Genesis 1-9") ends at verse 999 of the last one, a verse range at
 * its last verse, anything else at the start itself.
 */
export function anchorOf(ref: BibleRef): { start: number; end: number; kind: 'verse' | 'chapter' } {
  const start = verseId(ref.book, ref.chapter, ref.verseStart ?? 0);
  let end = start;
  if (ref.endChapter !== undefined) end = verseId(ref.book, ref.endChapter, ref.verseStart === undefined ? END_OF_CHAPTER : (ref.verseEnd ?? END_OF_CHAPTER));
  else if (ref.verseEnd !== undefined) end = verseId(ref.book, ref.chapter, ref.verseEnd);
  return { start, end, kind: ref.verseStart === undefined ? 'chapter' : 'verse' };
}

/** How many chapters an anchor covers (more than 1 for a run such as Genesis 1-9). */
export function chapterCount(start: number, end: number): number {
  const s = decodeVerseId(start);
  const e = decodeVerseId(end);
  return e.book === s.book && e.chapter >= s.chapter ? e.chapter - s.chapter + 1 : 1;
}

/** The fields a detach clears: anchors and the book anchor (daily and plan notes keep their kind, others become free). */
export function detached(kind: NoteKind): { kind: NoteKind } {
  return { kind: kind === 'day' || kind === 'plan' ? kind : 'free' };
}

export interface WikiPick {
  label: string;
  kind: 'note' | 'topic' | 'verse' | 'tag' | 'heading';
  /** Text that replaces the open `[[query` / `#query`. */
  insert: string;
}

/**
 * Picks for the text typed after `[[`: a Bible reference once one parses, then note titles and existing topics, or, once the
 * query holds `Note#`, that note's headings.
 */
export function linkPicks(index: WikiIndex, query: string, parser: RefParser, limit = 8): WikiPick[] {
  const q = query.trim();
  const picks: WikiPick[] = [];
  if (q && /\d$/.test(q)) {
    const ref = parser.parse(q);
    if (ref) {
      const a = anchorOf(ref);
      picks.push({ label: RefText.label(a.start, a.end), kind: 'verse', insert: RefText.wikilink(a.start, a.end) });
    }
  }
  const hash = q.indexOf('#');
  if (hash > 0) {
    const target = index.resolve(q.slice(0, hash));
    if (target) {
      const h = key(q.slice(hash + 1));
      for (const heading of headingsOf(target.body)) {
        if (picks.length >= limit) break;
        if (!h || key(heading).includes(h)) picks.push({ label: `${target.title.trim()}#${heading}`, kind: 'heading', insert: `[[${target.title.trim()}#${heading}]]` });
      }
    }
    return picks;
  }
  for (const s of index.suggest(q, limit)) picks.push({ label: s.text, kind: s.kind, insert: `[[${s.text}]]` });
  return picks;
}

/** Picks for the text typed after `#`: existing tags, most used first. */
export function tagPicks(index: WikiIndex, query: string): WikiPick[] {
  return index.suggestTags(query).map((t) => ({ label: `#${t}`, kind: 'tag', insert: `#${t} ` }));
}

