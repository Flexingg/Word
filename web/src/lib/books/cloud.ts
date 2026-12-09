/**
 * Personal cloud sync for opted-in books under `users/{uid}/apps/word/books/{bookId}` + `/chapters/{idx}`.
 * Matches Android `FirestoreBookCloudSync.kt` and `cor925/firestore.rules` strictly.
 */
import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  orderBy,
  query,
  serverTimestamp,
  setDoc,
  writeBatch,
} from 'firebase/firestore';
import { db } from '../../firebase';
import { saveBook, setBookCloudSynced, type LocalBookMeta } from './store';
import type { BookChapter, BookTocEntry } from './txt';

const CHAPTER_BATCH_SIZE = 20;
const DELETE_BATCH_SIZE = 200;

export interface CloudBookMeta {
  id: string;
  title: string;
  author: string;
  language: string;
  about: string;
  format: string;
  contentHash: string;
  sectionCount: number;
  toc: BookTocEntry[];
}

function booksCol(uid: string) {
  return collection(db, 'users', uid, 'apps', 'word', 'books');
}

function parseToc(raw: unknown): BookTocEntry[] {
  if (!Array.isArray(raw)) return [];
  const out: BookTocEntry[] = [];
  for (const item of raw) {
    if (!item || typeof item !== 'object') continue;
    const r = item as Record<string, unknown>;
    const idx = typeof r.idx === 'number' ? r.idx : null;
    if (idx === null) continue;
    out.push({
      idx: Math.max(0, Math.floor(idx)),
      level: Math.max(1, typeof r.level === 'number' ? Math.floor(r.level) : 1),
      title: typeof r.title === 'string' ? r.title : '',
    });
  }
  return out;
}

function readCloudBookMeta(id: string, d: Record<string, unknown>): CloudBookMeta | null {
  if (d.deleted === true) return null;
  const title = typeof d.title === 'string' ? d.title : '';
  if (!title) return null;
  const toc = parseToc(d.toc);
  return {
    id,
    title,
    author: typeof d.author === 'string' ? d.author : '',
    language: typeof d.language === 'string' ? d.language : 'en',
    about: typeof d.about === 'string' ? d.about : '',
    format: typeof d.format === 'string' ? d.format : 'epub',
    contentHash: typeof d.contentHash === 'string' ? d.contentHash : '',
    sectionCount: typeof d.sectionCount === 'number' ? d.sectionCount : toc.length,
    toc,
  };
}

/** Uploads a personal book (parent doc first, then chapters in batches <= 20) and marks local cloudSynced=true. */
export async function uploadPersonalBook(
  uid: string,
  meta: LocalBookMeta,
  chapters: readonly BookChapter[],
): Promise<void> {
  const bookRef = doc(booksCol(uid), meta.id);
  const tocPayload = meta.toc.slice(0, 500).map((entry) => ({
    idx: Math.max(0, entry.idx),
    level: Math.max(1, entry.level),
    title: entry.title.slice(0, 200),
  }));
  await setDoc(
    bookRef,
    {
      title: (meta.title || 'Untitled').slice(0, 200),
      author: meta.author.slice(0, 200),
      language: (meta.language || 'en').slice(0, 32),
      about: meta.about.slice(0, 4000),
      format: (meta.format || 'epub').slice(0, 32),
      contentHash: meta.contentHash.slice(0, 128),
      sectionCount: Math.max(1, chapters.length, meta.sectionCount),
      toc: tocPayload,
      created: serverTimestamp(),
      updated: serverTimestamp(),
      deleted: false,
    },
    { merge: true },
  );

  for (let i = 0; i < chapters.length; i += CHAPTER_BATCH_SIZE) {
    const chunk = chapters.slice(i, i + CHAPTER_BATCH_SIZE);
    const batch = writeBatch(db);
    for (const ch of chunk) {
      const chRef = doc(collection(bookRef, 'chapters'), String(ch.idx));
      batch.set(chRef, {
        idx: Math.max(0, ch.idx),
        level: Math.max(1, ch.level),
        title: ch.title.slice(0, 200),
        text: ch.text.slice(0, 200_000),
        updated: serverTimestamp(),
      });
    }
    await batch.commit();
  }

  await setBookCloudSynced(meta.id, true);
}

/** Deletes a personal book from Firestore (chapters first, then parent doc) and marks local cloudSynced=false. */
export async function deletePersonalBook(uid: string, bookId: string): Promise<void> {
  const bookRef = doc(booksCol(uid), bookId);
  const chSnap = await getDocs(collection(bookRef, 'chapters'));
  for (let i = 0; i < chSnap.docs.length; i += DELETE_BATCH_SIZE) {
    const batch = writeBatch(db);
    for (const d of chSnap.docs.slice(i, i + DELETE_BATCH_SIZE)) batch.delete(d.ref);
    await batch.commit();
  }
  await deleteDoc(bookRef);
  await setBookCloudSynced(bookId, false);
}

/** Lists all non-deleted personal books stored in the user's cloud library. */
export async function listPersonalCloudBooks(uid: string): Promise<CloudBookMeta[]> {
  const snap = await getDocs(booksCol(uid));
  const out: CloudBookMeta[] = [];
  for (const d of snap.docs) {
    const meta = readCloudBookMeta(d.id, d.data());
    if (meta) out.push(meta);
  }
  return out;
}

/** Downloads a personal book from Firestore and installs it into the local IndexedDB store. */
export async function downloadPersonalBook(uid: string, bookId: string): Promise<LocalBookMeta | null> {
  const bookRef = doc(booksCol(uid), bookId);
  const snap = await getDoc(bookRef);
  if (!snap.exists()) return null;
  const meta = readCloudBookMeta(snap.id, snap.data());
  if (!meta) return null;
  const chSnap = await getDocs(query(collection(bookRef, 'chapters'), orderBy('idx', 'asc')));
  const chapters: BookChapter[] = chSnap.docs.map((d, fallbackIdx) => {
    const x = d.data();
    return {
      idx: typeof x.idx === 'number' ? x.idx : fallbackIdx,
      level: Math.max(1, typeof x.level === 'number' ? x.level : 1),
      title: typeof x.title === 'string' ? x.title : `Section ${fallbackIdx + 1}`,
      text: typeof x.text === 'string' ? x.text : '',
    };
  });
  const local: LocalBookMeta = {
    ...meta,
    sectionCount: chapters.length,
    importedAt: Date.now(),
    cloudSynced: true,
  };
  await saveBook(local, chapters);
  return local;
}
