import { memo, useMemo } from 'react';
import { books } from '../../lib/bible';
import type { ChapterContent } from '../../lib/content';
import { buildBlocks, groupByVerse, type Block, type Line, type Run } from '../../lib/reader/blocks';
import type { HighlightColorId } from '../../data';
import { HEADER_SLOT, placeMargin, type MarginNote } from '../../lib/reader/margin';
import { MarginRow, type MarginActions } from './MarginNotes';
import s from './reader.module.css';

/** Per-chapter annotation state handed to a chapter view (built by the screen; compared by value). */
export interface ChapterMarks {
  highlights: ReadonlyMap<number, HighlightColorId>;
  bookmarks: ReadonlySet<number>;
  /** verse id -> id of a note covering it */
  notes: ReadonlyMap<number, string>;
  selected: ReadonlySet<number>;
  playing: number | null;
  flash: number | null;
  /** verse id -> "color|name,color|name": circle members who highlighted it (S5 layer); optional. */
  layer?: ReadonlyMap<number, string>;
}

export const EMPTY_MARKS: ChapterMarks = {
  highlights: new Map(),
  bookmarks: new Set(),
  notes: new Map(),
  selected: new Set(),
  playing: null,
  flash: null,
};

const EMPTY_LAYER: ReadonlyMap<number, string> = new Map();
const setEq = (a: ReadonlySet<number>, b: ReadonlySet<number>) => a === b || (a.size === b.size && [...a].every((x) => b.has(x)));
const mapEq = <V,>(a: ReadonlyMap<number, V>, b: ReadonlyMap<number, V>) => a === b || (a.size === b.size && [...a].every(([k, v]) => b.get(k) === v));

export function marksEqual(a: ChapterMarks, b: ChapterMarks): boolean {
  return a === b || (a.playing === b.playing && a.flash === b.flash && setEq(a.selected, b.selected) && setEq(a.bookmarks, b.bookmarks) && mapEq(a.highlights, b.highlights) && mapEq(a.notes, b.notes) && mapEq(a.layer ?? EMPTY_LAYER, b.layer ?? EMPTY_LAYER));
}

/** Margin notes for a chapter view: the notes to place, what a card can do, and the "+ note" action for a selection. */
export interface MarginProps {
  /** Stable while the notes are unchanged (the view is memoised on it). */
  notes: readonly MarginNote[];
  actions: MarginActions;
  /** Creates a verse note from the current selection. */
  addNote: () => void;
}

interface Props {
  data: ChapterContent;
  marks: ChapterMarks;
  paragraphs: boolean;
  showNumbers: boolean;
  showHeadings: boolean;
  strongsTap: boolean;
  /** The chapter the header shows (carries the `chapter-text` test id). */
  current?: boolean;
  /** Set when margin notes are on: every block gets a margin slot (beside it when wide, under it when narrow). */
  margin?: MarginProps | undefined;
}

const blockHasVerse = (b: Block, verse: number): boolean => b.kind === 'para' && b.lines.some((l) => l.runs.some((r) => r.verse === verse));

function Words({ run, strongsTap }: { run: Extract<Run, { kind: 'words' }>; strongsTap: boolean }) {
  const tagged = strongsTap && run.strongs !== undefined;
  if (!tagged && !run.supplied) return <>{run.text}</>;
  const attrs = tagged ? { 'data-s': run.strongs, className: s.word } : {};
  return run.supplied ? <i {...attrs}>{run.text}</i> : <span {...attrs}>{run.text}</span>;
}

