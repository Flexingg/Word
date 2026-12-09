/**
 * Local persistence for imported books in IndexedDB (`word-books-v1`), with an in-memory fallback
 * for non-browser / test environments. Also maintains scanned Scripture refs and full-text search.
 */
import { useEffect, useState } from 'react';
import { excerpt } from '../search/merge';
import { matchTerms } from '../search/query';
import { parseBlocks } from './markup';
import { scanSectionRefs, type BookScriptureRef } from './refs';
import type { BookChapter, BookTocEntry } from './txt';

export interface LocalBookMeta {
  id: string;
  title: string;
  author: string;
  language: string;
  about: string;
  format: string;
  contentHash: string;
  sectionCount: number;
  toc: BookTocEntry[];
  importedAt: number;
  cloudSynced: boolean;
}

export interface StoredBookChapter extends BookChapter {
  bookId: string;
}

export interface BookCitationHit {
  bookId: string;
  bookTitle: string;
  sectionIdx: number;
  sectionTitle: string;
  blockIdx: number;
  snippet: string;
}

export interface BookSearchHit {
  bookId: string;
  bookTitle: string;
  sectionIdx: number;
  sectionTitle: string;
  blockIdx: number;
  snippet: string;
}

const DB_NAME = 'word-books-v1';
const DB_VERSION = 1;

// ---- reactive listeners -----------------------------------------------------------------------------------------------

const listeners = new Set<() => void>();
function notify() {
  for (const fn of listeners) fn();
}
export function subscribeBooks(fn: () => void): () => void {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

// ---- in-memory fallback (for SSR / Node unit tests) -------------------------------------------------------------------

const memBooks = new Map<string, LocalBookMeta>();
const memChapters = new Map<string, StoredBookChapter>();
const memRefs = new Map<string, BookScriptureRef[]>(); // keyed by bookId

function useMemory(): boolean {
  return typeof indexedDB === 'undefined';
}

// ---- IndexedDB backend ------------------------------------------------------------------------------------------------

let dbPromise: Promise<IDBDatabase> | null = null;

function openDb(): Promise<IDBDatabase> {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise<IDBDatabase>((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains('books')) {
        db.createObjectStore('books', { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains('chapters')) {
        const ch = db.createObjectStore('chapters', { keyPath: ['bookId', 'idx'] });
        ch.createIndex('byBook', 'bookId', { unique: false });
      }
      if (!db.objectStoreNames.contains('refs')) {
        const rf = db.createObjectStore('refs', { keyPath: ['bookId', 'sectionIdx', 'blockIdx', 'startOff'] });
        rf.createIndex('byBook', 'bookId', { unique: false });
        rf.createIndex('byVerseStart', 'verseStart', { unique: false });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('Failed to open books database'));
  });
  return dbPromise;
}

function reqToPromise<T>(req: IDBRequest<T>): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('IndexedDB request failed'));
  });
}

function txDone(tx: IDBTransaction): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('IndexedDB transaction failed'));
    tx.onabort = () => reject(tx.error ?? new Error('IndexedDB transaction aborted'));
  });
}

// ---- CRUD -------------------------------------------------------------------------------------------------------------

export async function listBooks(): Promise<LocalBookMeta[]> {
  if (useMemory()) {
    return [...memBooks.values()].sort((a, b) => b.importedAt - a.importedAt);
  }
  const db = await openDb();
  const tx = db.transaction('books', 'readonly');
  const all = await reqToPromise(tx.objectStore('books').getAll() as IDBRequest<LocalBookMeta[]>);
  return all.sort((a, b) => b.importedAt - a.importedAt);
}

export async function getBook(id: string): Promise<LocalBookMeta | undefined> {
  if (useMemory()) return memBooks.get(id);
  const db = await openDb();
  const tx = db.transaction('books', 'readonly');
  return reqToPromise(tx.objectStore('books').get(id) as IDBRequest<LocalBookMeta | undefined>);
}

