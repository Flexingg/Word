import { useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { Button, Chip, EmptyState, PageHeader, Spinner, SyncBadge } from '../../ui';
import { toast } from '../../lib/stores';
import { useCollection, useNotes, type Doc } from '../../data';

type Note = Doc<'notes'>;
import { preview } from '../../lib/notes/markdown';
import {
  booksWithNotes,
  displayTitle,
  filterNotes,
  isoDay,
  KIND_LABELS,
  NO_FILTER,
  refLabelOf,
  tagCounts,
  timeline,
  type KindFilter,
  type NoteFilter,
} from '../../lib/notes/filters';
import { buildExportZip, downloadBlob } from './exportVault';
import s from './notes.module.css';

const KINDS: KindFilter[] = ['all', 'free', 'verse', 'chapter', 'book', 'plan', 'day'];

function when(d: Date): string {
  const now = new Date();
  if (d.toDateString() === now.toDateString()) return d.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  return d.toLocaleDateString([], { month: 'short', day: 'numeric', ...(d.getFullYear() !== now.getFullYear() ? { year: 'numeric' } : {}) });
}

export function NotesList({ selectedId }: { selectedId?: string | undefined } = {}) {
  const navigate = useNavigate();
  const { notes, loading, fromCache, hasPendingWrites } = useNotes();
  const highlights = useCollection('highlights');
  const bookmarks = useCollection('bookmarks');
  const [filter, setFilter] = useState<NoteFilter>(NO_FILTER);
  const [exporting, setExporting] = useState(false);

  const shown = useMemo(() => filterNotes(notes, filter), [notes, filter]);
  const groups = useMemo(() => timeline(shown), [shown]);
  const tags = useMemo(() => tagCounts(notes), [notes]);
  const bookOptions = useMemo(() => booksWithNotes(notes), [notes]);
  const filtered = filter.kind !== 'all' || filter.tag !== null || filter.book !== null || filter.query.trim() !== '';

  function todaysNote() {
    const day = isoDay();
    const existing = notes.find((n) => n.kind === 'day' && n.day === day);
    navigate(existing ? `/notes/${existing.id}` : `/notes/new?kind=day&day=${day}`);
  }

  async function exportAll() {
    setExporting(true);
    try {
      const { zip, files } = await buildExportZip(notes, highlights.docs, bookmarks.docs);
      downloadBlob(zip, `word-export-${isoDay()}.zip`);
      toast(`Exported ${files} files`, { kind: 'success' });
    } catch (e) {
      toast(`Export failed: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });
    } finally {
      setExporting(false);
    }
  }

  return (
    <div className={s.page}>
      <PageHeader title="Notes" subtitle="Markdown, tied to the verses you love" actions={!loading && <SyncBadge fromCache={fromCache} hasPendingWrites={hasPendingWrites} />} />
      <div className={s.actions}>
        <Button icon="plus" to="/notes/new">New note</Button>
        <Button icon="today" variant="tonal" disabled={loading} onClick={todaysNote}>Today's note</Button>
        <Button icon="link" variant="tonal" to="/notes/wiki">Wiki</Button>
        <Button icon="share" variant="tonal" to="/notes/graph">Graph</Button>
        <Button icon="download" variant="ghost" loading={exporting} onClick={() => void exportAll()}>Export everything</Button>
      </div>

      <div className={s.search}>
        <input
          type="search"
          aria-label="Search notes"
          placeholder="Search notes"
          value={filter.query}
          onChange={(e) => setFilter({ ...filter, query: e.target.value })}
        />
      </div>
      <div className={s.chips} role="group" aria-label="Filter by kind">
        {KINDS.map((k) => (
          <Chip key={k} selected={filter.kind === k} onClick={() => setFilter({ ...filter, kind: k })}>
            {k === 'all' ? 'All' : KIND_LABELS[k]}
          </Chip>
        ))}
        {bookOptions.length > 0 && (
          <select
            className={s.bookSelect}
            aria-label="Filter by book"
            value={filter.book ?? ''}
            onChange={(e) => setFilter({ ...filter, book: e.target.value ? Number(e.target.value) : null })}
          >
            <option value="">Any book</option>
            {bookOptions.map((b) => (
              <option key={b.book} value={b.book}>{b.name} ({b.count})</option>
            ))}
          </select>
        )}
      </div>
      {tags.length > 0 && (
        <div className={s.chips} role="group" aria-label="Filter by tag">
          {tags.map((t) => (
            <Chip key={t.tag} icon="tag" selected={filter.tag?.toLowerCase() === t.tag.toLowerCase()} onClick={() => setFilter({ ...filter, tag: filter.tag?.toLowerCase() === t.tag.toLowerCase() ? null : t.tag })}>
              {t.tag}<span className={s.count}>{t.count}</span>
            </Chip>
          ))}
        </div>
      )}

      {loading && <Spinner />}
      {!loading && shown.length === 0 && (
        <EmptyState
          icon="notes"
          title={filtered ? 'No matching notes' : 'No notes yet'}
          description={filtered ? 'Try a different search or clear the filters.' : 'Tap a verse in the reader, or start a note here.'}
          action={filtered ? <Button variant="tonal" onClick={() => setFilter(NO_FILTER)}>Clear filters</Button> : <Button to="/notes/new">Write your first note</Button>}
        />
      )}
      {groups.map((g) => (
        <section key={g.key} className={s.group} aria-label={g.title}>
          <h2 className={s.groupTitle}>{g.title}</h2>
          <ul className={s.list} data-testid="notes-list">
            {g.notes.map((n) => (
              <NoteRow key={n.id} n={n} selected={n.id === selectedId} />
            ))}
          </ul>
        </section>
      ))}
    </div>
  );
}

function NoteRow({ n, selected }: { n: Note; selected: boolean }) {
  const ref = refLabelOf(n);
  const excerpt = preview(n.bodyMd, 140);
  return (
    <li>
      <Link to={`/notes/${n.id}`} className={s.item} data-testid="note" aria-current={selected ? 'page' : undefined}>
        <span className={s.itemHead}>
          <h3 className={s.itemTitle}>{displayTitle(n)}</h3>
          <span className={s.itemDate}>{when(n.updated)}</span>
        </span>
        {excerpt && <p className={s.excerpt}>{excerpt}</p>}
        <span className={s.meta}>
          <span className={s.kind}>{KIND_LABELS[n.kind]}</span>
          {ref && n.title.trim() && <span className={s.anchor}>{ref}</span>}
          {n.tags.map((t) => (
            <span key={t} className={s.tag}>#{t}</span>
          ))}
        </span>
      </Link>
    </li>
  );
}
