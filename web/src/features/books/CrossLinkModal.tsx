import { useState } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { useWriter } from '../../data';
import { formatReference, parseReference, refRange } from '../../lib/bible';
import { useLocalBooks } from '../../lib/books/store';
import { toast } from '../../lib/stores';
import { Button, Segmented, Sheet } from '../../ui';
import { whoOf } from '../circles/api';
import { addCircleCrossRef } from '../circles/api2';
import { useMyCircles } from '../circles/hooks';
import s from './books.module.css';

export interface CrossLinkSource {
  kind: 'bible' | 'book';
  bookId?: string;
  section?: number;
  start: number;
  end: number;
  label: string;
}

export function CrossLinkModal({
  open,
  onClose,
  source,
}: {
  open: boolean;
  onClose: () => void;
  source: CrossLinkSource;
}) {
  const { user } = useAuth();
  const writer = useWriter('crossLinks');
  const { books } = useLocalBooks();
  const circles = useMyCircles();

  const [targetKind, setTargetKind] = useState<'bible' | 'book'>(source.kind === 'book' ? 'bible' : 'book');
  const [verseInput, setVerseInput] = useState('');
  const [targetBookId, setTargetBookId] = useState(books[0]?.id ?? '');
  const [targetSection, setTargetSection] = useState(0);
  const [targetBlock, setTargetBlock] = useState(1);
  const [note, setNote] = useState('');
  const [scope, setScope] = useState<string>('personal');
  const [err, setErr] = useState('');
  const [busy, setBusy] = useState(false);

  const chosenBook = books.find((b) => b.id === targetBookId) ?? books[0];

  const submit = async () => {
    setErr('');
    let targetStart = 0;
    let targetEnd = 0;
    let tBookId: string | undefined;
    let tSection: number | undefined;
    let targetLabel = '';

    if (targetKind === 'bible') {
      const parsed = parseReference(verseInput);
      if (!parsed) {
        setErr('Enter a valid Bible reference (e.g. John 3:16 or Rom 8:28-30).');
        return;
      }
      const r = refRange(parsed);
      targetStart = r.start;
      targetEnd = r.end;
      targetLabel = formatReference(parsed);
    } else {
      if (!chosenBook) {
        setErr('Import a book first to link to a book passage.');
        return;
      }
      tBookId = chosenBook.id;
      tSection = Math.max(0, Math.min(targetSection, Math.max(0, chosenBook.sectionCount - 1)));
      const blk = Math.max(1, targetBlock);
      targetStart = blk;
      targetEnd = blk;
      const secTitle = chosenBook.toc[tSection]?.title || `§${tSection + 1}`;
      targetLabel = `${chosenBook.title} · ${secTitle}, ¶${blk}`;
    }

    setBusy(true);
    try {
      if (scope === 'personal') {
        writer.put({
          sourceKind: source.kind,
          ...(source.kind === 'book' && source.bookId ? { sourceBookId: source.bookId } : {}),
          ...(source.kind === 'book' ? { sourceSection: source.section ?? 0 } : {}),
          sourceStart: source.start,
          sourceEnd: source.end,
          targetKind,
          ...(targetKind === 'book' && tBookId ? { targetBookId: tBookId } : {}),
          ...(targetKind === 'book' ? { targetSection: tSection ?? 0 } : {}),
          targetStart,
          targetEnd,
          sourceLabel: source.label.slice(0, 200),
          targetLabel: targetLabel.slice(0, 200),
          note: note.trim().slice(0, 500),
        }).done.catch((e: unknown) => toast(`Could not save cross-link: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' }));
        toast('Cross-link saved', { kind: 'success' });
      } else {
        if (!user) throw new Error('Sign in to share with a circle');
        if (typeof navigator !== 'undefined' && !navigator.onLine) throw new Error('You are offline. Sharing with a circle needs a connection.');
        await addCircleCrossRef(scope, whoOf(user), {
          sourceKind: source.kind,
          sourceBookId: source.kind === 'book' ? (source.bookId ?? null) : null,
          sourceSection: source.kind === 'book' ? (source.section ?? 0) : null,
          sourceStart: source.start,
          sourceEnd: source.end,
          targetKind,
          targetBookId: targetKind === 'book' ? (tBookId ?? null) : null,
          targetSection: targetKind === 'book' ? (tSection ?? 0) : null,
          targetStart,
          targetEnd,
          sourceLabel: source.label,
          targetLabel,
          note: note.trim(),
        });
        toast('Circle cross-link shared', { kind: 'success' });
      }
      onClose();
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Sheet open={open} onClose={onClose} title={`Add cross-link · ${source.label}`} size="auto">
      <form
        className={s.form}
        onSubmit={(e) => {
          e.preventDefault();
          void submit();
        }}
      >
        <Segmented
          label="Link target type"
          size="sm"
          value={targetKind}
          onChange={setTargetKind}
          options={[
            { value: 'bible', label: 'Bible verse' },
            { value: 'book', label: 'Book passage' },
          ]}
        />

        {targetKind === 'bible' ? (
          <label className={s.field}>
            Bible reference
            <input
              value={verseInput}
              onChange={(e) => setVerseInput(e.target.value)}
              placeholder="e.g. John 3:16 or Rom 8:28-30"
              autoFocus
            />
          </label>
        ) : books.length === 0 ? (
          <p className={s.muted}>No books imported yet. Import a book in the Library first.</p>
        ) : (
          <>
            <label className={s.field}>
              Book
              <select
                value={chosenBook?.id ?? ''}
                onChange={(e) => {
                  setTargetBookId(e.target.value);
                  setTargetSection(0);
                }}
              >
                {books.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.title}
                  </option>
                ))}
              </select>
            </label>
            {chosenBook && (
              <label className={s.field}>
                Section / Chapter
                <select value={targetSection} onChange={(e) => setTargetSection(Number(e.target.value))}>
                  {chosenBook.toc.map((t) => (
                    <option key={t.idx} value={t.idx}>
                      {t.idx + 1}. {t.title}
                    </option>
                  ))}
                </select>
              </label>
            )}
            <label className={s.field}>
              Paragraph #
              <input
                type="number"
                min={1}
                value={targetBlock}
                onChange={(e) => setTargetBlock(Math.max(1, Number(e.target.value) || 1))}
              />
            </label>
          </>
        )}

        <label className={s.field}>
          Note (optional)
          <textarea
            value={note}
            maxLength={500}
            onChange={(e) => setNote(e.target.value)}
            placeholder="Why are these connected?"
          />
        </label>

        {circles.data.length > 0 && (
          <label className={s.field}>
            Save to
            <select value={scope} onChange={(e) => setScope(e.target.value)}>
              <option value="personal">My personal links</option>
              {circles.data.map((c) => (
                <option key={c.id} value={c.id}>
                  Circle: {c.name}
                </option>
              ))}
            </select>
          </label>
        )}

        {err && <p className={s.error}>{err}</p>}
        <div className={s.actions}>
          <Button type="submit" loading={busy} icon="link">
            Save link
          </Button>
          <Button type="button" variant="ghost" onClick={onClose}>
            Cancel
          </Button>
        </div>
      </form>
    </Sheet>
  );
}