function LineView({ line, marks, showNumbers, strongsTap, poetry }: { line: Line; marks: ChapterMarks; showNumbers: boolean; strongsTap: boolean; poetry: boolean }) {
  const groups = groupByVerse(line.runs);
  const body = groups.map((g, gi) => {
    const hl = marks.highlights.get(g.verse);
    const cls = [
      s.verse,
      hl ? s[`hl_${hl}`] : '',
      marks.selected.has(g.verse) ? s.selected : '',
      marks.playing === g.verse ? s.playing : '',
      marks.flash === g.verse ? s.flash : '',
    ]
      .filter(Boolean)
      .join(' ');
    const noteId = marks.notes.get(g.verse);
    return (
      <span
        key={gi}
        className={cls}
        data-v={g.verse}
        data-hl={hl}
        data-selected={marks.selected.has(g.verse) ? 'true' : undefined}
        data-playing={marks.playing === g.verse ? 'true' : undefined}
      >
        {g.runs.map((r, i) => {
          if (r.kind === 'num') {
            const v = r.v;
            return (
              <span key={i} className={s.numWrap}>
                {marks.layer?.get(r.verse) && (
                  <span className={s.layerDots} data-testid="layer-dots">
                    {marks.layer.get(r.verse)!.split(',').map((x, k) => {
                      const [color = '', name = ''] = x.split('|');
                      return <i key={k} className={s.layerDot} style={{ background: color }} title={`${name} highlighted this`} />;
                    })}
                  </span>
                )}
                {noteId !== undefined && (
                  <span role="button" tabIndex={0} className={s.noteDot} data-note={noteId} aria-label={`Open note on verse ${v}`} />
                )}
                <sup
                  role="button"
                  tabIndex={0}
                  className={[s.num, showNumbers ? '' : s.numHidden, marks.bookmarks.has(r.verse) ? s.bookmarked : ''].filter(Boolean).join(' ')}
                  data-vn={r.verse}
                  aria-label={`Select verse ${v}`}
                >
                  {showNumbers ? v : ''}
                </sup>
              </span>
            );
          }
          if (r.kind === 'note') {
            return (
              <sup key={i} role="button" tabIndex={0} className={s.fn} data-fn={r.marker} data-note-text={r.note} aria-label={`Footnote ${r.marker}`}>
                {r.marker}
              </sup>
            );
          }
          return <Words key={i} run={r} strongsTap={strongsTap} />;
        })}
        {gi < groups.length - 1 ? ' ' : ''}
      </span>
    );
  });
  if (!poetry) return <>{body}</>;
  return (
    <div className={s.line} style={{ ['--indent' as string]: Math.max(0, line.level - 1) }}>
      {body}
    </div>
  );
}

function BlockView({ block, marks, showNumbers, showHeadings, strongsTap }: { block: Block } & Omit<Props, 'data' | 'paragraphs' | 'current'>) {
  if (block.kind === 'heading') {
    if (!showHeadings) return null;
    return (
      <h3 className={`${s.heading} ${s[`h${Math.min(4, Math.max(1, block.level))}`] ?? ''}`} data-heading={block.verse}>
        {block.text}
      </h3>
    );
  }
  return block.poetry ? (
    <div className={`${s.poetry} ${block.blankBefore ? s.stanza : ''}`}>
      {block.lines.map((l, i) => (
        <LineView key={i} line={l} marks={marks} showNumbers={showNumbers} strongsTap={strongsTap} poetry />
      ))}
    </div>
  ) : (
    <p className={s.prose}>
      {block.lines.map((l, i) => (
        <LineView key={i} line={l} marks={marks} showNumbers={showNumbers} strongsTap={strongsTap} poetry={false} />
      ))}
    </p>
  );
}

/** One chapter: title, headings, prose/poetry. Event handling is delegated to the screen through data-* attributes. */
export const ChapterView = memo(function ChapterView({ data, marks, paragraphs, showNumbers, showHeadings, strongsTap, current, margin }: Props) {
  const blocks = useMemo(() => buildBlocks(data, { paragraphs }), [data, paragraphs]);
  const placed = useMemo(() => (margin ? placeMargin({ book: data.book, chapter: data.chapter }, blocks, margin.notes) : undefined), [margin, blocks, data.book, data.chapter]);
  const book = books.get(data.book);
  const selStart = margin && marks.selected.size ? Math.min(...marks.selected) : undefined;
  const head = (
    <header className={s.chapterHead}>
      {data.chapter === 1 && <p className={s.bookTitle}>{book?.name}</p>}
      <h2 className={s.chapterTitle}>{data.chapter === 1 ? 'Chapter 1' : `${book?.name} ${data.chapter}`}</h2>
    </header>
  );
  return (
    <section className={s.chapter} data-chapter={`${data.book}:${data.chapter}`} aria-label={`${book?.name ?? ''} ${data.chapter}`}>
      {margin ? (
        <MarginRow cards={placed?.get(HEADER_SLOT)} actions={margin.actions}>
          {head}
        </MarginRow>
      ) : (
        head
      )}
      <div className={`scripture ${s.text} ${paragraphs ? '' : s.verseLines}`} data-testid={current ? 'chapter-text' : undefined}>
        {blocks.map((b) => {
          const view = <BlockView key={b.key} block={b} marks={marks} showNumbers={showNumbers} showHeadings={showHeadings} strongsTap={strongsTap} />;
          if (!margin) return view;
          if (b.kind === 'heading' && !showHeadings) return null;
          return (
            <MarginRow key={b.key} cards={placed?.get(b.key)} actions={margin.actions} addNote={selStart !== undefined && blockHasVerse(b, selStart) ? margin.addNote : undefined}>
              {view}
            </MarginRow>
          );
        })}
      </div>
    </section>
  );
}, (a, b) => a.data === b.data && a.paragraphs === b.paragraphs && a.showNumbers === b.showNumbers && a.showHeadings === b.showHeadings && a.strongsTap === b.strongsTap && a.current === b.current && a.margin === b.margin && marksEqual(a.marks, b.marks));
