import { Fragment, type ReactNode } from 'react';
import { Link } from 'react-router';
import { readPath, type BibleRef } from '../../lib/bible';
import { parse, plainText, safeUrl, type MdBlock, type MdSpan } from '../../lib/notes/markdown';
import type { WikiIndex } from '../../lib/notes/wikiIndex';
import { headingSlug, tagRanges } from '../../lib/notes/wikiSyntax';
import { notePath, tagPath, topicPath } from './useWiki';
import s from './notes.module.css';

const refPath = (r: BibleRef) => readPath({ book: r.book, chapter: r.chapter, ...(r.verseStart !== undefined ? { verse: r.verseStart } : {}) });

function styled(span: { bold: boolean; italic: boolean }, node: ReactNode): ReactNode {
  let out = node;
  if (span.italic) out = <em>{out}</em>;
  if (span.bold) out = <strong>{out}</strong>;
  return out;
}

/** Note links, topics and `#tags` are only live where the caller hands over the wiki index (the note editor). */
function Spans({ spans, wiki, tags = true }: { spans: MdSpan[]; wiki?: WikiIndex | undefined; tags?: boolean }) {
  return (
    <>
      {spans.map((sp, i) => {
        switch (sp.t) {
          case 'text': {
            const found = wiki && tags ? tagRanges(sp.text) : [];
            if (found.length === 0) return <Fragment key={i}>{styled(sp, sp.text)}</Fragment>;
            const parts: ReactNode[] = [];
            let at = 0;
            for (const t of found) {
              if (t.start > at) parts.push(sp.text.slice(at, t.start));
              parts.push(
                <Link key={t.start} to={tagPath(t.name)} className={s.tagLink} data-testid="tag-link">
                  {sp.text.slice(t.start, t.end)}
                </Link>,
              );
              at = t.end;
            }
            if (at < sp.text.length) parts.push(sp.text.slice(at));
            return <Fragment key={i}>{styled(sp, parts)}</Fragment>;
          }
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
            if (sp.ref) {
              return (
                <Link key={i} to={refPath(sp.ref)} className={s.refLink} data-testid="ref-link">
                  {sp.label === sp.target ? sp.label.replace('#', ':') : sp.label}
                </Link>
              );
            }
            if (wiki) {
              const hash = sp.target.indexOf('#');
              const page = (hash < 0 ? sp.target : sp.target.slice(0, hash)).trim();
              const heading = hash < 0 ? '' : sp.target.slice(hash + 1).trim();
              if (!page) {
                // `[[#Heading]]` points inside this note.
                return (
                  <button key={i} type="button" className={s.wikiButton} onClick={() => document.getElementById(`h-${headingSlug(heading)}`)?.scrollIntoView({ block: 'start' })}>
                    {sp.label === sp.target ? heading : sp.label}
                  </button>
                );
              }
              const note = wiki.resolve(page);
              const shown = sp.label === sp.target ? (heading ? `${page} › ${heading}` : page) : sp.label;
              return note ? (
                <Link key={i} to={notePath(note.id, heading)} className={s.refLink} data-testid="note-link">
                  {shown}
                </Link>
              ) : (
                <Link key={i} to={topicPath(page)} className={s.topicLink} data-testid="topic-link" title="No note with this title yet. Open it to create one.">
                  {shown}
                </Link>
              );
            }
            return (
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
export function MarkdownView({ md, onToggleTask, wiki }: { md: string; onToggleTask?: (line: number) => void; wiki?: WikiIndex }) {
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
    if (b.t === 'bullet') item('ul', <li key={i} style={{ marginInlineStart: b.depth * 16 }}><Spans spans={b.spans} wiki={wiki} /></li>);
    else if (b.t === 'num') item('ol', <li key={i} value={b.number} style={{ marginInlineStart: b.depth * 16 }}><Spans spans={b.spans} wiki={wiki} /></li>);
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
          <span className={b.checked ? s.done : undefined}><Spans spans={b.spans} wiki={wiki} /></span>
        </li>,
      );
    else {
      flush();
      if (b.t === 'heading') {
        const H = (`h${Math.min(b.level + 1, 6)}`) as 'h2';
        out.push(<H key={i} className={s.mdHeading} {...(wiki ? { id: `h-${headingSlug(plainText(b.spans))}` } : {})}><Spans spans={b.spans} wiki={wiki} tags={false} /></H>);
      } else if (b.t === 'p') out.push(<p key={i}><Spans spans={b.spans} wiki={wiki} /></p>);
      else if (b.t === 'quote') out.push(<blockquote key={i} className={`${s.mdQuote} scripture`}><Spans spans={b.spans} wiki={wiki} /></blockquote>);
      else if (b.t === 'code') out.push(<pre key={i}><code>{b.text}</code></pre>);
      else out.push(<hr key={i} />);
    }
  });
  flush();
  return <div className={s.md} data-testid="note-preview">{out}</div>;
}
