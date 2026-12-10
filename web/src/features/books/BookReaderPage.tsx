import { Fragment, useEffect, useMemo, useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { HIGHLIGHT_COLORS, useCollection, useWriter, type HighlightColorId } from '../../data';
import { decodeVerseId, formatVerseId, readPath } from '../../lib/bible';
import { parseBlocks, type BookBlock, type StyleSpan } from '../../lib/books/markup';
import type { BookScriptureRef } from '../../lib/books/refs';
import { getBook, getBookChapter, getSectionRefs, type LocalBookMeta, type StoredBookChapter } from '../../lib/books/store';
import { bookLayerForSection, personColor } from '../../lib/circles/extras';
import { getChapter, plainText } from '../../lib/content';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, Icon, IconButton, Sheet, Spinner } from '../../ui';
import { whoOf } from '../circles/api';
import { createNote, deleteCircleCrossRef, shareBookQuote } from '../circles/api2';
import { useMembers, useMyCircles } from '../circles/hooks';
import { useAllCircleCrossRefs, useCircleBookLayers } from '../circles/hooks2';
import { CrossLinkModal } from './CrossLinkModal';
import s from './books.module.css';

function renderStyledSlice(text: string, spans: readonly StyleSpan[], start: number, end: number): ReactNode {
  if (end <= start) return null;
  const points = new Set<number>([start, end]);
  for (const sp of spans) {
    if (sp.end > start && sp.start < end) {
      points.add(Math.max(start, sp.start));
      points.add(Math.min(end, sp.end));
    }
  }
  const sorted = [...points].sort((a, b) => a - b);
  return sorted.slice(0, -1).map((a, idx) => {
    const b = sorted[idx + 1]!;
    let node: ReactNode = text.slice(a, b);
    for (const sp of spans) {
      if (sp.start <= a && sp.end >= b) {
        if (sp.style === 'bold') node = <strong>{node}</strong>;
        else if (sp.style === 'italic') node = <em>{node}</em>;
        else if (sp.style === 'super') node = <sup>{node}</sup>;
        else if (sp.style === 'smallCaps') node = <span className={s.smallCaps}>{node}</span>;
      }
    }
    return <Fragment key={idx}>{node}</Fragment>;
  });
}

function BlockContent({
  block,
  refs,
  onPickRef,
}: {
  block: BookBlock;
  refs: readonly BookScriptureRef[];
  onPickRef: (r: BookScriptureRef, label: string) => void;
}) {
  if (refs.length === 0) {
    return <>{renderStyledSlice(block.text, block.spans, 0, block.text.length)}</>;
  }
  const sorted = [...refs].sort((a, b) => a.startOff - b.startOff);
  const out: ReactNode[] = [];
  let pos = 0;
  for (let i = 0; i < sorted.length; i++) {
    const r = sorted[i]!;
    if (r.startOff < pos || r.endOff > block.text.length) continue;
    if (r.startOff > pos) {
      out.push(<Fragment key={`t${i}`}>{renderStyledSlice(block.text, block.spans, pos, r.startOff)}</Fragment>);
    }
    const label = block.text.slice(r.startOff, r.endOff);
    out.push(
      <button
        key={`r${i}`}
        type="button"
        className={s.refBtn}
        onClick={(e) => {
          e.stopPropagation();
          onPickRef(r, label);
        }}
      >
        {label}
      </button>,
    );
    pos = r.endOff;
  }
  if (pos < block.text.length) {
    out.push(<Fragment key="end">{renderStyledSlice(block.text, block.spans, pos, block.text.length)}</Fragment>);
  }
  return <>{out}</>;
}

