import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { readPath, type BibleRef } from '../../lib/bible';
import { useDbStatus } from '../../lib/search/client';
import { isEmpty } from '../../lib/search/merge';
import { loadRecent, recordRecent, saveRecent } from '../../lib/search/recent';
import { ALL_SCOPE, type Scope, type SearchDomain } from '../../lib/search/types';
import { Button, Chip, Icon, IconButton, PageHeader, Spinner, Tabs } from '../../ui';
import { BookRow, MarkRow, NoteRow, ReferenceRow, StrongsHeader, VerseRow, WordRow } from './Results';
import { bookOptions, useSearch, useWarmDb } from './useSearch';
import s from './search.module.css';

const TABS: { value: SearchDomain; label: string }[] = [
  { value: 'all', label: 'All' },
  { value: 'verses', label: 'Verses' },
  { value: 'books', label: 'Books' },
  { value: 'notes', label: 'Notes' },
  { value: 'marks', label: 'Marks' },
  { value: 'words', label: 'Words' },
];

const refPath = (ref: BibleRef) =>
  readPath({ book: ref.book, chapter: ref.chapter, ...(ref.verseStart ? { verse: ref.verseStart } : {}) });

const scopeValue = (sc: Scope) => (sc.kind === 'book' ? `book:${sc.book}` : sc.kind);
function parseScope(v: string): Scope {
  if (v === 'ot') return { kind: 'ot' };
  if (v === 'nt') return { kind: 'nt' };
  if (v.startsWith('book:')) return { kind: 'book', book: Number(v.slice(5)) };
  return ALL_SCOPE;
}

/**
 * Search, mounted at `/search`. `?q=` pre-fills (and follows) the query. One box searches the reference grammar
 * (a "Go to" jump), full text verses (FTS5 in a worker), Strong's numbers and lemmas, the user's notes and marks.
 * Desktop: ArrowDown moves from the box into the results, ArrowUp/Down walk them, Enter opens the top result.
 */
