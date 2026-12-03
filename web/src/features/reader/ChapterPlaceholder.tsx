import { useEffect, useState } from 'react';
import { Navigate, useParams } from 'react-router';
import { books, readPath, resolveBookParam } from '../../lib/bible';
import { getChapter, plainText, type ChapterContent } from '../../lib/content';
import { player, setPosition } from '../../lib/stores';
import { Button, Card, EmptyState, IconButton, PageHeader, Spinner } from '../../ui';
import s from './reader.module.css';

/**
 * Placeholder reader: proves the content API, the position store and the player store end to end.
 * The reader feature replaces this file (and may add others in this folder).
 */
export default function ChapterPlaceholder() {
  const params = useParams();
  const book = resolveBookParam(params.book);
  const chapter = Number(params.chapter);
  const valid = book !== undefined && Number.isInteger(chapter) && chapter >= 1 && chapter <= book.chapters;
  const [data, setData] = useState<ChapterContent | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (!valid) return;
    setData(null);
    setFailed(false);
    setPosition({ book: book.id, chapter });
    let live = true;
    getChapter(book.id, chapter).then(
      (c) => live && setData(c),
      () => live && setFailed(true),
    );
    return () => {
      live = false;
    };
  }, [valid, book?.id, chapter]);

  if (!valid) return <Navigate to={readPath({ book: 1, chapter: 1 })} replace />;
  const prev = books.prevChapter(book.id, chapter);
  const next = books.nextChapter(book.id, chapter);

  return (
    <>
      <PageHeader
        title={`${book.name} ${chapter}`}
        subtitle="Reader preview"
        actions={
          <>
            <IconButton icon="listen" label="Listen to this chapter" onClick={() => player.play({ book: book.id, chapter })} />
            {prev && <IconButton icon="chevron-left" label="Previous chapter" to={readPath(prev)} />}
            {next && <IconButton icon="chevron-right" label="Next chapter" to={readPath(next)} />}
          </>
        }
      />
      {failed ? (
        <EmptyState icon="info" title="Could not load this chapter" description="Check your connection and try again." action={<Button variant="tonal" onClick={() => location.reload()}>Reload</Button>} />
      ) : !data ? (
        <div className={s.center}>
          <Spinner size={32} />
        </div>
      ) : (
        <Card variant="surface" padding="lg">
          <div className={`scripture ${s.text}`} data-testid="chapter-text">
            {data.verses.map((v) => (
              <div key={v.id}>
                {data.headings
                  .filter((h) => h.v === v.v && h.l <= 3)
                  .map((h) => (
                    <h2 key={h.t} className={s.heading}>
                      {h.t}
                    </h2>
                  ))}
                <p className={s.verse}>
                  <sup className={s.num}>{v.v}</sup> {plainText(v.t)}
                </p>
              </div>
            ))}
          </div>
        </Card>
      )}
    </>
  );
}
