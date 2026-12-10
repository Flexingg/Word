import { useMemo } from 'react';
import { useNotes, type Doc } from '../../data';
import { books } from '../../lib/bible';
import { WikiGraph } from '../../lib/notes/wikiGraph';
import { WikiIndex, type WikiNote } from '../../lib/notes/wikiIndex';
import { appParser } from '../../lib/notes/wikiSyntax';

const cache = new WeakMap<readonly Doc<'notes'>[], WikiIndex>();

export const toWikiNote = (n: Doc<'notes'>): WikiNote => ({ id: n.id, title: n.title, body: n.bodyMd, tags: n.tags, updated: n.updated.getTime() });

/** The wiki index of the signed-in user's notes, rebuilt in memory when a note changes (shared by every component). */
export function useWikiIndex(): { index: WikiIndex; loading: boolean; fromCache: boolean; hasPendingWrites: boolean } {
  const { notes, loading, fromCache, hasPendingWrites } = useNotes();
  const index = useMemo(() => {
    let i = cache.get(notes);
    if (!i) {
      i = WikiIndex.build(notes.map(toWikiNote), appParser);
      cache.set(notes, i);
    }
    return i;
  }, [notes]);
  return { index, loading, fromCache, hasPendingWrites };
}

export const bookName = (b: number): string => books.name(b) || `Book ${b}`;

/** The graph for the toggles; `centerId` (a note id) makes it the local graph. */
export function buildGraph(index: WikiIndex, o: { books: boolean; orphans: boolean; centerId?: string | undefined; depth: number }): WikiGraph {
  const full = WikiGraph.build(index, bookName, o.books, o.orphans || o.centerId !== undefined);
  return o.centerId !== undefined ? full.local(`n:${o.centerId}`, o.depth) : full;
}

export const topicPath = (name: string) => `/notes/wiki/topic/${encodeURIComponent(name)}`;
export const tagPath = (name: string) => `/notes/wiki/tag/${name.split('/').map(encodeURIComponent).join('/')}`;
export const notePath = (id: string, heading?: string) => `/notes/${id}${heading ? `?h=${encodeURIComponent(heading)}` : ''}`;
