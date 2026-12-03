import { Fragment, useEffect, useState } from 'react';
import { Link } from 'react-router';
import { decodeVerseId, formatVerseId, readPath } from '../../lib/bible';
import { getChapter, getLexiconEntry, getOccurrences, parseTokens, type ChapterVerse, type LexiconEntry } from '../../lib/content';
import { parseMarkdown, type Inline } from '../../lib/reader/markdown';
import { closeSheet } from '../../lib/stores';
import { Button, Chip, Spinner } from '../../ui';
import s from './lexicon.module.css';

export const LEXICON_SHEET_ID = 'lexicon';
const PAGE = 12;

function InlineView({ inl, onLink }: { inl: Inline; onLink: (code: string) => void }) {
  switch (inl.kind) {
    case 'text':
      return <>{inl.text}</>;
    case 'italic':
      return <em>{inl.text}</em>;
    case 'bold':
      return <strong>{inl.text}</strong>;
    case 'link':
      return (
        <button type="button" className={s.inlineLink} onClick={() => onLink(inl.code)}>
          {inl.code}
        </button>
      );
  }
}

/** Light-markdown definition text. */
function Definition({ md, onLink }: { md: string; onLink: (code: string) => void }) {
  const blocks = parseMarkdown(md);
  const out: React.ReactNode[] = [];
  let items: React.ReactNode[] = [];
  const flush = (k: number) => {
    if (items.length) out.push(<ul key={`ul${k}`}>{items}</ul>);
    items = [];
  };
  blocks.forEach((b, i) => {
    const kids = b.inlines.map((n, j) => <InlineView key={j} inl={n} onLink={onLink} />);
    if (b.kind === 'li') items.push(<li key={i}>{kids}</li>);
    else {
      flush(i);
      out.push(<p key={i}>{kids}</p>);
    }
  });
  flush(blocks.length);
  return <div className={s.def}>{out}</div>;
}

function Snippet({ verse, code }: { verse: ChapterVerse; code: string }) {
  const tokens = parseTokens(verse.t);
  let len = 0;
  const parts: React.ReactNode[] = [];
  for (let i = 0; i < tokens.length && len < 170; i++) {
    const t = tokens[i]!;
    if (t.kind === 'break') {
      parts.push(' ');
      continue;
    }
    len += t.text.length;
    parts.push(t.strongs === code ? <mark key={i}>{t.text}</mark> : <Fragment key={i}>{t.text}</Fragment>);
  }
  return (
    <>
      {parts}
      {len >= 170 ? '…' : ''}
    </>
  );
}

interface Occurrence {
  id: number;
  verse?: ChapterVerse;
}

function Occurrences({ code, ids }: { code: string; ids: number[] }) {
  const [page, setPage] = useState(0);
  const [rows, setRows] = useState<Occurrence[] | null>(null);
  const pages = Math.max(1, Math.ceil(ids.length / PAGE));

  useEffect(() => {
    let live = true;
    setRows(null);
    const slice = ids.slice(page * PAGE, page * PAGE + PAGE);
    void Promise.all(
      slice.map(async (id) => {
        const d = decodeVerseId(id);
        try {
          const ch = await getChapter(d.book, d.chapter);
          return { id, verse: ch.verses.find((v) => v.id === id) };
        } catch {
          return { id };
        }
      }),
    ).then((r) => live && setRows(r));
    return () => {
      live = false;
    };
  }, [ids, page]);

  return (
    <div className={s.occ} aria-label="Occurrences">
      <ol className={s.occList}>
        {(rows ?? slice(ids, page).map((id) => ({ id }) as Occurrence)).map((o) => {
          const d = decodeVerseId(o.id);
          return (
            <li key={o.id}>
              <Link to={readPath({ book: d.book, chapter: d.chapter, verse: d.verse })} className={s.occItem} onClick={() => closeSheet()}>
                <span className={s.occRef}>{formatVerseId(o.id)}</span>
                <span className={s.occText}>{o.verse ? <Snippet verse={o.verse} code={code} /> : rows ? '' : '…'}</span>
              </Link>
            </li>
          );
        })}
      </ol>
      <div className={s.pager}>
        <Button variant="tonal" size="sm" disabled={page === 0} onClick={() => setPage((p) => p - 1)}>
          Previous
        </Button>
        <span>
          Page {page + 1} of {pages}
        </span>
        <Button variant="tonal" size="sm" disabled={page >= pages - 1} onClick={() => setPage((p) => p + 1)}>
          Next
        </Button>
      </div>
    </div>
  );
}

const slice = (ids: number[], page: number) => ids.slice(page * PAGE, page * PAGE + PAGE);

/** Strong's lexicon entry with definition, derivation, see-also links and the paginated reverse concordance. */
export function LexiconSheet({ strongs }: { strongs: string }) {
  const [stack, setStack] = useState<string[]>([strongs]);
  const code = stack[stack.length - 1]!;
  const [entry, setEntry] = useState<LexiconEntry | null | undefined>(undefined);
  const [occ, setOcc] = useState<number[] | null | undefined>(undefined);
  const [showOcc, setShowOcc] = useState(false);

  useEffect(() => {
    let live = true;
    setEntry(undefined);
    setOcc(undefined);
    setShowOcc(false);
    getLexiconEntry(code).then(
      (e) => live && setEntry(e),
      () => live && setEntry(null),
    );
    getOccurrences(code).then(
      (o) => live && setOcc(o),
      () => live && setOcc(null),
    );
    return () => {
      live = false;
    };
  }, [code]);

  const go = (c: string) => setStack((st) => [...st, c]);

  if (entry === undefined) {
    return (
      <div className={s.center}>
        <Spinner size={28} />
      </div>
    );
  }
  if (entry === null) {
    return (
      <div className={s.body}>
        <p className={s.muted}>No lexicon entry for {code}.</p>
      </div>
    );
  }
  return (
    <div className={s.body} data-testid="lexicon-entry">
      {stack.length > 1 && (
        <button type="button" className={s.back} onClick={() => setStack((st) => st.slice(0, -1))}>
          Back to {stack[stack.length - 2]}
        </button>
      )}
      <div className={s.head}>
        <span className={s.lemma} lang={code.startsWith('H') ? 'he' : 'el'}>
          {entry.lemma}
        </span>
        <span className={s.code}>{entry.strongs}</span>
      </div>
      <p className={s.translit}>
        {entry.translit}
        {entry.pron ? <span className={s.pron}> · {entry.pron}</span> : null}
      </p>
      {entry.def && <Definition md={entry.def} onLink={go} />}
      {entry.deriv && (
        <div className={s.section}>
          <h3 className={s.h}>Derivation</h3>
          <Definition md={entry.deriv} onLink={go} />
        </div>
      )}
      {entry.see.length > 0 && (
        <div className={s.section}>
          <h3 className={s.h}>See also</h3>
          <div className={s.chips}>
            {entry.see.map((c) => (
              <Chip key={c} onClick={() => go(c)}>
                {c}
              </Chip>
            ))}
          </div>
        </div>
      )}
      <div className={s.section}>
        {occ && occ.length > 0 ? (
          showOcc ? (
            <>
              <h3 className={s.h}>{occ.length.toLocaleString()} occurrences</h3>
              <Occurrences code={code} ids={occ} />
            </>
          ) : (
            <Button variant="tonal" fullWidth onClick={() => setShowOcc(true)}>
              See every occurrence ({occ.length.toLocaleString()})
            </Button>
          )
        ) : occ === undefined ? (
          <Spinner size={20} />
        ) : (
          <p className={s.muted}>No occurrences indexed.</p>
        )}
      </div>
    </div>
  );
}
