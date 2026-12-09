import { useEffect, useMemo, useRef, useState } from 'react';
import { useCollection } from '../../data';
import { books, formatReference, formatVerseId, type BibleRef } from '../../lib/bible';
import { getLexiconEntry, getOccurrences, type LexiconEntry } from '../../lib/content';
import { searchLocalBooks } from '../../lib/books/store';
import { dbLexicon, dbTexts, dbVerses, initSearchDb } from '../../lib/search/client';
import { mergeResults, matchMarks, matchNotes, type MergedResults } from '../../lib/search/merge';
import { classifyQuery, referenceOf, scopeRange } from '../../lib/search/query';
import type { BookHit, LexiconHit, MarkHit, Scope, SearchDomain, VerseHit } from '../../lib/search/types';

export const PAGE = 40;
export const DEBOUNCE_MS = 250;

export interface RefSuggestion {
  ref: BibleRef;
  label: string;
}

export interface SearchState {
  /** Debounced query the results belong to. */
  settled: string;
  results: MergedResults<RefSuggestion>;
  strongsEntry: LexiconEntry | null;
  /** Something is loading (first page, or the database itself). */
  loading: boolean;
  loadingMore: boolean;
  endReached: boolean;
  /** A debounced query has produced results (so "no results" is not shown while typing). */
  searched: boolean;
  error: string | null;
  loadMore: () => void;
}

function useDebounced<T>(value: T, ms: number): T {
  const [v, setV] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setV(value), ms);
    return () => clearTimeout(t);
  }, [value, ms]);
  return v;
}

/** Texts of verses that have been looked up (marks), shared across searches. */
const textCache = new Map<number, string>();

