import { memo, useMemo } from 'react';
import { books } from '../../lib/bible';
import type { ChapterContent } from '../../lib/content';
import { buildBlocks, groupByVerse, type Block, type Line, type Run } from '../../lib/reader/blocks';
import type { HighlightColorId } from '../../data';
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

interface Props {
  data: ChapterContent;
  marks: ChapterMarks;
  paragraphs: boolean;
  showNumbers: boolean;
  showHeadings: boolean;
  strongsTap: boolean;
  /** The chapter the header shows (carries the `chapter-text` test id). */
  current?: boolean;
}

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
export const ChapterView = memo(function ChapterView({ data, marks, paragraphs, showNumbers, showHeadings, strongsTap, current }: Props) {
  const blocks = useMemo(() => buildBlocks(data, { paragraphs }), [data, paragraphs]);
  const book = books.get(data.book);
  return (
    <section className={s.chapter} data-chapter={`${data.book}:${data.chapter}`} aria-label={`${book?.name ?? ''} ${data.chapter}`}>
      <header className={s.chapterHead}>
        {data.chapter === 1 && <p className={s.bookTitle}>{book?.name}</p>}
        <h2 className={s.chapterTitle}>{data.chapter === 1 ? 'Chapter 1' : `${book?.name} ${data.chapter}`}</h2>
      </header>
      <div className={`scripture ${s.text} ${paragraphs ? '' : s.verseLines}`} data-testid={current ? 'chapter-text' : undefined}>
        {blocks.map((b) => (
          <BlockView key={b.key} block={b} marks={marks} showNumbers={showNumbers} showHeadings={showHeadings} strongsTap={strongsTap} />
        ))}
      </div>
    </section>
  );
}, (a, b) => a.data === b.data && a.paragraphs === b.paragraphs && a.showNumbers === b.showNumbers && a.showHeadings === b.showHeadings && a.strongsTap === b.strongsTap && a.current === b.current && marksEqual(a.marks, b.marks));