function VersePreviewSheet({
  refHit,
  onClose,
}: {
  refHit: { ref: BookScriptureRef; label: string } | null;
  onClose: () => void;
}) {
  const [text, setText] = useState<string | null>(null);
  useEffect(() => {
    if (!refHit) return;
    let live = true;
    setText(null);
    const d = decodeVerseId(refHit.ref.verseStart);
    getChapter(d.book, d.chapter).then(
      (ch) => {
        const joined = ch.verses
          .filter((v) => v.id >= refHit.ref.verseStart && v.id <= refHit.ref.verseEnd)
          .map((v) => `${v.v} ${plainText(v.t)}`)
          .join(' ');
        if (live) setText(joined || 'Verse text unavailable.');
      },
      () => live && setText('Verse text unavailable.'),
    );
    return () => {
      live = false;
    };
  }, [refHit]);

  if (!refHit) return null;
  const d = decodeVerseId(refHit.ref.verseStart);
  return (
    <Sheet open onClose={onClose} title={refHit.label || formatVerseId(refHit.ref.verseStart)} size="auto">
      <div className={s.form}>
        {text === null ? <Spinner /> : <p className="scripture" style={{ margin: 0, lineHeight: 1.7 }}>{text}</p>}
        <div className={s.actions}>
          <Button icon="read" to={readPath({ book: d.book, chapter: d.chapter, verse: d.verse })} onClick={onClose}>
            Open in Bible
          </Button>
          <Button variant="ghost" onClick={onClose}>
            Close
          </Button>
        </div>
      </div>
    </Sheet>
  );
}