export default function SearchPage() {
  const [params, setParams] = useSearchParams();
  const navigate = useNavigate();
  const [query, setQuery] = useState(params.get('q') ?? '');
  const [domain, setDomain] = useState<SearchDomain>('all');
  const [scope, setScope] = useState<Scope>(ALL_SCOPE);
  const [recent, setRecent] = useState<string[]>(loadRecent);
  const inputRef = useRef<HTMLInputElement>(null);
  const resultsRef = useRef<HTMLDivElement>(null);
  const db = useDbStatus();
  useWarmDb();

  const st = useSearch(query, domain, scope);
  const { results } = st;

  // Keep ?q= in step with what was searched (replace: the back button leaves the page, not each keystroke).
  useEffect(() => {
    if ((params.get('q') ?? '') === st.settled) return;
    const next = new URLSearchParams(params);
    if (st.settled) next.set('q', st.settled);
    else next.delete('q');
    setParams(next, { replace: true });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [st.settled]);

  function remember(q = query) {
    const next = recordRecent(recent, q);
    setRecent(next);
    saveRecent(next);
  }
  const pick = () => remember();

  function items(): HTMLElement[] {
    return [...(resultsRef.current?.querySelectorAll<HTMLElement>('[data-result]') ?? [])];
  }
  function onInputKey(e: KeyboardEvent<HTMLInputElement>) {
    if (e.key === 'ArrowDown') {
      const first = items()[0];
      if (first) {
        e.preventDefault();
        first.focus();
      }
    } else if (e.key === 'Enter') {
      e.preventDefault();
      if (!query.trim()) return;
      remember();
      if (results.reference) navigate(refPath(results.reference.ref));
      else items()[0]?.click();
    } else if (e.key === 'Escape' && query) {
      setQuery('');
    }
  }
  function onResultsKey(e: KeyboardEvent<HTMLDivElement>) {
    if (e.key !== 'ArrowDown' && e.key !== 'ArrowUp') return;
    const list = items();
    const i = list.indexOf(document.activeElement as HTMLElement);
    if (i === -1) return;
    e.preventDefault();
    if (e.key === 'ArrowDown') list[Math.min(i + 1, list.length - 1)]?.focus();
    else if (i === 0) inputRef.current?.focus();
    else list[i - 1]?.focus();
  }

  // Load the next page when the sentinel scrolls into view.
  const sentinel = useRef<HTMLDivElement>(null);
  const loadMoreRef = useRef(st.loadMore);
  loadMoreRef.current = st.loadMore;
  useEffect(() => {
    const el = sentinel.current;
    if (!el || typeof IntersectionObserver === 'undefined') return;
    const io = new IntersectionObserver((es) => es.some((x) => x.isIntersecting) && loadMoreRef.current(), { rootMargin: '400px' });
    io.observe(el);
    return () => io.disconnect();
  }, [results.verses.length, st.endReached]);

  const q = query.trim();
  const showFilters = domain !== 'notes' && domain !== 'words';
  const noResults = st.searched && isEmpty(results);
  const dbBusy = db.phase === 'downloading' || (db.phase === 'loading' && db.total > 0);
  const pct = db.total > 0 ? Math.round((db.loaded / db.total) * 100) : 0;
  const scopeOptions = useMemo(
    () => [
      { value: 'all', label: 'Whole Bible' },
      { value: 'ot', label: 'Old Testament' },
      { value: 'nt', label: 'New Testament' },
    ],
    [],
  );

  return (
    <div className={s.page}>
      <PageHeader title="Search" subtitle="Verses, words, notes and marks" />
      <div role="search" className={s.bar}>
        <span className={s.barIcon} aria-hidden="true">
          <Icon name="search" size={20} />
        </span>
        <input
          ref={inputRef}
          className={s.input}
          type="search"
          inputMode="search"
          enterKeyHint="search"
          autoComplete="off"
          autoCapitalize="none"
          spellCheck={false}
          autoFocus={window.matchMedia?.('(hover: hover)').matches}
          aria-label="Search verses, words, notes and marks"
          placeholder="Search or type a reference, e.g. rom 8 28"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          onKeyDown={onInputKey}
        />
        {query && (
          <span className={s.clear}>
            <IconButton icon="close" label="Clear search" onClick={() => { setQuery(''); inputRef.current?.focus(); }} />
          </span>
        )}
      </div>

      <div className={s.tabsWrap}>
        <Tabs label="Search in" tabs={TABS} value={domain} onChange={setDomain} />
      </div>
      {showFilters && (
        <div className={s.filters}>
          <select className={s.select} aria-label="Limit to" value={scopeValue(scope)} onChange={(e) => setScope(parseScope(e.target.value))}>
            {scopeOptions.map((o) => (
              <option key={o.value} value={o.value}>
                {o.label}
              </option>
            ))}
            <optgroup label="Old Testament books">
              {bookOptions.filter((b) => b.testament === 'OT').map((b) => (
                <option key={b.id} value={`book:${b.id}`}>{b.name}</option>
              ))}
            </optgroup>
            <optgroup label="New Testament books">
              {bookOptions.filter((b) => b.testament === 'NT').map((b) => (
                <option key={b.id} value={`book:${b.id}`}>{b.name}</option>
              ))}
            </optgroup>
          </select>
        </div>
      )}

      {dbBusy && (
        <div className={s.progress} role="status">
          <span>{db.phase === 'downloading' ? `Downloading the search index (first time only)… ${pct}%` : 'Opening the search index…'}</span>
          {db.phase === 'downloading' && <progress max={100} value={pct} aria-label="Download progress" />}
        </div>
      )}
      {db.phase === 'error' && (
        <p className={s.error} role="alert">
          Search could not load its index{db.error ? `: ${db.error}` : ''}. Check your connection and try again.{' '}
          <Button variant="tonal" size="sm" onClick={() => window.location.reload()}>
            Retry
          </Button>
        </p>
      )}

      <div ref={resultsRef} onKeyDown={onResultsKey} aria-live="polite" data-testid="search-results">
        {!q && (
          <RecentSearches
            recent={recent}
            onPick={(r) => { setQuery(r); inputRef.current?.focus(); }}
            onClear={() => { setRecent([]); saveRecent([]); }}
            onRemove={(r) => { const n = recent.filter((x) => x !== r); setRecent(n); saveRecent(n); }}
          />
        )}
        {q && results.reference && (
          <ul className={s.list} aria-label="Go to">
            <li>
              <ReferenceRow
                label={results.reference.label}
                to={refPath(results.reference.ref)}
                onPick={pick}
              />
            </li>
          </ul>
        )}
        {q && results.strongs && <StrongsHeader code={results.strongs.code} count={results.strongs.count} entry={st.strongsEntry} />}

        {results.words.length > 0 && (
          <Section title="Words" more={results.more.words} onMore={() => setDomain('words')}>
            {results.words.map((w) => (
              <li key={w.strongs}>
                <WordRow hit={w} onPick={(code) => { remember(code); setQuery(code); }} />
              </li>
            ))}
          </Section>
        )}
        {results.books.length > 0 && (
          <Section title="Books" more={results.more.books} onMore={() => setDomain('books')}>
            {results.books.map((b) => (
              <li key={`${b.bookId}-${b.sectionIdx}-${b.blockIdx}`}>
                <BookRow hit={b} onPick={pick} />
              </li>
            ))}
          </Section>
        )}
        {results.notes.length > 0 && (
          <Section title="Notes" more={results.more.notes} onMore={() => setDomain('notes')}>
            {results.notes.map((n) => (
              <li key={n.id}>
                <NoteRow hit={n} onPick={pick} />
              </li>
            ))}
          </Section>
        )}
        {results.marks.length > 0 && (
          <Section title="Marks" more={results.more.marks} onMore={() => setDomain('marks')}>
            {results.marks.map((m) => (
              <li key={`${m.type}-${m.id}`}>
                <MarkRow hit={m} onPick={pick} />
              </li>
            ))}
          </Section>
        )}
        {results.verses.length > 0 && (
          <Section title={st.settled && results.strongs ? 'Occurrences' : 'Verses'}>
            {results.verses.map((v) => (
              <li key={v.id}>
                <VerseRow hit={v} onPick={pick} />
              </li>
            ))}
          </Section>
        )}
        <div ref={sentinel} />
        {results.verses.length > 0 && !st.endReached && (
          <div className={s.center}>
            <Button variant="tonal" onClick={st.loadMore} loading={st.loadingMore}>
              Show more verses
            </Button>
          </div>
        )}
        {q && st.loading && (
          <div className={s.center} role="status" aria-label="Searching">
            <Spinner />
          </div>
        )}
        {st.error && (
          <p className={s.error} role="alert">
            {st.error}
          </p>
        )}
        {noResults && (
          <p className={s.muted} role="status">
            No results for “{st.settled}”. Try fewer words, or put a phrase in quotes.
          </p>
        )}
      </div>
      {!q && (
        <p className={s.hint}>
          Try <b>rom 8 28</b>, <b>"lamp to my feet"</b>, <b>G26</b> or a Greek word. On a keyboard, <kbd>↓</kbd> moves into the results and <kbd>Enter</kbd> opens the first.
        </p>
      )}
    </div>
  );
}

function Section({ title, more, onMore, children }: { title: string; more?: number; onMore?: () => void; children: React.ReactNode }) {
  return (
    <section className={s.section} aria-label={title}>
      <div className={s.sectionHead}>
        <h2 className={s.sectionTitle}>{title}</h2>
        {more ? (
          <button type="button" className={s.more} onClick={onMore}>
            See {more} more
          </button>
        ) : null}
      </div>
      <ul className={s.list}>{children}</ul>
    </section>
  );
}

function RecentSearches({ recent, onPick, onClear, onRemove }: { recent: string[]; onPick: (q: string) => void; onClear: () => void; onRemove: (q: string) => void }) {
  if (recent.length === 0) return null;
  return (
    <section aria-label="Recent searches" className={s.section}>
      <div className={s.recentHead}>
        <h2 className={`${s.sectionHead} ${s.sectionTitle}`}>Recent searches</h2>
        <button type="button" className={s.more} onClick={onClear}>
          Clear
        </button>
      </div>
      <div className={s.chips}>
        {recent.map((r) => (
          <Chip key={r} icon="clock" onClick={() => onPick(r)} onRemove={() => onRemove(r)}>
            {r}
          </Chip>
        ))}
      </div>
    </section>
  );
}
