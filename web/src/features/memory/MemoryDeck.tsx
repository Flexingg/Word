import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useUid } from '../../data';
import { decodeVerseId, readPath } from '../../lib/bible';
import { rangeLabel } from '../../lib/circles/extras';
import { DECK_FILTERS, deckCounts, deckStatus, encodeCsv, csvRowOf, visibleItems, type DeckFilter, type DeckItem } from '../../lib/memory/deck';
import { rangeFromInput } from '../../lib/memory/refs';
import { toast } from '../../lib/stores';
import { Button, Card, Chip, EmptyState, IconButton, PageHeader, Sheet, Spinner, SyncBadge } from '../../ui';
import { useNow, useVerseCards, useVerseTexts, verseText } from './hooks';
import { memorizeVerse, removeCard, resetCard } from './ops';
import type { CardDoc } from '../catechism/ops';
import s from './memory.module.css';

const referenceOf = (c: CardDoc) => rangeLabel({ start: c.verseStart, end: c.verseEnd });

function download(name: string, text: string): void {
  const url = URL.createObjectURL(new Blob([text], { type: 'text/csv;charset=utf-8' }));
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/** /memory: the verse deck (Android MemoryDeckScreen). */
export default function MemoryDeck() {
  const uid = useUid();
  const cards = useVerseCards();
  const texts = useVerseTexts(cards.docs);
  const now = useNow();
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<DeckFilter>('all');
  const [adding, setAdding] = useState(false);
  const [confirm, setConfirm] = useState<{ kind: 'remove' | 'reset'; card: CardDoc } | null>(null);

  const items = useMemo<DeckItem<CardDoc>[]>(() => cards.docs.map((card) => ({ card, reference: referenceOf(card), text: texts.get(card.id) ?? '' })), [cards.docs, texts]);
  const visible = useMemo(() => visibleItems(items, filter, query, now), [items, filter, query, now]);
  const counts = deckCounts(cards.docs, now);

  const exportCsv = async () => {
    try {
      const rows = await Promise.all(
        [...cards.docs].sort((a, b) => a.due - b.due).map(async (c) => csvRowOf(c, referenceOf(c), await verseText(c.verseStart, c.verseEnd))),
      );
      download('memory-verses.csv', encodeCsv(rows));
      toast('Exported the deck as CSV', { kind: 'success' });
    } catch (e) {
      toast(`Could not export: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    }
  };

  const readerLink = (c: CardDoc) => {
    const d = decodeVerseId(c.verseStart);
    return readPath({ book: d.book, chapter: d.chapter, verse: d.verse });
  };

  return (
    <div className={s.page}>
      <PageHeader
        title="Memory verses"
        subtitle="Learn them by heart"
        actions={
          <Button size="sm" icon="plus" onClick={() => setAdding(true)}>
            Add
          </Button>
        }
      />
      <div className={s.actions}>
        <Button size="sm" variant="tonal" icon="sparkle" to="/memory/review" data-testid="memory-review">
          {counts.due > 0 ? `Review (${counts.due} due)` : 'Review'}
        </Button>
        <Button size="sm" variant="tonal" icon="download" onClick={() => void exportCsv()} disabled={cards.docs.length === 0}>
          Export CSV
        </Button>
        <Button size="sm" variant="ghost" to="/catechism">
          Catechisms
        </Button>
      </div>

      {cards.loading ? (
        <div className={s.center}>
          <Spinner />
        </div>
      ) : (
        <>
          <p className={s.counts} data-testid="memory-counts">
            {counts.total} verses · {counts.due} due · {counts.new} new · {counts.mature} mature
          </p>
          <input className={s.search} type="search" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search verses" aria-label="Search verses" />
          <div className={s.chips} role="group" aria-label="Filter">
            {DECK_FILTERS.map((f) => (
              <Chip key={f.id} selected={filter === f.id} onClick={() => setFilter(f.id)}>
                {f.label}
              </Chip>
            ))}
          </div>
          {visible.length === 0 ? (
            <EmptyState
              icon="read"
              title={items.length === 0 ? 'No memory verses yet' : 'No verses match'}
              description={items.length === 0 ? 'Select a verse in the reader and choose Memorize, or add one by reference.' : undefined}
              action={
                items.length === 0 ? (
                  <Button icon="plus" onClick={() => setAdding(true)}>
                    Add a verse
                  </Button>
                ) : undefined
              }
            />
          ) : (
            <ul className={s.list} aria-label="Memory verses">
              {visible.map(({ card, reference, text }) => (
                <li key={card.id}>
                  <Card variant="surface" data-testid="memory-card">
                    <div className={s.row}>
                      <Link to={readerLink(card)} className={s.grow} aria-label={`Open ${reference} in the reader`}>
                        <span className={s.ref}>{reference}</span>
                        <span className={s.text}>{text}</span>
                        <span className={s.status}>{deckStatus(card, now)}</span>
                      </Link>
                      <div className={s.menu}>
                        <IconButton icon="refresh" label={`Reset progress for ${reference}`} onClick={() => setConfirm({ kind: 'reset', card })} />
                        <IconButton icon="trash" label={`Remove ${reference}`} onClick={() => setConfirm({ kind: 'remove', card })} />
                      </div>
                    </div>
                  </Card>
                </li>
              ))}
            </ul>
          )}
        </>
      )}
      <SyncBadge fromCache={cards.fromCache} hasPendingWrites={cards.hasPendingWrites} />

      {adding && <AddSheet cards={cards.docs} uid={uid} onClose={() => setAdding(false)} />}

      {confirm && (
        <Sheet open onClose={() => setConfirm(null)} title={confirm.kind === 'remove' ? `Remove ${referenceOf(confirm.card)}?` : `Reset ${referenceOf(confirm.card)}?`}>
          <div className={s.form}>
            <p className={s.hint}>
              {confirm.kind === 'remove' ? 'It leaves your memory verses. Your review history for it is kept.' : 'It becomes a new card again: the schedule starts over. The verse and your review history are kept.'}
            </p>
            <Button
              variant={confirm.kind === 'remove' ? 'danger' : 'filled'}
              data-testid="memory-confirm"
              onClick={() => {
                if (confirm.kind === 'remove') {
                  removeCard(uid, confirm.card.id);
                  toast('Removed from memory verses', { kind: 'success' });
                } else {
                  resetCard(uid, confirm.card);
                  toast('Progress reset', { kind: 'success' });
                }
                setConfirm(null);
              }}
            >
              {confirm.kind === 'remove' ? 'Remove' : 'Reset'}
            </Button>
            <Button variant="ghost" onClick={() => setConfirm(null)}>
              Cancel
            </Button>
          </div>
        </Sheet>
      )}
    </div>
  );
}

/** "Add a verse": a reference such as "John 3:16-18", with the verse text as a preview. */
function AddSheet({ cards, uid, onClose }: { cards: readonly CardDoc[]; uid: string; onClose: () => void }) {
  const [text, setText] = useState('');
  const [preview, setPreview] = useState<{ label: string; text: string; start: number; end: number } | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const find = async () => {
    setError('');
    setPreview(null);
    const r = rangeFromInput(text);
    if (!r) return setError('That is not a Bible reference. Try "John 3:16" or "Psalm 23:1-4".');
    setBusy(true);
    try {
      const t = await verseText(r.start, r.end);
      if (!t) setError('That passage is not in the Bible text.');
      else setPreview({ label: rangeLabel(r), text: t, ...r });
    } finally {
      setBusy(false);
    }
  };

  const add = () => {
    if (!preview) return;
    const added = memorizeVerse(uid, preview.start, preview.end, cards);
    toast(`${preview.label} ${added ? 'added to' : 'is already in'} memory verses`, { kind: added ? 'success' : 'info' });
    onClose();
  };

  return (
    <Sheet open onClose={onClose} title="Add a verse" size="full">
      <form
        className={s.form}
        onSubmit={(e) => {
          e.preventDefault();
          void (preview ? Promise.resolve(add()) : find());
        }}
      >
        <input
          className={s.search}
          value={text}
          onChange={(e) => {
            setText(e.target.value);
            setPreview(null);
            setError('');
          }}
          placeholder="John 3:16-18"
          aria-label="Reference"
          autoFocus
        />
        {error && (
          <p className={s.warn} role="alert">
            {error}
          </p>
        )}
        {preview && (
          <Card variant="tonal" data-testid="memory-preview">
            <strong>{preview.label}</strong>
            <p className={`${s.preview} scripture`}>{preview.text}</p>
          </Card>
        )}
        {preview ? (
          <Button type="submit" icon="plus" data-testid="memory-add">
            Memorize this verse
          </Button>
        ) : (
          <Button type="submit" loading={busy} disabled={!text.trim()}>
            Find verse
          </Button>
        )}
      </form>
    </Sheet>
  );
}
