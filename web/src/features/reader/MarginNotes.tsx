import { useState } from 'react';
import { Icon } from '../../ui';
import { MAX_VISIBLE, type MarginCard } from '../../lib/reader/margin';
import { MarkdownView } from '../notes/MarkdownView';
import s from './margin.module.css';

/** What a card can do; one stable instance is shared by every card (so chapter views stay memoised). */
export interface MarginActions {
  open: (noteId: string) => void;
  remove: (noteId: string) => void;
  hide: (noteId: string) => void;
}

function NoteCard({ card, actions, extra }: { card: MarginCard; actions: MarginActions; extra: boolean }) {
  const [open, setOpen] = useState(false);
  const [menu, setMenu] = useState(false);
  const collapsed = card.long && !open;
  return (
    <article className={s.card} data-testid="margin-note" data-note-id={card.noteId} data-extra={extra ? 'true' : undefined} data-margin>
      <div className={s.cardHead}>
        <button type="button" className={s.cardOpen} onClick={() => actions.open(card.noteId)} aria-label={`Open note on ${card.label}`}>
          <span className={s.label}>{card.label}</span>
          {card.title && <span className={s.title}>{card.title}</span>}
        </button>
        <button type="button" className={s.cardMenu} onClick={() => setMenu((m) => !m)} aria-label={`Options for note on ${card.label}`} aria-expanded={menu}>
          <Icon name="more" size={18} />
        </button>
      </div>
      {menu && (
        <div className={s.menu} role="group" aria-label="Note options">
          <button type="button" onClick={() => actions.open(card.noteId)}>Edit</button>
          <button type="button" onClick={() => actions.hide(card.noteId)}>Hide from margin</button>
          <button type="button" onClick={() => actions.remove(card.noteId)}>Delete</button>
        </div>
      )}
      {card.body && (
        <div className={s.body} data-collapsed={collapsed ? 'true' : undefined}>
          <MarkdownView md={card.body} />
        </div>
      )}
      {card.long && (
        <button type="button" className={s.more} onClick={() => setOpen((o) => !o)} aria-expanded={open}>
          {open ? 'less' : 'more'}
        </button>
      )}
    </article>
  );
}

/**
 * The margin of one reader block: its note cards and, when the selection starts here, a "+ note" button. On a wide
 * reading column (container query in margin.module.css) it is the right-hand column and long stacks sit behind "+N more";
 * on a narrow one it is compact cards under the text, all visible.
 */
export function MarginAside({ cards, actions, addNote }: { cards: readonly MarginCard[]; actions: MarginActions; addNote?: (() => void) | undefined }) {
  const [expanded, setExpanded] = useState(false);
  if (!cards.length && !addNote) return null;
  const extra = Math.max(0, cards.length - MAX_VISIBLE);
  return (
    <div className={s.aside} role="group" aria-label="Margin notes" data-expanded={expanded ? 'true' : undefined} data-margin>
      {cards.map((c, i) => (
        <NoteCard key={c.noteId} card={c} actions={actions} extra={i >= MAX_VISIBLE} />
      ))}
      {extra > 0 && (
        <button type="button" className={s.showMore} onClick={() => setExpanded((e) => !e)} aria-expanded={expanded}>
          {expanded ? 'Show fewer' : `+${extra} more`}
        </button>
      )}
      {addNote && (
        <button type="button" className={s.add} onClick={addNote}>
          <Icon name="plus" size={16} />
          note
        </button>
      )}
    </div>
  );
}

/** A reader block with its margin: text on the left, notes on the right (wide) or beneath (narrow). */
export function MarginRow({ cards, actions, addNote, children }: { cards: readonly MarginCard[] | undefined; actions: MarginActions; addNote?: (() => void) | undefined; children: React.ReactNode }) {
  return (
    <div className={s.row}>
      <div className={s.text}>{children}</div>
      <MarginAside cards={cards ?? []} actions={actions} addNote={addNote} />
    </div>
  );
}
