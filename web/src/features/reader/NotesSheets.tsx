import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router';
import { useCollection } from '../../data';
import { books } from '../../lib/bible';
import { bookEntries, PassageIndex, type PassageNote } from '../../lib/reader/passageNotes';
import { closeSheet } from '../../lib/stores';
import { Button, Segmented } from '../../ui';
import s from './sheets.module.css';

export const NOTES_SHEET_ID = 'reader-notes';
export const MORE_SHEET_ID = 'reader-more';

/** The passage index of the signed-in user's notes (live). */
export function usePassageIndex(): PassageIndex {
  const { docs } = useCollection('notes');
  return useMemo(
    () => PassageIndex.build(docs.map((d) => ({ id: d.id, kind: d.kind, title: d.title, bodyMd: d.bodyMd, anchorStart: d.anchorStart, anchorEnd: d.anchorEnd, updated: d.updated.getTime() }))),
    [docs],
  );
}

/** Notes attached to this very chapter (chapter notes), not mentions or verse notes. */
export const chapterNoteCount = (index: PassageIndex, book: number, chapter: number) => index.notesIn(book, chapter).filter((n) => n.anchored && n.kind === 'chapter').length;

/** "Attached" for a note on this passage, otherwise how the note is filed (Android `kindLabel`). */
export function kindLabel(n: PassageNote): string {
  if (n.anchored) return 'Attached';
  if (n.kind === 'day') return 'Daily note';
  if (n.kind === 'plan') return 'Plan note';
  return 'Mentions';
}

function NoteRow({ note, reach, onOpen }: { note: PassageNote; reach?: string; onOpen: (id: string) => void }) {
  return (
    <li>
      <button type="button" className={s.note} onClick={() => onOpen(note.id)}>
        <span className={s.noteHead}>
          <span className={s.noteTitle}>{note.title || note.snippet || 'Untitled note'}</span>
          <span className={s.noteKind}>{kindLabel(note)}</span>
        </span>
        {note.title && note.snippet && <span className={s.noteSnippet}>{note.snippet}</span>}
        {reach && <span className={s.noteReach}>{reach}</span>}
      </button>
    </li>
  );
}

type Tab = 'chapter' | 'book';

/**
 * The notes that reach the book being read (Android `BookNotesSheet`): a tab for the current chapter and one for the whole
 * book. A note counts when it is attached to a passage here (a verse, a chapter, a run such as Genesis 1-9) or mentions one
 * in its text.
 */
export function NotesSheet({ book, chapter, initialTab, onNewChapterNote }: { book: number; chapter: number; initialTab: Tab; onNewChapterNote: () => void }) {
  const navigate = useNavigate();
  const index = usePassageIndex();
  const [tab, setTab] = useState<Tab>(initialTab);
  const name = books.name(book);
  const inChapter = index.notesIn(book, chapter);
  const inBook = useMemo(() => bookEntries(index, book), [index, book]);
  const open = (id: string) => {
    closeSheet(NOTES_SHEET_ID);
    navigate(`/notes/${id}`);
  };
  const empty = (text: string) => (
    <div className={s.empty}>
      <p>{text}</p>
      <Button variant="tonal" icon="plus" onClick={onNewChapterNote}>
        Add a chapter note
      </Button>
    </div>
  );
  return (
    <div className={s.wrap} data-testid="reader-notes-sheet">
      <Segmented
        label="Notes scope"
        fullWidth
        value={tab}
        onChange={setTab}
        options={[
          { value: 'chapter', label: `This chapter (${inChapter.length})` },
          { value: 'book', label: `Whole book (${inBook.length})` },
        ]}
      />
      {tab === 'chapter' ? (
        inChapter.length === 0 ? (
          empty(`No notes on ${name} ${chapter} yet.`)
        ) : (
          <ul className={s.list} aria-label={`Notes on ${name} ${chapter}`}>
            {inChapter.map((n) => (
              <NoteRow key={n.id} note={n} onOpen={open} />
            ))}
          </ul>
        )
      ) : inBook.length === 0 ? (
        empty(`No notes in ${name} yet.`)
      ) : (
        <ul className={s.list} aria-label={`Notes in ${name}`}>
          {inBook.map((e) => (
            <NoteRow key={e.note.id} note={e.note} reach={e.reach} onOpen={open} />
          ))}
        </ul>
      )}
    </div>
  );
}

interface MoreProps {
  book: number;
  chapter: number;
  onAddChapterNote: () => void;
  onChapterNotes: () => void;
  onBookNotes: () => void;
}

/** The reader's "More" menu (Android overflow): add / open chapter notes and the notes of this book. */
export function MoreSheet({ book, chapter, onAddChapterNote, onChapterNotes, onBookNotes }: MoreProps) {
  const index = usePassageIndex();
  const chapterNotes = chapterNoteCount(index, book, chapter);
  const bookNotes = index.countIn(book);
  const row = (label: string, onClick: () => void) => (
    <button type="button" className={s.menuRow} onClick={() => { closeSheet(MORE_SHEET_ID); onClick(); }}>
      {label}
    </button>
  );
  return (
    <div className={s.menu}>
      {row('Add chapter note', onAddChapterNote)}
      {chapterNotes > 0 && row(`Chapter notes (${chapterNotes})`, onChapterNotes)}
      {row(bookNotes > 0 ? `Notes in this book (${bookNotes})` : 'Notes in this book', onBookNotes)}
    </div>
  );
}
