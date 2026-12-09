import { Fragment, type ReactNode } from 'react';
import { Link } from 'react-router';
import { readPath, type BibleRef } from '../../lib/bible';
import { parse, safeUrl, type MdBlock, type MdSpan } from '../../lib/notes/markdown';
import s from './notes.module.css';

const refPath = (r: BibleRef) => readPath({ book: r.book, chapter: r.chapter, ...(r.verseStart !== undefined ? { verse: r.verseStart } : {}) });

function styled(span: { bold: boolean; italic: boolean }, node: ReactNode): ReactNode {
  let out = node;
  if (span.italic) out = <em>{out}</em>;
  if (span.bold) out = <strong>{out}</strong>;
  return out;
}

function Spans({ spans }: { spans: MdSpan[] }) {
  return (
    <>
      {spans.map((sp, i) => {
        switch (sp.t) {
          case 'text':
            return <Fragment key={i}>{styled(sp, sp.text)}</Fragment>;
          case 'code':
            return <code key={i}>{sp.text}</code>;
          case 'ref':
            return (
              <Link key={i} to={refPath(sp.ref)} className={s.refLink} data-testid="ref-link">
                {styled(sp, sp.text)}
              </Link>
            );
          case 'wiki':
            if (sp.bookRef) {
              const to = `/books/${sp.bookRef.bookId}/${sp.bookRef.section}${sp.bookRef.start !== undefined && sp.bookRef.start > 0 ? `?block=${sp.bookRef.start}` : ''}`;
              return (
                <Link key={i} to={to} className={s.refLink} data-testid="book-ref-link">
                  {sp.label}
                </Link>
              );
            }
            return sp.ref ? (
              <Link key={i} to={refPath(sp.ref)} className={s.refLink} data-testid="ref-link">
                {sp.label}
              </Link>
            ) : (
              <span key={i} className={s.wikiPlain}>
                {sp.label}
              </span>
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

/**
 * Safe Markdown preview: renders the parsed AST as React elements (no HTML parsing or injection). References and
 * wikilinks link to the reader; checklist boxes call `onToggleTask(sourceLine)`.
 */
export function MarkdownView({ md, onToggleTask }: { md: string; onToggleTask?: (line: number) => void }) {
  const blocks = parse(md);
  const out: ReactNode[] = [];
  let list: { kind: 'ul' | 'ol'; items: ReactNode[] } | null = null;
  const flush = () => {
    if (!list) return;
    const Tag = list.kind;
    out.push(<Tag key={`l${out.length}`} className={s.mdList}>{list.items}</Tag>);
    list = null;
  };
  const item = (kind: 'ul' | 'ol', node: ReactNode) => {
    if (list && list.kind !== kind) flush();
    list ??= { kind, items: [] };
    list.items.push(node);
  };
  blocks.forEach((b: MdBlock, i) => {
    if (b.t === 'bullet') item('ul', <li key={i} style={{ marginInlineStart: b.depth * 16 }}><Spans spans={b.spans} /></li>);
    else if (b.t === 'num') item('ol', <li key={i} value={b.number} style={{ marginInlineStart: b.depth * 16 }}><Spans spans={b.spans} /></li>);
    else if (b.t === 'task')
      item(
        'ul',
        <li key={i} className={s.task} style={{ marginInlineStart: b.depth * 16 }}>
          <input
            type="checkbox"
            checked={b.checked}
            disabled={!onToggleTask}
            onChange={() => onToggleTask?.(b.line)}
            aria-label={`Toggle: ${b.spans.map((x) => ('text' in x ? x.text : 'label' in x ? x.label : '')).join('').slice(0, 60)}`}
          />
          <span className={b.checked ? s.done : undefined}><Spans spans={b.spans} /></span>
        </li>,
      );
    else {
      flush();
      if (b.t === 'heading') {
        const H = (`h${Math.min(b.level + 1, 6)}`) as 'h2';
        out.push(<H key={i} className={s.mdHeading}><Spans spans={b.spans} /></H>);
      } else if (b.t === 'p') out.push(<p key={i}><Spans spans={b.spans} /></p>);
      else if (b.t === 'quote') out.push(<blockquote key={i} className={`${s.mdQuote} scripture`}><Spans spans={b.spans} /></blockquote>);
      else if (b.t === 'code') out.push(<pre key={i}><code>{b.text}</code></pre>);
      else out.push(<hr key={i} />);
    }
  });
  flush();
  return <div className={s.md} data-testid="note-preview">{out}</div>;
}
