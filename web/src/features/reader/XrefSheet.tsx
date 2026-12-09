import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { useCollection, useWriter } from '../../data';
import { decodeVerseId, formatSelection, formatVerseId, readPath } from '../../lib/bible';
import { findBookCitationsForVerse, type BookCitationHit } from '../../lib/books/store';
import { getChapter, getChapterXrefs, plainText, type XrefEntry } from '../../lib/content';
import { closeSheet } from '../../lib/stores';
import { Button, IconButton, Spinner } from '../../ui';
import { CrossLinkModal } from '../books/CrossLinkModal';
import { deleteCircleCrossRef } from '../circles/api2';
import { useMyCircles } from '../circles/hooks';
import { useAllCircleCrossRefs } from '../circles/hooks2';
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

/** Cross references of one verse with personal links, Circle links, and citations in imported books. */
export function XrefSheet({ verse }: { verse: number }) {
  const { user } = useAuth();
  const [refs, setRefs] = useState<XrefEntry[] | null>(null);
  const [citations, setCitations] = useState<BookCitationHit[]>([]);
  const [addOpen, setAddOpen] = useState(false);

  const xrefCol = useCollection('crossLinks');
  const xrefWriter = useWriter('crossLinks');
  const circles = useMyCircles();
  const cids = useMemo(() => circles.data.map((c) => c.id), [circles.data]);
  const circleXrefs = useAllCircleCrossRefs(cids);

  useEffect(() => {
    let live = true;
    const d = decodeVerseId(verse);
    getChapterXrefs(d.book, d.chapter).then(
      (m) => live && setRefs(m[String(verse)] ?? []),
      () => live && setRefs([]),
    );
    findBookCitationsForVerse(verse, verse).then(
      (hits) => live && setCitations(hits),
      () => live && setCitations([]),
    );
    return () => {
      live = false;
    };
  }, [verse]);

  const myLinks = useMemo(
    () =>
      xrefCol.docs.filter(
        (x) =>
          (x.sourceKind === 'bible' && verse >= x.sourceStart && verse <= x.sourceEnd) ||
          (x.targetKind === 'bible' && verse >= x.targetStart && verse <= x.targetEnd),
      ),
    [xrefCol.docs, verse],
  );

  const matchingCircleLinks = useMemo(
    () =>
      circleXrefs.filter(
        (x) =>
          (x.sourceKind === 'bible' && verse >= x.sourceStart && verse <= x.sourceEnd) ||
          (x.targetKind === 'bible' && verse >= x.targetStart && verse <= x.targetEnd),
      ),
    [circleXrefs, verse],
  );

  const linkTargetOf = (x: {
    sourceKind: 'bible' | 'book';
    sourceBookId?: string | null;
    sourceSection?: number | null;
    sourceStart: number;
    sourceEnd: number;
    targetKind: 'bible' | 'book';
    targetBookId?: string | null;
    targetSection?: number | null;
    targetStart: number;
    sourceLabel: string;
    targetLabel: string;
  }) => {
    const isSource = x.sourceKind === 'bible' && verse >= x.sourceStart && verse <= x.sourceEnd;
    const kind = isSource ? x.targetKind : x.sourceKind;
    const label = isSource ? x.targetLabel : x.sourceLabel;
    const to =
      kind === 'bible'
        ? readPath(decodeVerseId(isSource ? x.targetStart : x.sourceStart))
        : `/books/${isSource ? x.targetBookId : x.sourceBookId}/${(isSource ? x.targetSection : x.sourceSection) ?? 0}?block=${isSource ? x.targetStart : x.sourceStart}`;
    return { label, to };
  };

  if (!refs) {
    return (
      <div className={s.center}>
        <Spinner size={28} />
      </div>
    );
  }

  const verseLabel = formatVerseId(verse);
  const nothing = refs.length === 0 && myLinks.length === 0 && matchingCircleLinks.length === 0 && citations.length === 0;

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <div>
        <Button size="sm" variant="tonal" icon="plus" onClick={() => setAddOpen(true)}>
          Add link
        </Button>
      </div>

      {myLinks.length > 0 && (
        <section aria-label="My links">
          <h3 style={{ fontSize: '0.85rem', color: 'var(--text-muted)', margin: '0 0 6px' }}>My links</h3>
          <ol className={s.list}>
            {myLinks.map((x) => {
              const { label, to } = linkTargetOf(x);
              return (
                <li key={x.id} style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  <Link to={to} className={s.item} style={{ flex: 1 }} onClick={() => closeSheet(XREF_SHEET_ID)}>
                    <span className={s.ref}>{label}</span>
                    {x.note && <span className={s.text}>{x.note}</span>}
                  </Link>
                  <IconButton icon="trash" label="Delete link" size="sm" onClick={() => void xrefWriter.remove(x.id)} />
                </li>
              );
            })}
          </ol>
        </section>
      )}

      {matchingCircleLinks.length > 0 && (
        <section aria-label="Circle links">
          <h3 style={{ fontSize: '0.85rem', color: 'var(--text-muted)', margin: '0 0 6px' }}>Circle links</h3>
          <ol className={s.list}>
            {matchingCircleLinks.map((x) => {
              const { label, to } = linkTargetOf(x);
              return (
                <li key={`${x.circleId}-${x.id}`} style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  <Link to={to} className={s.item} style={{ flex: 1 }} onClick={() => closeSheet(XREF_SHEET_ID)}>
                    <span className={s.ref}>{label}</span>
                    <span className={s.text}>{x.authorName}{x.note ? ` · ${x.note}` : ''}</span>
                  </Link>
                  {user?.uid === x.author && (
                    <IconButton
                      icon="trash"
                      label="Delete circle link"
                      size="sm"
                      onClick={() => void deleteCircleCrossRef(x.circleId, x.id)}
                    />
                  )}
                </li>
              );
            })}
          </ol>
        </section>
      )}

      {citations.length > 0 && (
        <section aria-label="Cited in your books">
          <h3 style={{ fontSize: '0.85rem', color: 'var(--text-muted)', margin: '0 0 6px' }}>Cited in your books</h3>
          <ol className={s.list}>
            {citations.map((c) => (
              <li key={`${c.bookId}-${c.sectionIdx}-${c.blockIdx}`}>
                <Link
                  to={`/books/${c.bookId}/${c.sectionIdx}?block=${c.blockIdx}`}
                  className={s.item}
                  onClick={() => closeSheet(XREF_SHEET_ID)}
                >
                  <span className={s.ref}>
                    {c.bookTitle} · {c.sectionTitle}, ¶{c.blockIdx}
                  </span>
                  {c.snippet && <span className={s.text}>{c.snippet}</span>}
                </Link>
              </li>
            ))}
          </ol>
        </section>
      )}

      {refs.length > 0 && (
        <section aria-label="Cross references">
          {(myLinks.length > 0 || matchingCircleLinks.length > 0 || citations.length > 0) && (
            <h3 style={{ fontSize: '0.85rem', color: 'var(--text-muted)', margin: '0 0 6px' }}>Scripture cross references</h3>
          )}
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
        </section>
      )}

      {nothing && <p className={s.empty}>No cross references for this verse.</p>}

      <CrossLinkModal
        open={addOpen}
        onClose={() => setAddOpen(false)}
        source={{ kind: 'bible', start: verse, end: verse, label: verseLabel }}
      />
    </div>
  );
}