export async function saveBook(
  meta: LocalBookMeta,
  chapters: readonly BookChapter[],
  refs?: readonly BookScriptureRef[],
): Promise<void> {
  const computedRefs: BookScriptureRef[] = refs
    ? [...refs]
    : chapters.flatMap((c) => scanSectionRefs(meta.id, c.idx, c.text));

  if (useMemory()) {
    memBooks.set(meta.id, { ...meta, sectionCount: chapters.length });
    for (const k of [...memChapters.keys()]) {
      if (k.startsWith(`${meta.id}:`)) memChapters.delete(k);
    }
    for (const c of chapters) memChapters.set(`${meta.id}:${c.idx}`, { ...c, bookId: meta.id });
    memRefs.set(meta.id, computedRefs);
    notify();
    return;
  }

  const db = await openDb();
  const tx = db.transaction(['books', 'chapters', 'refs'], 'readwrite');
  const booksStore = tx.objectStore('books');
  const chStore = tx.objectStore('chapters');
  const refStore = tx.objectStore('refs');

  // Clear existing chapters & refs for this bookId if re-importing.
  const oldChKeys = await reqToPromise(chStore.index('byBook').getAllKeys(IDBKeyRange.only(meta.id)));
  for (const k of oldChKeys) chStore.delete(k);
  const oldRefKeys = await reqToPromise(refStore.index('byBook').getAllKeys(IDBKeyRange.only(meta.id)));
  for (const k of oldRefKeys) refStore.delete(k);

  booksStore.put({ ...meta, sectionCount: chapters.length });
  for (const c of chapters) chStore.put({ ...c, bookId: meta.id });
  for (const r of computedRefs) refStore.put(r);
  await txDone(tx);
  notify();
}

export async function setBookCloudSynced(id: string, cloudSynced: boolean): Promise<void> {
  const existing = await getBook(id);
  if (!existing) return;
  const updated: LocalBookMeta = { ...existing, cloudSynced };
  if (useMemory()) {
    memBooks.set(id, updated);
    notify();
    return;
  }
  const db = await openDb();
  const tx = db.transaction('books', 'readwrite');
  tx.objectStore('books').put(updated);
  await txDone(tx);
  notify();
}

export async function deleteBook(id: string): Promise<void> {
  if (useMemory()) {
    memBooks.delete(id);
    for (const k of [...memChapters.keys()]) {
      if (k.startsWith(`${id}:`)) memChapters.delete(k);
    }
    memRefs.delete(id);
    notify();
    return;
  }
  const db = await openDb();
  const tx = db.transaction(['books', 'chapters', 'refs'], 'readwrite');
  tx.objectStore('books').delete(id);
  const chStore = tx.objectStore('chapters');
  const chKeys = await reqToPromise(chStore.index('byBook').getAllKeys(IDBKeyRange.only(id)));
  for (const k of chKeys) chStore.delete(k);
  const refStore = tx.objectStore('refs');
  const refKeys = await reqToPromise(refStore.index('byBook').getAllKeys(IDBKeyRange.only(id)));
  for (const k of refKeys) refStore.delete(k);
  await txDone(tx);
  notify();
}

export async function getBookChapter(bookId: string, idx: number): Promise<StoredBookChapter | undefined> {
  if (useMemory()) return memChapters.get(`${bookId}:${idx}`);
  const db = await openDb();
  const tx = db.transaction('chapters', 'readonly');
  return reqToPromise(tx.objectStore('chapters').get([bookId, idx]) as IDBRequest<StoredBookChapter | undefined>);
}

export async function getAllBookChapters(bookId: string): Promise<StoredBookChapter[]> {
  if (useMemory()) {
    return [...memChapters.values()]
      .filter((c) => c.bookId === bookId)
      .sort((a, b) => a.idx - b.idx);
  }
  const db = await openDb();
  const tx = db.transaction('chapters', 'readonly');
  const list = await reqToPromise(
    tx.objectStore('chapters').index('byBook').getAll(IDBKeyRange.only(bookId)) as IDBRequest<StoredBookChapter[]>,
  );
  return list.sort((a, b) => a.idx - b.idx);
}

export async function getSectionRefs(bookId: string, sectionIdx: number): Promise<BookScriptureRef[]> {
  if (useMemory()) {
    return (memRefs.get(bookId) ?? []).filter((r) => r.sectionIdx === sectionIdx);
  }
  const db = await openDb();
  const tx = db.transaction('refs', 'readonly');
  const all = await reqToPromise(
    tx.objectStore('refs').index('byBook').getAll(IDBKeyRange.only(bookId)) as IDBRequest<BookScriptureRef[]>,
  );
  return all.filter((r) => r.sectionIdx === sectionIdx);
}

