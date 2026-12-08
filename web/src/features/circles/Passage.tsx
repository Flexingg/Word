import { Link } from 'react-router';
import { decodeVerseId, readPath } from '../../lib/bible';
import { rangeLabel, type VerseRange } from '../../lib/circles/extras';
import { Spinner } from '../../ui';
import { usePassage } from './passage';
import s from './circles.module.css';

/** A passage: reference (links to the reader) and its text with verse numbers. `max` limits the verses shown. */
export function Passage({ range, max }: { range: VerseRange; max?: number }) {
  const verses = usePassage(range);
  const first = decodeVerseId(range.start);
  return (
    <div className={s.section}>
      <Link to={readPath({ book: first.book, chapter: first.chapter, verse: first.verse })} className={s.title}>
        {rangeLabel(range)}
      </Link>
      {verses === null ? (
        <Spinner size={18} />
      ) : (
        <p className={`${s.passage} scripture`}>
          {(max ? verses.slice(0, max) : verses).map((v) => (
            <span key={v.id}>
              <sup>{v.v}</sup>
              {v.text}{' '}
            </span>
          ))}
          {max && verses.length > max ? '…' : ''}
        </p>
      )}
    </div>
  );
}
