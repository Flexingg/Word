import { useEffect, useState } from 'react';
import { getAudioManifest } from '../../lib/content';
import { chapterId } from '../../lib/bible';
import { player, type ChapterRef } from '../../lib/stores';

/** `hasAudio(ref)`: true until the manifest is known (then exact); Galatians has none. */
export function useHasAudio(): (ref: ChapterRef) => boolean {
  const [chapters, setChapters] = useState<Record<string, unknown> | null>(null);
  useEffect(() => {
    let live = true;
    getAudioManifest()
      .then((m) => live && setChapters(m.chapters))
      .catch(() => undefined);
    return () => {
      live = false;
    };
  }, []);
  return (ref) => !chapters || String(chapterId(ref.book, ref.chapter)) in chapters;
}

/** Start a chapter and, once it has loaded, jump to a position (used for flags set on chapters without verse timings). */
export function playAtMs(ref: ChapterRef, ms: number): void {
  player.play(ref);
  const unsub = player.subscribe(() => {
    const s = player.get();
    if (s.chapter?.book === ref.book && s.chapter.chapter === ref.chapter && s.status !== 'loading' && s.status !== 'idle') {
      unsub();
      player.seekToMs(ms);
    }
  });
  setTimeout(unsub, 15_000);
}
