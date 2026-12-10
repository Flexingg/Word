import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router';
import { Button, Icon, Sheet } from '../../ui';
import type { IconName } from '../../ui';
import { parseReference } from '../../lib/bible';
import { anchorOf, chapterCount, type WikiPick } from '../../lib/notes/passage';
import * as RefText from '../../lib/notes/refText';
import { snippet as snippetOf, type PlainMention } from '../../lib/notes/wikiSyntax';
import { displayTitle, type WikiIndex, type WikiNote } from '../../lib/notes/wikiIndex';
import { versesInRange } from '../../lib/notes/verses';
import { notePath } from './useWiki';
import s from './notes.module.css';

const PICK_ICON: Record<WikiPick['kind'], IconName> = { note: 'notes', topic: 'link', verse: 'read', tag: 'tag', heading: 'menu' };

/** A strip of autocomplete chips for `[[` and `#` (Android `WikiPickBar`). Buttons keep the textarea focused. */
export function PickBar({ picks, label, onPick }: { picks: WikiPick[]; label: string; onPick: (p: WikiPick) => void }) {
  return (
    <div className={s.pickBar} role="listbox" aria-label={label} data-testid="wiki-picks">
      {picks.map((p) => (
        <button key={`${p.kind}:${p.insert}`} type="button" role="option" aria-selected={false} className={s.pick} onMouseDown={(e) => e.preventDefault()} onClick={() => onPick(p)}>
          <Icon name={PICK_ICON[p.kind]} size={16} />
          <span>{p.label}</span>
        </button>
      ))}
    </div>
  );
}

/** "N notes link to “Old”: Update N links" shown under the title after a rename. */
export function RenameBanner({ old, count, onUpdate, onKeep }: { old: string; count: number; onUpdate: () => void; onKeep: () => void }) {
  return (
    <div className={s.banner} role="status" data-testid="rename-offer">
      <p>
        {count} {count === 1 ? 'note links' : 'notes link'} to “{old}”.
      </p>
      <div className={s.bannerActions}>
        <Button size="sm" variant="tonal" onClick={onUpdate}>Update {count} {count === 1 ? 'link' : 'links'}</Button>
        <Button size="sm" variant="ghost" onClick={onKeep}>Keep as is</Button>
      </div>
    </div>
  );
}

/** "Linked mentions" (backlinks) and "Unlinked mentions" (plain-text occurrences, with a one-tap Link) of a note. */
export function Backlinks({ index, noteId, onLink }: { index: WikiIndex; noteId: string; onLink: (note: WikiNote, mention: PlainMention) => void }) {
  const linked = useMemo(() => {
    const by = new Map<string, string[]>();
    for (const m of index.backlinks(noteId)) {
      const l = by.get(m.noteId) ?? [];
      if (!l.includes(m.snippet) && l.length < 3) l.push(m.snippet);
      by.set(m.noteId, l);
    }
    return [...by].flatMap(([id, snippets]) => {
      const n = index.note(id);
      return n ? [{ n, snippets }] : [];
    });
  }, [index, noteId]);
  const unlinked = useMemo(() => index.unlinkedMentions(noteId), [index, noteId]);
  if (linked.length === 0 && unlinked.length === 0) return null;
  return (
    <section className={s.mentions} aria-label="Backlinks" data-testid="backlinks">
      {linked.length > 0 && (
        <>
          <h2 className={s.sectionTitle}>Linked mentions · {linked.length}</h2>
          {linked.map(({ n, snippets }) => (
            <div key={n.id} className={s.mentionRow}>
              <Link to={notePath(n.id)} data-testid="backlink">
                <strong>{displayTitle(n)}</strong>
                {snippets.map((t) => (
                  <small key={t}>{t}</small>
                ))}
              </Link>
            </div>
          ))}
        </>
      )}
      {unlinked.length > 0 && (
        <>
          <h2 className={s.sectionTitle}>Unlinked mentions · {unlinked.length}</h2>
          {unlinked.map(({ note, mention }) => (
            <div key={note.id} className={s.mentionRow}>
              <Link to={notePath(note.id)} data-testid="unlinked-mention">
                <strong>{displayTitle(note)}</strong>
                <small>{snippetOf(note.body, mention.start, mention.end)}</small>
              </Link>
              <Button size="sm" variant="tonal" icon="link" onClick={() => onLink(note, mention)} aria-label={`Link ${displayTitle(note)} to this note`}>Link</Button>
            </div>
          ))}
        </>
      )}
    </section>
  );
}

/**
 * Attach the note to a passage: a verse, a run of verses (also across chapters, John 3:16-4:2) or a run of whole chapters
 * (Genesis 1-9). The note then appears while reading any chapter it covers. Also changes or removes an existing passage.
 */
export function PassageSheet({
  open,
  hasPassage,
  onClose,
  onAttach,
  onDetach,
}: {
  open: boolean;
  hasPassage: boolean;
  onClose: () => void;
  onAttach: (a: { start: number; end: number; kind: 'verse' | 'chapter' }) => void;
  onDetach: () => void;
}) {
  const [input, setInput] = useState('');
  useEffect(() => {
    if (open) setInput('');
  }, [open]);
  const ref = input.trim() ? parseReference(input.trim()) : undefined;
  const a = ref ? anchorOf(ref) : undefined;
  const chapters = a ? chapterCount(a.start, a.end) : 1;
  return (
    <Sheet open={open} onClose={onClose} title={hasPassage ? 'Change passage' : 'Attach to a passage'}>
      <div className={s.sheetBody}>
        <label className={s.field}>
          Passage
          <input value={input} onChange={(e) => setInput(e.target.value)} placeholder="Genesis 1-9 or John 3:16-4:2" autoFocus />
        </label>
        {a ? (
          <>
            <strong>{RefText.label(a.start, a.end)}</strong>
            <p className={s.muted}>{chapters > 1 ? `Shows up in all ${chapters} chapters while you read.` : 'Shows up while you read it.'}</p>
          </>
        ) : input.trim() ? (
          <p className={s.muted}>Not a passage yet</p>
        ) : (
          <p className={s.muted}>Try a whole run of chapters, like Genesis 1-9, to link them all at once.</p>
        )}
        <Button disabled={!a} onClick={() => a && onAttach(a)}>Attach</Button>
        {hasPassage && <Button variant="tonal" onClick={onDetach}>Remove passage</Button>}
      </div>
    </Sheet>
  );
}

/** The verse text of an attached passage (verse notes only; whole chapters have no quote), loaded lazily. */
export function usePassageQuote(start: number | undefined, end: number | undefined): { text: string; busy: boolean } {
  const [state, setState] = useState({ text: '', busy: false, key: '' });
  const key = start === undefined || start % 1000 === 0 ? '' : `${start}-${end ?? start}`;
  useEffect(() => {
    if (!key) return;
    let live = true;
    setState((p) => ({ ...p, busy: true }));
    void versesInRange(start!, end ?? start!, 40).then((v) => {
      if (live) setState({ text: RefText.quoteText(v, v.length >= 40), busy: false, key });
    });
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);
  return key && state.key === key ? { text: state.text, busy: state.busy } : { text: '', busy: !!key };
}

