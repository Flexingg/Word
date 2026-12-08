import { Fragment, useState, type ReactNode } from 'react';
import { Link, useNavigate } from 'react-router';
import { decodeVerseId, formatReference, readPath, type BibleRef } from '../../lib/bible';
import { memorizeVerse } from './ops';
import { parse, safeUrl, type MdSpan } from '../../lib/notes/markdown';
import { rangeLabel, type VerseRange } from '../../lib/circles/extras';
import { openSheet, closeSheet, toast } from '../../lib/stores';
import { useUid } from '../../data';
import { Button, Spinner } from '../../ui';
import { usePassage } from '../circles/passage';
import { rangeOfRef } from '../../lib/catechism/refs';
import { useCards } from './hooks';
import s from './catechism.module.css';

const VERSE_SHEET = 'catechism-verse';

/** The sheet a tapped reference opens: the verse text, "Open in reader" and "Memorize this verse". */
function VerseSheet({ range }: { range: VerseRange }) {
  const uid = useUid();
  const cards = useCards();
  const verses = usePassage(range);
  const first = decodeVerseId(range.start);
  const navigate = useNavigate();
  const [busy, setBusy] = useState(false);
  const memorize = async () => {
    setBusy(true);
    try {
      const added = memorizeVerse(uid, range.start, range.end, cards.docs);
      toast(added ? `Added ${rangeLabel(range)} to your memory verses` : 'Already in your memory verses', { kind: added ? 'success' : 'info' });
    } catch (e) {
      toast(`Could not add the verse: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className={s.form}>
      {verses === null ? (
        <Spinner size={20} />
      ) : verses.length === 0 ? (
        <p className={s.muted}>The text could not be loaded.</p>
      ) : (
        <p className={`${s.verseText} scripture`} data-testid="verse-sheet-text">
          {verses.slice(0, 40).map((v) => (
            <span key={v.id}>
              <sup>{v.v}</sup>
              {v.text}{' '}
            </span>
          ))}
        </p>
      )}
      <div className={s.actions}>
        <Button
          icon="read"
          onClick={() => {
            closeSheet(VERSE_SHEET);
            navigate(readPath({ book: first.book, chapter: first.chapter, verse: first.verse }));
          }}
        >
          Open in reader
        </Button>
        <Button variant="tonal" icon="plus" loading={busy} onClick={() => void memorize()}>
          Memorize this verse
        </Button>
      </div>
    </div>
  );
}

export function openVerse(ref: BibleRef): void {
  const range = rangeOfRef(ref);
  openSheet({ id: VERSE_SHEET, title: formatReference(ref), size: 'auto', content: <VerseSheet range={range} /> });
}

function Spans({ spans }: { spans: MdSpan[] }): ReactNode {
  return (
    <>
      {spans.map((sp, i) => {
        const wrap = (n: ReactNode) => (sp.t === 'text' || sp.t === 'ref' ? styled(sp, n) : n);
        switch (sp.t) {
          case 'text':
            return <Fragment key={i}>{wrap(sp.text)}</Fragment>;
          case 'code':
            return <code key={i}>{sp.text}</code>;
          case 'ref':
            return (
              <button key={i} type="button" className={s.refLink} data-testid="verse-link" onClick={() => openVerse(sp.ref)}>
                {wrap(sp.text)}
              </button>
            );
          case 'wiki':
            return sp.ref ? (
              <button key={i} type="button" className={s.refLink} data-testid="verse-link" onClick={() => openVerse(sp.ref!)}>
                {sp.label}
              </button>
            ) : (
              <Fragment key={i}>{sp.label}</Fragment>
            );
          case 'link': {
            const url = safeUrl(sp.url);
            if (!url) return <Fragment key={i}>{sp.label}</Fragment>;
            if (url.startsWith('/')) return <Link key={i} to={url}>{sp.label}</Link>;
            return (
              <a key={i} href={url} target="_blank" rel="noopener noreferrer">
                {sp.label}
              </a>
            );
          }
        }
      })}
    </>
  );
}

function styled(span: { bold: boolean; italic: boolean }, node: ReactNode): ReactNode {
  let out = node;
  if (span.italic) out = <em>{out}</em>;
  if (span.bold) out = <strong>{out}</strong>;
  return out;
}

/**
 * An answer in the notes Markdown dialect. Bible references are detected automatically and are buttons that open the verse
 * sheet (`openVerse`). Safe by construction: the AST is rendered as React elements, no HTML is parsed.
 */
export function AnswerView({ md }: { md: string }) {
  const blocks = parse(md);
  const out: ReactNode[] = [];
  let list: { kind: 'ul' | 'ol'; items: ReactNode[] } | null = null;
  const flush = () => {
    if (!list) return;
    const Tag = list.kind;
    out.push(<Tag key={`l${out.length}`}>{list.items}</Tag>);
    list = null;
  };
  const item = (kind: 'ul' | 'ol', node: ReactNode) => {
    if (list && list.kind !== kind) flush();
    list ??= { kind, items: [] };
    list.items.push(node);
  };
  blocks.forEach((b, i) => {
    if (b.t === 'bullet') item('ul', <li key={i}><Spans spans={b.spans} /></li>);
    else if (b.t === 'num') item('ol', <li key={i} value={b.number}><Spans spans={b.spans} /></li>);
    else if (b.t === 'task') item('ul', <li key={i}><Spans spans={b.spans} /></li>);
    else {
      flush();
      if (b.t === 'heading') out.push(<h3 key={i} className={s.answerHeading}><Spans spans={b.spans} /></h3>);
      else if (b.t === 'p') out.push(<p key={i}><Spans spans={b.spans} /></p>);
      else if (b.t === 'quote') out.push(<blockquote key={i}><Spans spans={b.spans} /></blockquote>);
      else if (b.t === 'code') out.push(<pre key={i}><code>{b.text}</code></pre>);
      else out.push(<hr key={i} />);
    }
  });
  flush();
  return <div className={s.answer} data-testid="catechism-answer">{out}</div>;
}
