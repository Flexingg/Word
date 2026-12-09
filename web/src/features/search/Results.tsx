import { Link } from 'react-router';
import { formatVerseId, readPath, decodeVerseId } from '../../lib/bible';
import { segments, type BookHit, type LexiconHit, type MarkHit, type NoteHit, type VerseHit } from '../../lib/search/types';
import type { LexiconEntry } from '../../lib/content';
import { Icon } from '../../ui';
import s from './search.module.css';

/** Text with matches wrapped in <mark>. */
export function Marked({ text }: { text: string }) {
  return (
    <>
      {segments(text).map((seg, i) => (seg.hit ? <mark key={i}>{seg.text}</mark> : <span key={i}>{seg.text}</span>))}
    </>
  );
}

const pathOf = (verseId: number) => {
  const v = decodeVerseId(verseId);
  return readPath({ book: v.book, chapter: v.chapter, verse: v.verse });
};

interface RowProps {
  onPick: () => void;
}

export function ReferenceRow({ label, to, onPick }: RowProps & { label: string; to: string }) {
  return (
    <Link to={to} className={`${s.row} ${s.refRow}`} data-result onClick={onPick}>
      <span className={s.refIcon}>
        <Icon name="read" size={20} />
      </span>
      <span className={s.rowMain}>
        <span className={s.rowTitle}>{label}</span>
        <span className={s.rowSub}>Open in the reader</span>
      </span>
      <Icon name="chevron-right" size={18} />
    </Link>
  );
}

export function VerseRow({ hit, onPick }: RowProps & { hit: VerseHit }) {
  return (
    <Link to={pathOf(hit.id)} className={s.row} data-result onClick={onPick}>
      <span className={s.rowMain}>
        <span className={s.rowTitle}>{formatVerseId(hit.id)}</span>
        <span className={`scripture ${s.verseText}`}>
          <Marked text={hit.text} />
        </span>
      </span>
    </Link>
  );
}

export function BookRow({ hit, onPick }: RowProps & { hit: BookHit }) {
  return (
    <Link to={`/books/${hit.bookId}/${hit.sectionIdx}?block=${hit.blockIdx}`} className={s.row} data-result onClick={onPick}>
      <span className={s.rowMain}>
        <span className={s.rowTitle}>
          {hit.bookTitle} · {hit.sectionTitle}, ¶{hit.blockIdx}
        </span>
        <span className={s.rowSub}>
          <Marked text={hit.snippet} />
        </span>
      </span>
    </Link>
  );
}

export function NoteRow({ hit, onPick }: RowProps & { hit: NoteHit }) {
  return (
    <Link to={`/notes/${hit.id}`} className={s.row} data-result onClick={onPick}>
      <span className={s.rowMain}>
        <span className={s.rowTitle}>{hit.title || 'Untitled note'}</span>
        <span className={s.rowSub}>
          <Marked text={hit.snippet} />
        </span>
        {hit.tags.length > 0 && <span className={s.tags}>{hit.tags.map((t) => `#${t}`).join(' ')}</span>}
      </span>
    </Link>
  );
}

export function MarkRow({ hit, onPick }: RowProps & { hit: MarkHit }) {
  const color = hit.color ? `var(--hl-${hit.color})` : undefined;
  return (
    <Link to={pathOf(hit.verseStart)} className={s.row} data-result onClick={onPick}>
      <span className={s.markIcon} style={color ? { color } : undefined} aria-hidden="true">
        <Icon name={hit.type === 'bookmark' ? 'bookmark' : 'highlight'} size={18} />
      </span>
      <span className={s.rowMain}>
        <span className={s.rowTitle}>
          {formatVerseId(hit.verseStart)}
          <span className={s.badge}>{hit.type === 'bookmark' ? 'Bookmark' : 'Highlight'}</span>
        </span>
        {hit.label && <span className={s.rowSub}>{hit.label}</span>}
        <span className={`scripture ${s.verseText}`}>
          <Marked text={hit.text} />
        </span>
      </span>
    </Link>
  );
}

export function WordRow({ hit, onPick }: { hit: LexiconHit; onPick: (code: string) => void }) {
  return (
    <button type="button" className={s.row} data-result onClick={() => onPick(hit.strongs)}>
      <span className={s.code}>{hit.strongs}</span>
      <span className={s.rowMain}>
        <span className={s.rowTitle}>
          <span lang={hit.strongs.startsWith('G') ? 'grc' : 'he'}>{hit.lemma}</span> <span className={s.translit}>{hit.translit}</span>
        </span>
        <span className={s.rowSub}>{hit.definition}</span>
      </span>
    </button>
  );
}

/** The Strong's entry card above its occurrences. */
export function StrongsHeader({ code, count, entry }: { code: string; count: number; entry: LexiconEntry | null }) {
  const def = entry ? entry.def.replace(/\[\[([GH]\d+[a-z]?)]]/g, '$1').replace(/[*_`]/g, '') : '';
  return (
    <section className={s.strongs} aria-label={`Strong's ${code}`}>
      <div className={s.strongsHead}>
        <span className={s.code}>{code}</span>
        <h2 className={s.strongsLemma} lang={code.startsWith('G') ? 'grc' : 'he'}>
          {entry?.lemma ?? code}
        </h2>
        {entry && <span className={s.translit}>{entry.translit}{entry.pron ? ` · ${entry.pron}` : ''}</span>}
      </div>
      {def && <p className={s.strongsDef}>{def}</p>}
      <p className={s.rowSub}>{entry ? `${count.toLocaleString()} ${count === 1 ? 'verse' : 'verses'}` : `No lexicon entry for ${code}`}</p>
    </section>
  );
}