/** Finds all citations across locally installed books whose verse range overlaps `[verseStart, verseEnd]`. */
export async function findBookCitationsForVerse(verseStart: number, verseEnd: number): Promise<BookCitationHit[]> {
  const books = await listBooks();
  if (books.length === 0) return [];
  const bookMap = new Map(books.map((b) => [b.id, b]));
  let matching: BookScriptureRef[] = [];

  if (useMemory()) {
    for (const list of memRefs.values()) {
      for (const r of list) {
        if (r.verseStart <= verseEnd && r.verseEnd >= verseStart) matching.push(r);
      }
    }
  } else {
    const db = await openDb();
    const tx = db.transaction('refs', 'readonly');
    // Broad upper-bound scan via index on verseStart <= verseEnd, then filter verseEnd >= verseStart.
    const candidates = await reqToPromise(
      tx.objectStore('refs').index('byVerseStart').getAll(IDBKeyRange.upperBound(verseEnd)) as IDBRequest<BookScriptureRef[]>,
    );
    matching = candidates.filter((r) => r.verseEnd >= verseStart);
  }

  const hits: BookCitationHit[] = [];
  const seen = new Set<string>();
  const chCache = new Map<string, StoredBookChapter | undefined>();
  for (const r of matching.slice(0, 60)) {
    const key = `${r.bookId}:${r.sectionIdx}:${r.blockIdx}`;
    if (seen.has(key)) continue;
    seen.add(key);
    const meta = bookMap.get(r.bookId);
    if (!meta) continue;
    const chKey = `${r.bookId}:${r.sectionIdx}`;
    let ch = chCache.get(chKey);
    if (ch === undefined && !chCache.has(chKey)) {
      ch = await getBookChapter(r.bookId, r.sectionIdx);
      chCache.set(chKey, ch);
    }
    const block = ch ? parseBlocks(ch.text)[r.blockIdx - 1] : undefined;
    const rawSnippet = block?.text ?? '';
    hits.push({
      bookId: r.bookId,
      bookTitle: meta.title,
      sectionIdx: r.sectionIdx,
      sectionTitle: ch?.title ?? meta.toc[r.sectionIdx]?.title ?? `Section ${r.sectionIdx + 1}`,
      blockIdx: r.blockIdx,
      snippet: rawSnippet.length > 160 ? `${rawSnippet.slice(0, 160)}…` : rawSnippet,
    });
  }
  return hits;
}

/** Full-text search across all locally installed books. */
export async function searchLocalBooks(query: string, limit = 30): Promise<BookSearchHit[]> {
  const terms = matchTerms(query);
  if (terms.length === 0) return [];
  const books = await listBooks();
  const hits: BookSearchHit[] = [];

  for (const book of books) {
    const chapters = await getAllBookChapters(book.id);
    for (const ch of chapters) {
      const blocks = parseBlocks(ch.text);
      for (let i = 0; i < blocks.length; i++) {
        const text = blocks[i]!.text;
        const lower = text.toLowerCase();
        if (!terms.every((t) => lower.includes(t))) continue;
        hits.push({
          bookId: book.id,
          bookTitle: book.title,
          sectionIdx: ch.idx,
          sectionTitle: ch.title,
          blockIdx: i + 1,
          snippet: excerpt(text, terms, 160),
        });
        if (hits.length >= limit) return hits;
      }
    }
  }
  return hits;
}

/** React hook returning the live list of locally installed books. */
export function useLocalBooks(): { books: LocalBookMeta[]; loading: boolean } {
  const [books, setBooks] = useState<LocalBookMeta[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let live = true;
    const reload = () => {
      listBooks()
        .then((list) => {
          if (live) {
            setBooks(list);
            setLoading(false);
          }
        })
        .catch(() => {
          if (live) setLoading(false);
        });
    };
    reload();
    const unsub = subscribeBooks(reload);
    return () => {
      live = false;
      unsub();
    };
  }, []);

  return { books, loading };
}
