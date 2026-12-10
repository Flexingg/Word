import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { books, formatPassage } from '../../lib/bible';
import { getChapter, plainText } from '../../lib/content';
import { commentaryFor, commentaryForChapter, compare, type ModuleHit } from '../../lib/modules/query';
import { refreshModules, useLibrary } from '../../lib/modules/client';
import type { ModuleEntry } from '../../lib/modules/types';
import { closeSheet, openSheet } from '../../lib/stores';
import { Spinner, Tabs } from '../../ui';
import { ModuleText } from './ModuleText';
import s from './library.module.css';

/**
 * The reader's "Commentary" and "Compare translations" sheets (Android `LibrarySheets.kt`): every installed
 * commentary's entries for the verse, or for the chapter when no verse is selected, and the verse in the app's own
 * text (BSB) and in every installed translation. Modules live on this device.
 */
export const LIBRARY_SHEET_ID = 'library-modules';

type Tab = 'commentary' | 'compare';

/** Opens the sheet for a chapter (`verse` undefined) or one verse. `tab` picks what shows first. */
export function openLibrarySheet(target: { book: number; chapter: number; verse?: number; tab?: Tab }): void {
  openSheet({
    id: LIBRARY_SHEET_ID,
    title: formatPassage(books.name(target.book), target.chapter, target.verse),
    size: 'auto',
    content: <LibrarySheet {...target} />,
  });
}

function rangeLabel(e: ModuleEntry): string {
  const book = Math.floor(e.start / 1_000_000);
  const chapter = Math.floor(e.start / 1_000) % 1_000;
  const verse = e.start % 1_000;
  const endChapter = Math.floor(e.end / 1_000) % 1_000;
  const endVerse = e.end % 1_000;
  const name = books.get(book) ? books.name(book) : `Book ${book}`;
  if (chapter === 0) return name;
  if (verse === 0 && endVerse >= 999) return `${name} ${chapter}`;
  if (verse === 0) return `${name} ${chapter} (introduction)`;
  if (endChapter === chapter) return formatPassage(name, chapter, verse, endVerse);
  return `${name} ${chapter}:${verse}–${endChapter}:${endVerse}`;
}

export function LibrarySheet({ book, chapter, verse, tab = 'commentary' }: { book: number; chapter: number; verse?: number; tab?: Tab }) {
  const [current, setCurrent] = useState<Tab>(tab);
  return (
    <div className={s.sheetBody}>
      <Tabs
        label="Library"
        value={current}
        onChange={setCurrent}
        tabs={[
          { value: 'commentary', label: 'Commentary' },
          { value: 'compare', label: 'Compare translations' },
        ]}
      />
      <div role="tabpanel" aria-label={current === 'commentary' ? 'Commentary' : 'Compare translations'}>
        {current === 'commentary' ? <CommentaryPanel book={book} chapter={chapter} verse={verse} /> : <ComparePanel book={book} chapter={chapter} verse={verse} />}
      </div>
    </div>
  );
}

function NoModules({ what }: { what: string }) {
  return (
    <p className={s.muted}>
      {what} Add one in the{' '}
      <Link to="/library" onClick={() => closeSheet(LIBRARY_SHEET_ID)}>
        Library
      </Link>
      .
    </p>
  );
}

function CommentaryPanel({ book, chapter, verse }: { book: number; chapter: number; verse?: number }) {
  const { modules, loaded } = useLibrary();
  const [hits, setHits] = useState<ModuleHit[] | null>(null);
  useEffect(() => {
    let live = true;
    setHits(null);
    void refreshModules()
      .then(() => (verse === undefined ? commentaryForChapter(book, chapter) : commentaryFor(book * 1_000_000 + chapter * 1_000 + verse)))
      .then((h) => live && setHits(h))
      .catch(() => live && setHits([]));
    return () => {
      live = false;
    };
  }, [book, chapter, verse]);

  const name = books.name(book);
  const title = verse === undefined ? `Commentary on ${formatPassage(name, chapter)}` : `Commentaries on ${formatPassage(name, chapter, verse)}`;
  const hasCommentaries = modules.some((m) => m.type === 'COMMENTARY');
  return (
    <div className={s.stack}>
      <h3 className={s.sheetTitle}>{title}</h3>
      {hits === null || !loaded ? (
        <div className={s.center}>
          <Spinner />
        </div>
      ) : hits.length === 0 ? (
        hasCommentaries ? (
          <p className={s.muted}>The installed commentaries have nothing on this passage.</p>
        ) : (
          <NoModules what="No commentaries installed." />
        )
      ) : (
        hits.map((h, i) => (
          <div key={`${h.module.id}:${h.entry.start}:${h.entry.end}:${i}`} className={s.hit}>
            <h4 className={s.hitName}>{h.module.name}</h4>
            <p className={s.hitRange}>{rangeLabel(h.entry)}</p>
            <ModuleText raw={h.entry.text} />
          </div>
        ))
      )}
    </div>
  );
}

function ComparePanel({ book, chapter, verse }: { book: number; chapter: number; verse?: number }) {
  const [rows, setRows] = useState<{ label: string; text: string; raw: boolean }[] | null>(null);
  useEffect(() => {
    let live = true;
    setRows(null);
    if (verse === undefined) return;
    void (async () => {
      await refreshModules();
      const out: { label: string; text: string; raw: boolean }[] = [];
      try {
        const ch = await getChapter(book, chapter);
        const own = ch.verses.find((x) => x.v === verse);
        if (own) out.push({ label: 'BSB', text: plainText(own.t), raw: false });
      } catch {
        /* offline and not cached: the installed translations still show */
      }
      for (const r of await compare(book * 1_000_000 + chapter * 1_000 + verse)) out.push({ label: r.module.name, text: r.text, raw: true });
      if (live) setRows(out);
    })().catch(() => live && setRows([]));
    return () => {
      live = false;
    };
  }, [book, chapter, verse]);

  if (verse === undefined) return <p className={s.muted}>Select a verse in the reader, then open this again to compare translations.</p>;
  return (
    <div className={s.stack}>
      <h3 className={s.sheetTitle}>{formatPassage(books.name(book), chapter, verse)}</h3>
      {rows === null ? (
        <div className={s.center}>
          <Spinner />
        </div>
      ) : (
        <>
          {rows.map((r) => (
            <div key={r.label} className={s.hit}>
              <h4 className={s.hitName}>{r.label}</h4>
              {r.raw ? <ModuleText raw={r.text} scripture /> : <p className={`scripture ${s.mPara}`}>{r.text}</p>}
            </div>
          ))}
          {rows.length <= 1 && <NoModules what="No other translations installed." />}
        </>
      )}
    </div>
  );
}
