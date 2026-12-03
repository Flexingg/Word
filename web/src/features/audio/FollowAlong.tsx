import { useEffect, useRef, useState } from 'react';
import { getChapter, plainText } from '../../lib/content';
import type { ChapterContent } from '../../lib/contentTypes';
import { player, usePlayer, type ChapterRef } from '../../lib/stores';
import { useSetting } from '../../data';
import { Spinner } from '../../ui';
import s from './audio.module.css';

/** The chapter text with the verse being read highlighted; tap a verse to jump to it. */
export function FollowAlong({ chapter }: { chapter: ChapterRef }) {
  const [content, setContent] = useState<ChapterContent | null>(null);
  const [failed, setFailed] = useState(false);
  const verse = usePlayer((p) => p.verse);
  const reader = useSetting((x) => x.reader);
  const box = useRef<HTMLDivElement>(null);

  useEffect(() => {
    let live = true;
    setContent(null);
    setFailed(false);
    getChapter(chapter.book, chapter.chapter)
      .then((c) => live && setContent(c))
      .catch(() => live && setFailed(true));
    return () => {
      live = false;
    };
  }, [chapter.book, chapter.chapter]);

  // Keep the verse being read in the middle of the text box.
  useEffect(() => {
    const el = box.current;
    if (!el || verse === null) return;
    const row = el.querySelector<HTMLElement>(`[data-verse="${verse}"]`);
    if (!row) return;
    const reduce = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches || document.documentElement.dataset.reduceMotion === 'true';
    el.scrollTo({ top: row.offsetTop - el.clientHeight / 2 + row.offsetHeight / 2, behavior: reduce ? 'auto' : 'smooth' });
  }, [verse, content]);

  return (
    <div
      ref={box}
      className={`${s.follow} scripture`}
      data-testid="follow-along"
      style={{ ['--scripture-size' as string]: `${reader.fontSize}px`, ['--scripture-leading' as string]: String(reader.lineHeight) }}
    >
      {!content && !failed && (
        <div className={s.center}>
          <Spinner />
        </div>
      )}
      {failed && <p className={s.muted}>The text isn&apos;t available offline yet. The audio will still play.</p>}
      {content?.verses.map((v) => (
        <button
          key={v.v}
          type="button"
          className={v.v === verse ? `${s.verse} ${s.verseNow}` : s.verse}
          data-verse={v.v}
          aria-current={v.v === verse ? 'true' : undefined}
          onClick={() => player.seekToVerse(v.v)}
        >
          <sup className={s.vnum}>{v.v}</sup> {plainText(v.t)}
        </button>
      ))}
    </div>
  );
}
