import { useEffect, useState } from 'react';
import { passageFetchRange, passageLabel, type Passage } from '../../lib/prayer/model';
import { quoteText } from '../../lib/notes/refText';
import { versesInRange } from '../../lib/notes/verses';
import { Link } from 'react-router';
import { decodeVerseId, readPath } from '../../lib/bible';
import s from './prayer.module.css';

const cache = new Map<string, string>();

/** The verse text of a stored passage (opening verses of long ones), loaded from the static content. */
export function usePassageText(p: Passage, limit = 6): string {
  const key = `${p.start}-${p.end}-${limit}`;
  const [text, setText] = useState(cache.get(key) ?? '');
  useEffect(() => {
    if (cache.has(key)) return setText(cache.get(key)!);
    let live = true;
    const r = passageFetchRange(p);
    void versesInRange(r.start, r.end, limit + 1).then((v) => {
      const t = quoteText(v.slice(0, limit), v.length > limit);
      cache.set(key, t);
      if (live) setText(t);
    });
    return () => {
      live = false;
    };
  }, [key]); // eslint-disable-line react-hooks/exhaustive-deps
  return text;
}

export function PassageCard({ passage, onRemove }: { passage: Passage; onRemove?: () => void }) {
  const text = usePassageText(passage);
  const v = decodeVerseId(passage.start);
  return (
    <div className={s.passage} data-testid="passage">
      <div className={s.passageHead}>
        <Link to={readPath({ book: v.book, chapter: v.chapter, verse: v.verse })} className={s.passageRef}>{passageLabel(passage)}</Link>
        {onRemove && (
          <button type="button" className={s.linkBtn} onClick={onRemove} aria-label={`Remove ${passageLabel(passage)}`}>Remove</button>
        )}
      </div>
      {text && <p className={`${s.passageText} scripture`}>{text}</p>}
    </div>
  );
}