export function BookReaderPage() {
  const { bookId = '', section: sectionParam } = useParams();
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const { user } = useAuth();

  const sectionIdx = Math.max(0, Number.parseInt(sectionParam ?? '0', 10) || 0);
  const targetBlock = Number.parseInt(searchParams.get('block') ?? '0', 10) || 0;

  const [meta, setMeta] = useState<LocalBookMeta | null | undefined>(undefined);
  const [chapter, setChapter] = useState<StoredBookChapter | null>(null);
  const [refs, setRefs] = useState<BookScriptureRef[]>([]);
  const [selectedBlocks, setSelectedBlocks] = useState<number[]>([]);
  const [tocOpen, setTocOpen] = useState(false);
  const [linksOpen, setLinksOpen] = useState(false);
  const [addLinkOpen, setAddLinkOpen] = useState(false);
  const [versePreview, setVersePreview] = useState<{ ref: BookScriptureRef; label: string } | null>(null);

  // Circle overlays & actions
  const circles = useMyCircles();
  const cids = useMemo(() => circles.data.map((c) => c.id), [circles.data]);
  const [layerCid, setLayerCid] = useState<string | null>(null);
  const [layerSheetOpen, setLayerSheetOpen] = useState(false);
  const layerMembers = useMembers(layerCid ?? undefined);
  const circleBookLayers = useCircleBookLayers(layerCid ?? undefined, bookId, Boolean(layerCid));
  const allCircleXrefs = useAllCircleCrossRefs(cids);

  const [circleAction, setCircleAction] = useState<'quote' | 'note' | null>(null);
  const [circleActionCid, setCircleActionCid] = useState('');
  const [circleActionText, setCircleActionText] = useState('');
  const [circleActionBusy, setCircleActionBusy] = useState(false);

  // Synced user collections for books (completely separate from Bible sessions/chapterProgress)
  const hlCol = useCollection('bookHighlights');
  const hlWriter = useWriter('bookHighlights');
  const bmCol = useCollection('bookBookmarks');
  const bmWriter = useWriter('bookBookmarks');
  const progCol = useCollection('bookProgress');
  const progWriter = useWriter('bookProgress');
  const xrefCol = useCollection('crossLinks');
  const xrefWriter = useWriter('crossLinks');

  useEffect(() => {
    let live = true;
    setSelectedBlocks([]);
    Promise.all([getBook(bookId), getBookChapter(bookId, sectionIdx), getSectionRefs(bookId, sectionIdx)])
      .then(([b, ch, r]) => {
        if (!live) return;
        setMeta(b ?? null);
        setChapter(ch ?? null);
        setRefs(r);
      })
      .catch(() => {
        if (live) {
          setMeta(null);
          setChapter(null);
          setRefs([]);
        }
      });
    return () => {
      live = false;
    };
  }, [bookId, sectionIdx]);

  // Scroll to ?block=N if present
  useEffect(() => {
    if (!chapter || targetBlock <= 0) return;
    const el = document.getElementById(`bk-block-${targetBlock}`);
    if (el) el.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }, [chapter, targetBlock]);

  // Persist reading progress (never touches Bible sessions/chapterProgress)
  const existingProg = useMemo(() => progCol.docs.find((d) => d.id === bookId), [progCol.docs, bookId]);
  useEffect(() => {
    if (!user || !meta || !chapter) return;
    const prevRead = new Set(existingProg?.readSections ?? []);
    const hadSection = prevRead.has(sectionIdx);
    prevRead.add(sectionIdx);
    if (existingProg && existingProg.section === sectionIdx && hadSection) return;
    void progWriter
      .put(
        {
          section: sectionIdx,
          block: targetBlock > 0 ? targetBlock : 1,
          scrollOffset: 0,
          readSections: [...prevRead].sort((a, b) => a - b),
        },
        bookId,
      )
      .done.catch(() => undefined);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [user?.uid, meta?.id, chapter?.idx, sectionIdx]);

  const blocks = useMemo(() => (chapter ? parseBlocks(chapter.text) : []), [chapter]);

  const refsByBlock = useMemo(() => {
    const map = new Map<number, BookScriptureRef[]>();
    for (const r of refs) {
      const list = map.get(r.blockIdx) ?? [];
      list.push(r);
      map.set(r.blockIdx, list);
    }
    return map;
  }, [refs]);

  const hlByBlock = useMemo(() => {
    const map = new Map<number, { id: string; color: HighlightColorId }>();
    for (const h of hlCol.docs) {
      if (h.bookId !== bookId || h.section !== sectionIdx) continue;
      for (let b = h.blockStart; b <= h.blockEnd; b++) {
        map.set(b, { id: h.id, color: h.color });
      }
    }
    return map;
  }, [hlCol.docs, bookId, sectionIdx]);

  const bmSet = useMemo(() => {
    const set = new Set<number>();
    for (const bm of bmCol.docs) {
      if (bm.bookId === bookId && bm.section === sectionIdx) set.add(bm.block);
    }
    return set;
  }, [bmCol.docs, bookId, sectionIdx]);

  const circleDotsByBlock = useMemo(() => {
    if (!layerCid) return new Map<number, string[]>();
    const others = circleBookLayers.filter((l) => l.uid !== user?.uid);
    return bookLayerForSection(others, sectionIdx, blocks.length);
  }, [layerCid, circleBookLayers, user?.uid, sectionIdx, blocks.length]);

  const layerMemberOrder = useMemo(() => layerMembers.data.map((m) => m.uid), [layerMembers.data]);

  const sectionPersonalLinks = useMemo(
    () =>
      xrefCol.docs.filter(
        (x) =>
          (x.sourceKind === 'book' && x.sourceBookId === bookId && x.sourceSection === sectionIdx) ||
          (x.targetKind === 'book' && x.targetBookId === bookId && x.targetSection === sectionIdx),
      ),
    [xrefCol.docs, bookId, sectionIdx],
  );

  const sectionCircleLinks = useMemo(
    () =>
      allCircleXrefs.filter(
        (x) =>
          (x.sourceKind === 'book' && x.sourceBookId === bookId && x.sourceSection === sectionIdx) ||
          (x.targetKind === 'book' && x.targetBookId === bookId && x.targetSection === sectionIdx),
      ),
    [allCircleXrefs, bookId, sectionIdx],
  );

  if (meta === undefined) {
    return (
      <div className={s.center}>
        <Spinner />
      </div>
    );
  }
  if (meta === null) {
    return (
      <div className={s.page}>
        <EmptyState
          icon="read"
          title="Book not on this device"
          description="Download it from your cloud library or a circle, or import the file in the Library."
          action={<Button to="/books">Open Library</Button>}
        />
      </div>
    );
  }

  const toggleBlock = (idx: number) => {
    setSelectedBlocks((prev) => (prev.includes(idx) ? prev.filter((x) => x !== idx) : [...prev, idx].sort((a, b) => a - b)));
  };

  const selStart = selectedBlocks.length > 0 ? Math.min(...selectedBlocks) : 0;
  const selEnd = selectedBlocks.length > 0 ? Math.max(...selectedBlocks) : 0;
  const selQuote = selectedBlocks
    .map((idx) => blocks[idx - 1]?.text ?? '')
    .filter(Boolean)
    .join('\n')
    .slice(0, 500);
  const sectionTitle = chapter?.title || meta.toc[sectionIdx]?.title || `Section ${sectionIdx + 1}`;
  const selLabel =
    selStart > 0
      ? `${meta.title} · ${sectionTitle}, ¶${selStart === selEnd ? selStart : `${selStart}-${selEnd}`}`
      : `${meta.title} · ${sectionTitle}`;

  const applyHighlight = async (color: HighlightColorId | null) => {
    if (!user || selStart === 0) return;
    const overlapping = hlCol.docs.filter(
      (h) => h.bookId === bookId && h.section === sectionIdx && h.blockStart <= selEnd && h.blockEnd >= selStart,
    );
    // Writes hit the local cache at once and sync later: never await the server's acknowledgement (hangs offline).
    const fail = (e: unknown) => toast(`Could not save highlight: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    try {
      for (const h of overlapping) hlWriter.remove(h.id).catch(fail);
      if (color) {
        hlWriter.put({ bookId, section: sectionIdx, blockStart: selStart, blockEnd: selEnd, color }).done.catch(fail);
      }
      setSelectedBlocks([]);
    } catch (e) {
      fail(e);
    }
  };

  const toggleBookmark = async () => {
    if (!user || selStart === 0) return;
    const id = `${bookId}:${sectionIdx}:${selStart}`;
    const fail = (e: unknown) => toast(`Could not save bookmark: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    try {
      if (bmSet.has(selStart)) {
        bmWriter.remove(id).catch(fail);
        toast('Bookmark removed');
      } else {
        bmWriter.put({ bookId, section: sectionIdx, block: selStart, label: sectionTitle.slice(0, 120) }, id).done.catch(fail);
        toast('Bookmarked', { kind: 'success' });
      }
      setSelectedBlocks([]);
    } catch (e) {
      fail(e);
    }
  };

  const openPersonalNote = () => {
    const q = new URLSearchParams({
      kind: 'book',
      bookId,
      bookTitle: meta.title,
      bookSection: String(sectionIdx),
      bookStart: String(selStart),
      bookEnd: String(selEnd),
      bookQuote: selQuote,
    });
    navigate(`/notes/new?${q.toString()}`);
  };

  const copySelection = () => {
    const text = `${selQuote}\n— ${selLabel}`;
    void navigator.clipboard?.writeText(text).then(
      () => toast('Copied', { kind: 'success' }),
      () => toast('Could not copy', { kind: 'error' }),
    );
    setSelectedBlocks([]);
  };

  const startCircleAction = (kind: 'quote' | 'note') => {
    setCircleAction(kind);
    setCircleActionCid(circles.data[0]?.id ?? '');
    setCircleActionText(kind === 'note' ? `${meta.title} · ${sectionTitle}` : '');
  };

  const submitCircleAction = async () => {
    if (!user || !circleActionCid || !circleAction) return;
    setCircleActionBusy(true);
    try {
      const me = whoOf(user);
      if (circleAction === 'quote') {
        await shareBookQuote(circleActionCid, me, {
          bookId,
          bookTitle: meta.title,
          section: sectionIdx,
          sectionTitle,
          start: selStart,
          end: selEnd,
          quote: selQuote,
          comment: circleActionText.trim(),
        });
        toast('Shared quote to circle', { kind: 'success' });
        setCircleAction(null);
        setSelectedBlocks([]);
      } else {
        const body = selQuote ? `> ${selQuote.replace(/\n/g, '\n> ')}\n\n` : '';
        const nid = await createNote(circleActionCid, me, {
          title: circleActionText.trim() || `${meta.title} · ${sectionTitle}`,
          kind: 'note',
          body,
          bookRef: {
            bookId,
            bookTitle: meta.title,
            section: sectionIdx,
            sectionTitle,
            start: selStart,
            end: selEnd,
            quote: selQuote,
          },
        });
        setCircleAction(null);
        setSelectedBlocks([]);
        navigate(`/circles/${circleActionCid}/notes/${nid}`);
      }
    } catch (e) {
      toast(`Failed: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setCircleActionBusy(false);
    }
  };

  const hasPrev = sectionIdx > 0;
  const hasNext = sectionIdx + 1 < meta.sectionCount;

  return (
    <div className={s.page}>
      <header className={s.readerHeader}>
        <IconButton icon="arrow-left" label="Back to Library" to="/books" />
        <div className={s.readerTitleWrap}>
          <div className={s.readerBookTitle}>{meta.title}</div>
          <div className={s.readerSecTitle}>
            {sectionTitle} ({sectionIdx + 1}/{meta.sectionCount})
          </div>
        </div>
        <IconButton icon="list" label="Table of contents" onClick={() => setTocOpen(true)} />
        <IconButton icon="link" label="Cross-links" onClick={() => setLinksOpen(true)} />
        {circles.data.length > 0 && (
          <IconButton
            icon="user"
            label="Circle highlights layer"
            onClick={() => setLayerSheetOpen(true)}
          />
        )}
      </header>

      <article className={s.prose} aria-label={sectionTitle}>
        {blocks.map((block, i) => {
          const blockIdx = i + 1;
          const hl = hlByBlock.get(blockIdx);
          const isSelected = selectedBlocks.includes(blockIdx);
          const isBookmarked = bmSet.has(blockIdx);
          const circleUids = circleDotsByBlock.get(blockIdx) ?? [];
          const blockRefs = refsByBlock.get(blockIdx) ?? [];
          const kindClass =
            block.kind === 'heading'
              ? s.blockHeading
              : block.kind === 'subheading'
                ? s.blockSubheading
                : block.kind === 'poetry'
                  ? s.blockPoetry
                  : '';

          return (
            <div
              key={blockIdx}
              id={`bk-block-${blockIdx}`}
              className={`${s.block} ${kindClass} ${isSelected ? s.blockSelected : ''}`}
              style={hl ? { background: `var(--hl-${hl.color})` } : undefined}
              onClick={() => toggleBlock(blockIdx)}
            >
              <span className={s.blockMeta}>
                <span>{blockIdx}</span>
                {isBookmarked && <Icon name="bookmark" size={12} />}
              </span>
              <BlockContent
                block={block}
                refs={blockRefs}
                onPickRef={(ref, label) => setVersePreview({ ref, label })}
              />
              {circleUids.length > 0 && (
                <span className={s.circleDots} aria-label={`Highlighted by ${circleUids.length} circle members`}>
                  {circleUids.map((uid) => (
                    <span
                      key={uid}
                      className={s.circleDot}
                      style={{ background: personColor(uid, layerMemberOrder) }}
                    />
                  ))}
                </span>
              )}
            </div>
          );
        })}
      </article>

      {selectedBlocks.length > 0 && (
        <div className={s.actionBar} role="toolbar" aria-label="Paragraph actions">
          <div className={s.swatches}>
            {HIGHLIGHT_COLORS.map((c) => (
              <button
                key={c}
                type="button"
                aria-label={`Highlight ${c}`}
                className={s.swatch}
                style={{ background: `var(--hl-${c})` }}
                onClick={() => void applyHighlight(c)}
              />
            ))}
            <Button size="sm" variant="ghost" onClick={() => void applyHighlight(null)}>
              Clear
            </Button>
            <span className={s.grow} />
            <IconButton icon="close" label="Clear selection" size="sm" onClick={() => setSelectedBlocks([])} />
          </div>
          <div className={s.actions}>
            <Button size="sm" variant="tonal" icon="bookmark" onClick={() => void toggleBookmark()}>
              {bmSet.has(selStart) ? 'Unbookmark' : 'Bookmark'}
            </Button>
            <Button size="sm" variant="tonal" icon="notes" onClick={openPersonalNote}>
              Note
            </Button>
            <Button size="sm" variant="tonal" icon="link" onClick={() => setAddLinkOpen(true)}>
              Link
            </Button>
            {circles.data.length > 0 && (
              <>
                <Button size="sm" variant="ghost" icon="share" onClick={() => startCircleAction('quote')}>
                  Share quote
                </Button>
                <Button size="sm" variant="ghost" icon="notes" onClick={() => startCircleAction('note')}>
                  Circle note
                </Button>
              </>
            )}
            <Button size="sm" variant="ghost" icon="copy" onClick={copySelection}>
              Copy
            </Button>
          </div>
        </div>
      )}

      <footer className={s.footerNav}>
        <Button
          variant="tonal"
          icon="chevron-left"
          disabled={!hasPrev}
          onClick={() => navigate(`/books/${bookId}/${sectionIdx - 1}`)}
        >
          Previous
        </Button>
        <span className={s.small}>
          {sectionIdx + 1} / {meta.sectionCount}
        </span>
        <Button
          variant="tonal"
          icon="chevron-right"
          disabled={!hasNext}
          onClick={() => navigate(`/books/${bookId}/${sectionIdx + 1}`)}
        >
          Next
        </Button>
      </footer>

      {/* TOC Sheet */}
      <Sheet open={tocOpen} onClose={() => setTocOpen(false)} title="Contents" size="full">
        <div className={s.list}>
          {meta.toc.map((entry) => (
            <button
              key={entry.idx}
              type="button"
              className={`${s.tocItem} ${entry.idx === sectionIdx ? s.tocItemActive : ''}`}
              style={{ paddingInlineStart: `${12 + (entry.level - 1) * 14}px` }}
              onClick={() => {
                setTocOpen(false);
                navigate(`/books/${bookId}/${entry.idx}`);
              }}
            >
              {entry.title}
            </button>
          ))}
        </div>
      </Sheet>

      {/* Cross-links Sheet */}
      <Sheet open={linksOpen} onClose={() => setLinksOpen(false)} title="Cross-links in this section" size="auto">
        <div className={s.form}>
          <div className={s.actions}>
            <Button
              size="sm"
              icon="plus"
              onClick={() => {
                setLinksOpen(false);
                setAddLinkOpen(true);
              }}
            >
              Add cross-link
            </Button>
          </div>

          {sectionPersonalLinks.length > 0 && (
            <section className={s.section}>
              <h3 className={s.sectionTitle}>My links</h3>
              <ul className={s.list}>
                {sectionPersonalLinks.map((x) => {
                  const isSource = x.sourceKind === 'book' && x.sourceBookId === bookId && x.sourceSection === sectionIdx;
                  const targetKind = isSource ? x.targetKind : x.sourceKind;
                  const targetLabel = isSource ? x.targetLabel : x.sourceLabel;
                  const to =
                    targetKind === 'bible'
                      ? readPath(decodeVerseId(isSource ? x.targetStart : x.sourceStart))
                      : `/books/${isSource ? x.targetBookId : x.sourceBookId}/${(isSource ? x.targetSection : x.sourceSection) ?? 0}?block=${isSource ? x.targetStart : x.sourceStart}`;
                  return (
                    <li key={x.id}>
                      <Card variant="surface" className={s.bookHead}>
                        <Link to={to} className={s.grow} style={{ textDecoration: 'none', color: 'inherit' }} onClick={() => setLinksOpen(false)}>
                          <div className={s.bookTitle}>{targetLabel}</div>
                          {x.note && <div className={s.muted}>{x.note}</div>}
                        </Link>
                        <IconButton icon="trash" label="Delete link" size="sm" onClick={() => void xrefWriter.remove(x.id)} />
                      </Card>
                    </li>
                  );
                })}
              </ul>
            </section>
          )}

          {sectionCircleLinks.length > 0 && (
            <section className={s.section}>
              <h3 className={s.sectionTitle}>Circle links</h3>
              <ul className={s.list}>
                {sectionCircleLinks.map((x) => {
                  const isSource = x.sourceKind === 'book' && x.sourceBookId === bookId && x.sourceSection === sectionIdx;
                  const targetKind = isSource ? x.targetKind : x.sourceKind;
                  const targetLabel = isSource ? x.targetLabel : x.sourceLabel;
                  const to =
                    targetKind === 'bible'
                      ? readPath(decodeVerseId(isSource ? x.targetStart : x.sourceStart))
                      : `/books/${isSource ? x.targetBookId : x.sourceBookId}/${(isSource ? x.targetSection : x.sourceSection) ?? 0}?block=${isSource ? x.targetStart : x.sourceStart}`;
                  return (
                    <li key={`${x.circleId}-${x.id}`}>
                      <Card variant="surface" className={s.bookHead}>
                        <Link to={to} className={s.grow} style={{ textDecoration: 'none', color: 'inherit' }} onClick={() => setLinksOpen(false)}>
                          <div className={s.bookTitle}>{targetLabel}</div>
                          <div className={s.small}>{x.authorName}{x.note ? ` · ${x.note}` : ''}</div>
                        </Link>
                        {user?.uid === x.author && (
                          <IconButton
                            icon="trash"
                            label="Delete circle link"
                            size="sm"
                            onClick={() => void deleteCircleCrossRef(x.circleId, x.id)}
                          />
                        )}
                      </Card>
                    </li>
                  );
                })}
              </ul>
            </section>
          )}

          {refs.length > 0 && (
            <section className={s.section}>
              <h3 className={s.sectionTitle}>Scripture references ({refs.length})</h3>
              <ul className={s.list}>
                {refs.slice(0, 40).map((r, idx) => {
                  const d = decodeVerseId(r.verseStart);
                  return (
                    <li key={`${r.blockIdx}-${r.startOff}-${idx}`}>
                      <Card variant="surface" className={s.bookHead}>
                        <Link
                          to={readPath({ book: d.book, chapter: d.chapter, verse: d.verse })}
                          className={s.grow}
                          style={{ textDecoration: 'none', color: 'inherit' }}
                          onClick={() => setLinksOpen(false)}
                        >
                          <div className={s.bookTitle}>{formatVerseId(r.verseStart)}</div>
                          <div className={s.small}>Paragraph {r.blockIdx}</div>
                        </Link>
                      </Card>
                    </li>
                  );
                })}
              </ul>
            </section>
          )}

          {sectionPersonalLinks.length === 0 && sectionCircleLinks.length === 0 && refs.length === 0 && (
            <p className={s.muted}>No cross-links or Scripture references in this section yet.</p>
          )}
        </div>
      </Sheet>

      {/* Circle highlights layer picker */}
      <Sheet open={layerSheetOpen} onClose={() => setLayerSheetOpen(false)} title="Circle book highlights" size="auto">
        <div className={s.form}>
          <button
            type="button"
            className={`${s.tocItem} ${layerCid === null ? s.tocItemActive : ''}`}
            onClick={() => {
              setLayerCid(null);
              setLayerSheetOpen(false);
            }}
          >
            Off
          </button>
          {circles.data.map((c) => (
            <button
              key={c.id}
              type="button"
              className={`${s.tocItem} ${layerCid === c.id ? s.tocItemActive : ''}`}
              onClick={() => {
                setLayerCid(c.id);
                setLayerSheetOpen(false);
              }}
            >
              {c.name}
            </button>
          ))}
        </div>
      </Sheet>

      {/* Circle quote / shared note dialog */}
      <Sheet
        open={circleAction !== null}
        onClose={() => setCircleAction(null)}
        title={circleAction === 'quote' ? 'Share quote to circle' : 'Create shared circle note'}
        size="auto"
      >
        <form
          className={s.form}
          onSubmit={(e) => {
            e.preventDefault();
            void submitCircleAction();
          }}
        >
          <label className={s.field}>
            Circle
            <select value={circleActionCid} onChange={(e) => setCircleActionCid(e.target.value)}>
              {circles.data.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </select>
          </label>
          <label className={s.field}>
            {circleAction === 'quote' ? 'Comment (optional)' : 'Note title'}
            <input
              value={circleActionText}
              maxLength={circleAction === 'quote' ? 500 : 200}
              onChange={(e) => setCircleActionText(e.target.value)}
              placeholder={circleAction === 'quote' ? 'Add a thought…' : 'Shared note title'}
            />
          </label>
          <div className={s.actions}>
            <Button type="submit" loading={circleActionBusy}>
              {circleAction === 'quote' ? 'Share' : 'Create note'}
            </Button>
            <Button type="button" variant="ghost" onClick={() => setCircleAction(null)}>
              Cancel
            </Button>
          </div>
        </form>
      </Sheet>

      <CrossLinkModal
        open={addLinkOpen}
        onClose={() => {
          setAddLinkOpen(false);
          setSelectedBlocks([]);
        }}
        source={{
          kind: 'book',
          bookId,
          section: sectionIdx,
          start: selStart > 0 ? selStart : 1,
          end: selEnd > 0 ? selEnd : 1,
          label: selLabel,
        }}
      />

      <VersePreviewSheet refHit={versePreview} onClose={() => setVersePreview(null)} />
    </div>
  );
}
