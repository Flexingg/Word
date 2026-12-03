import { memo, useMemo } from 'react';
import { Link } from 'react-router';
import { Card } from '../../ui';
import { readPath } from '../../lib/bible';
import type { BookCoverage, Coverage } from '../../lib/habit/types';
import { chapterCellLabel, coverageSections, coveredCount } from '../../lib/progress/coverage';
import s from './progress.module.css';

const BookBlock = memo(function BookBlock({ cov }: { cov: BookCoverage }) {
  const { book, totals, cells } = cov;
  return (
    <div className={s.book} data-testid={`book-${book.id}`}>
      <h4 className={s.bookHead}>
        <span>{book.name}</span>
        <span className={s.bookCount} data-testid={`book-${book.id}-count`}>
          {coveredCount(totals)}/{totals.chapters}
        </span>
      </h4>
      <div className={s.cells}>
        {cells.map((state, i) => (
          <Link
            key={i}
            to={readPath({ book: book.id, chapter: i + 1 })}
            className={s.cov}
            data-state={state}
            data-testid={`cov-${book.id}-${i + 1}`}
            aria-label={chapterCellLabel(book.name, i + 1, state)}
          >
            <span aria-hidden="true" className={s.covNum}>{i + 1}</span>
          </Link>
        ))}
      </div>
    </div>
  );
});

export function CoverageMap({ coverage }: { coverage: Coverage }) {
  const sections = useMemo(() => coverageSections(coverage), [coverage]);
  return (
    <section className={s.section} aria-labelledby="cov-h">
      <h2 id="cov-h" className={s.h}>Bible coverage</h2>
      <Card variant="surface">
        <div className={s.legend} data-testid="cov-legend">
          {(['none', 'read', 'listened', 'both'] as const).map((st) => (
            <span key={st} className={s.legendItem}>
              <span className={s.covKey} data-state={st} aria-hidden="true" />
              {st === 'none' ? 'Not yet' : st === 'both' ? 'Both' : st === 'read' ? 'Read' : 'Listened'}
            </span>
          ))}
        </div>
        {sections.map((sec) => (
          <div key={sec.id} className={s.testament} data-testid={`testament-${sec.id}`}>
            <h3 className={s.testamentHead}>
              <span>{sec.label}</span>
              <span className={s.bookCount}>
                {coveredCount(sec.totals)}/{sec.totals.chapters} chapters
              </span>
            </h3>
            {sec.books.map((b) => (
              <BookBlock key={b.book.id} cov={b} />
            ))}
          </div>
        ))}
      </Card>
    </section>
  );
}
