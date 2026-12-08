import { useEffect, useState } from 'react';
import { decodeVerseId } from '../../lib/bible';
import { getChapter, plainText } from '../../lib/content';
import { chaptersOf, type VerseRange } from '../../lib/circles/extras';

export interface PassageVerse {
  id: number;
  v: number;
  chapter: number;
  text: string;
}

/** The text of a verse range, from the static content fetchers. `null` while loading, [] when it cannot be loaded. */
export function usePassage(range: VerseRange | null | undefined): PassageVerse[] | null {
  const start = range?.start;
  const end = range?.end;
  const [state, setState] = useState<{ key: string; verses: PassageVerse[] } | null>(null);
  const key = start === undefined ? '' : `${start}-${end}`;
  useEffect(() => {
    if (start === undefined || end === undefined) return;
    let live = true;
    Promise.all(chaptersOf({ start, end }).map((c) => getChapter(c.book, c.chapter).then((d) => ({ c, d }))))
      .then((all) => {
        const verses = all.flatMap(({ c, d }) =>
          d.verses
            .filter((v) => v.id >= start && v.id <= end)
            .map((v) => ({ id: v.id, v: decodeVerseId(v.id).verse, chapter: c.chapter, text: plainText(v.t) })),
        );
        if (live) setState({ key, verses });
      })
      .catch(() => live && setState({ key, verses: [] }));
    return () => {
      live = false;
    };
  }, [start, end, key]);
  return state?.key === key ? state.verses : null;
}
