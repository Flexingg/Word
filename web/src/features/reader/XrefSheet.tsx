import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { decodeVerseId, formatSelection, readPath } from '../../lib/bible';
import { getChapter, getChapterXrefs, plainText, type XrefEntry } from '../../lib/content';
import { closeSheet } from '../../lib/stores';
import { Spinner } from '../../ui';
import s from './xref.module.css';

export const XREF_SHEET_ID = 'xrefs';

function rangeIds(start: number, end: number): number[] {
  const ids: number[] = [];
  for (let i = start; i <= end && ids.length < 40; i++) ids.push(i);
  return ids;
}

function Preview({ entry }: { entry: XrefEntry }) {
  const [text, setText] = useState<string | null>(null);
  const [start, end] = entry;
  useEffect(() => {
    let live = true;
    const d = decodeVerseId(start);
    getChapter(d.book, d.chapter).then(
      (ch) => {
        const e = end >= start ? end : start;
        const t = ch.verses.filter((v) => v.id >= start && v.id <= e).map((v) => plainText(v.t)).join(' ');
        if (live) setText(t.length > 220 ? `${t.slice(0, 220)}…` : t);
      },
      () => live && setText(''),
    );
    return () => {
      live = false;
    };
  }, [start, end]);
  return <span className={s.text}>{text ?? '…'}</span>;
}

/** Cross references of one verse with the referenced text. */
export function XrefSheet({ verse }: { verse: number }) {
  const [refs, setRefs] = useState<XrefEntry[] | null>(null);
  useEffect(() => {
    let live = true;
    const d = decodeVerseId(verse);
    getChapterXrefs(d.book, d.chapter).then(
      (m) => live && setRefs(m[String(verse)] ?? []),
      () => live && setRefs([]),
    );
    return () => {
      live = false;
    };
  }, [verse]);

  if (!refs) {
    return (
      <div className={s.center}>
        <Spinner size={28} />
      </div>
    );
  }
  if (!refs.length) return <p className={s.empty}>No cross references for this verse.</p>;
  return (
    <ol className={s.list} aria-label="Cross references">
      {refs.map((r) => {
        const d = decodeVerseId(r[0]);
        return (
          <li key={`${r[0]}-${r[1]}`}>
            <Link to={readPath({ book: d.book, chapter: d.chapter, verse: d.verse })} className={s.item} onClick={() => closeSheet(XREF_SHEET_ID)}>
              <span className={s.ref}>{formatSelection(rangeIds(r[0], r[1]))}</span>
              <Preview entry={r} />
            </Link>
          </li>
        );
      })}
    </ol>
  );
}