export function useSearch(query: string, domain: SearchDomain, scope: Scope): SearchState {
  const settled = useDebounced(query.trim(), DEBOUNCE_MS);
  const kind = useMemo(() => classifyQuery(settled), [settled]);
  const code = kind.kind === 'strongs' ? kind.code : undefined;
  const wantVerses = domain === 'all' || domain === 'verses';
  const wantWords = domain === 'all' || domain === 'words';
  const wantMarks = domain === 'all' || domain === 'marks';

  // Verses (full text, or the occurrences of a Strong's number), paginated.
  const [verses, setVerses] = useState<VerseHit[]>([]);
  const [endReached, setEnd] = useState(true);
  const [versesFor, setVersesFor] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const occurrences = useRef<number[]>([]);
  const gen = useRef(0);
  const [strongsEntry, setEntry] = useState<LexiconEntry | null>(null);
  const [strongsCount, setCount] = useState(0);

  const scopeKey = scope.kind === 'book' ? `b${scope.book}` : scope.kind;

  async function fetchPage(offset: number, g: number): Promise<VerseHit[]> {
    if (code) {
      const ids = occurrences.current.filter((id) => id >= scopeRange(scope).min && id <= scopeRange(scope).max).slice(offset, offset + PAGE);
      const texts = await dbTexts(ids);
      return ids.map((id) => ({ id, text: texts[id] ?? '' }));
    }
    void g;
    return dbVerses(settled, scope, PAGE, offset);
  }

  useEffect(() => {
    const g = ++gen.current;
    setError(null);
    if (!settled || !wantVerses) {
      setVerses([]);
      setEnd(true);
      setVersesFor(settled || null);
      setEntry(null);
      return;
    }
    setVersesFor(null);
    setLoadingMore(false);
    void (async () => {
      try {
        if (code) {
          const [entry, occ] = await Promise.all([getLexiconEntry(code), getOccurrences(code)]);
          if (g !== gen.current) return;
          occurrences.current = occ;
          setEntry(entry);
          setCount(occ.length);
        } else {
          setEntry(null);
        }
        const page = await fetchPage(0, g);
        if (g !== gen.current) return;
        setVerses(page);
        setEnd(page.length < PAGE);
        setVersesFor(settled);
      } catch (e) {
        if (g !== gen.current) return;
        setError(e instanceof Error ? e.message : String(e));
        setVerses([]);
        setEnd(true);
        setVersesFor(settled);
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [settled, scopeKey, wantVerses]);

  function loadMore() {
    if (endReached || loadingMore || versesFor !== settled) return;
    const g = gen.current;
    setLoadingMore(true);
    fetchPage(verses.length, g)
      .then((page) => {
        if (g !== gen.current) return;
        setVerses((v) => [...v, ...page]);
        setEnd(page.length < PAGE);
      })
      .catch((e: unknown) => g === gen.current && setError(e instanceof Error ? e.message : String(e)))
      .finally(() => g === gen.current && setLoadingMore(false));
  }

  // Lexicon words.
  const [words, setWords] = useState<LexiconHit[]>([]);
  const [wordsFor, setWordsFor] = useState<string | null>(null);
  useEffect(() => {
    if (!settled || !wantWords) {
      setWords([]);
      setWordsFor(settled || null);
      return;
    }
    let live = true;
    setWordsFor(null);
    dbLexicon(settled, domain === 'words' ? 30 : 8, code)
      .then((w) => live && (setWords(w), setWordsFor(settled)))
      .catch(() => live && (setWords([]), setWordsFor(settled)));
    return () => {
      live = false;
    };
  }, [settled, wantWords, domain, code]);

  // Notes: client side.
  const notesCol = useCollection('notes');
  const notes = useMemo(() => (settled && (domain === 'all' || domain === 'notes') && !code ? matchNotes(notesCol.docs, settled) : []), [notesCol.docs, settled, domain, code]);

  // Marks: highlights and bookmarks, matched against the verse text (looked up in search.db).
  const hl = useCollection('highlights');
  const bm = useCollection('bookmarks');
  const [marks, setMarks] = useState<MarkHit[]>([]);
  const [marksFor, setMarksFor] = useState<string | null>(null);
  useEffect(() => {
    if (!settled || !wantMarks || code) {
      setMarks([]);
      setMarksFor(settled || null);
      return;
    }
    let live = true;
    setMarksFor(null);
    const all = [
      ...hl.docs.map((h) => ({ id: h.id, type: 'highlight' as const, verseStart: h.verseStart, verseEnd: h.verseEnd, color: h.color })),
      ...bm.docs.map((b) => ({ id: b.id, type: 'bookmark' as const, verseStart: Number(b.id), verseEnd: Number(b.id), label: b.label })),
    ].filter((m) => Number.isFinite(m.verseStart));
    const missing = [...new Set(all.map((m) => m.verseStart))].filter((id) => !textCache.has(id));
    const run = async () => {
      if (missing.length) {
        const t = await dbTexts(missing);
        for (const id of missing) textCache.set(id, t[id] ?? '');
      }
      const { min, max } = scopeRange(scope);
      return matchMarks(all, settled, (id) => textCache.get(id), (id) => formatVerseId(id), (id) => id >= min && id <= max);
    };
    run()
      .then((m) => live && (setMarks(m), setMarksFor(settled)))
      .catch(() => live && (setMarks([]), setMarksFor(settled)));
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [settled, wantMarks, code, hl.docs, bm.docs, scopeKey]);

  // Books: local IndexedDB full-text search.
  const wantBooks = domain === 'all' || domain === 'books';
  const [bookHits, setBookHits] = useState<BookHit[]>([]);
  const [booksFor, setBooksFor] = useState<string | null>(null);
  useEffect(() => {
    if (!settled || !wantBooks || code) {
      setBookHits([]);
      setBooksFor(settled || null);
      return;
    }
    let live = true;
    setBooksFor(null);
    searchLocalBooks(settled, domain === 'books' ? 50 : 8)
      .then((hits) => live && (setBookHits(hits), setBooksFor(settled)))
      .catch(() => live && (setBookHits([]), setBooksFor(settled)));
    return () => {
      live = false;
    };
  }, [settled, wantBooks, code, domain]);

  // The reference jump follows the raw text instantly: it needs no database.
  const reference = useMemo<RefSuggestion | undefined>(() => {
    const ref = referenceOf(query);
    return ref ? { ref, label: `Go to ${formatReference(ref)}` } : undefined;
  }, [query]);

  const results = useMemo(
    () =>
      mergeResults<RefSuggestion>(
        { reference, strongs: code ? { code, count: strongsCount } : undefined, words, books: bookHits, notes, marks, verses },
        domain,
      ),
    [reference, code, strongsCount, words, bookHits, notes, marks, verses, domain],
  );

  const busy =
    Boolean(settled) &&
    ((wantVerses && versesFor !== settled) ||
      (wantBooks && !code && booksFor !== settled) ||
      (wantWords && wordsFor !== settled) ||
      (wantMarks && !code && marksFor !== settled));
  return {
    settled,
    results,
    strongsEntry,
    loading: busy || query.trim() !== settled,
    loadingMore,
    endReached,
    searched: Boolean(settled) && !busy && query.trim() === settled,
    error,
    loadMore,
  };
}

/** Start loading the database as soon as the page opens. */
export function useWarmDb(): void {
  useEffect(() => {
    initSearchDb().catch(() => undefined);
  }, []);
}

export const bookOptions = books.books.map((b) => ({ id: b.id, name: b.name, testament: b.testament }));
