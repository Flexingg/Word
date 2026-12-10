import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { Button, Chip, EmptyState, IconButton, PageHeader, Spinner } from '../../ui';
import { preview } from '../../lib/notes/markdown';
import { displayTitle } from '../../lib/notes/wikiIndex';
import { key } from '../../lib/notes/wikiSyntax';
import { notePath, tagPath, topicPath, useWikiIndex } from './useWiki';
import s from './notes.module.css';

type HomeTab = 'topics' | 'tags' | 'recent';
const TABS: { id: HomeTab; label: string }[] = [
  { id: 'topics', label: 'Topics' },
  { id: 'tags', label: 'Tags' },
  { id: 'recent', label: 'Recent' },
];

const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

function CountRow({ to, title, detail }: { to: string; title: string; detail: string }) {
  return (
    <li>
      <Link to={to} className={s.countRow}>
        <span>{title}</span>
        <span className={s.hint}>{detail}</span>
      </Link>
    </li>
  );
}

function NoteCard({ id, title, text, heading }: { id: string; title: string; text: string; heading?: string }) {
  return (
    <li>
      <Link to={notePath(id, heading)} className={s.noteCard} data-testid="wiki-note">
        <strong>{title}</strong>
        {text && <p>{text}</p>}
      </Link>
    </li>
  );
}

/** The wiki home (Android `WikiScreen`, `WikiPage.HOME`): topics, tags and recently linked notes, with search. */
export function WikiHome() {
  const { index, loading } = useWikiIndex();
  const [query, setQuery] = useState('');
  const [tab, setTab] = useState<HomeTab>('topics');
  const q = key(query).replace(/^#+/, '');

  const topics = index.topics.filter((t) => !q || t.key.includes(q));
  const tags = index.tags.filter((t) => !q || t.key.includes(q));
  const recent = index
    .recentlyLinked(60)
    .filter((n) => !q || n.title.toLowerCase().includes(q) || n.body.toLowerCase().includes(q));

  return (
    <div className={s.wikiPage}>
      <PageHeader
        title="Wiki"
        subtitle="Topics, tags and links between your notes"
        actions={
          <>
            <IconButton icon="notes" label="All notes" to="/notes" />
            <Button variant="tonal" icon="share" to="/notes/graph">Graph view</Button>
          </>
        }
      />
      <div className={s.search}>
        <input type="search" aria-label="Search topics, tags and notes" placeholder="Search topics, tags and notes" value={query} onChange={(e) => setQuery(e.target.value)} />
      </div>
      <div className={s.chips} role="group" aria-label="Wiki sections">
        {TABS.map((t) => (
          <Chip key={t.id} selected={tab === t.id} onClick={() => setTab(t.id)}>{t.label}</Chip>
        ))}
      </div>
      {loading && <Spinner />}
      {!loading && tab === 'topics' && (
        topics.length === 0 ? (
          <EmptyState icon="link" title={q ? 'No topics match' : 'No topics yet'} description={q ? undefined : 'Write [[Something]] in a note. If no note has that title, it becomes a topic.'} />
        ) : (
          <ul className={s.rowList} aria-label="Topics" data-testid="wiki-topics">
            {topics.map((t) => <CountRow key={t.key} to={topicPath(t.name)} title={t.name} detail={plural(t.noteCount, 'note', 'notes')} />)}
          </ul>
        )
      )}
      {!loading && tab === 'tags' && (
        tags.length === 0 ? (
          <EmptyState icon="tag" title={q ? 'No tags match' : 'No tags yet'} description={q ? undefined : 'Type #grace in a note. #theme/grace nests under #theme.'} />
        ) : (
          <ul className={s.rowList} aria-label="Tags" data-testid="wiki-tags">
            {tags.map((t) => <CountRow key={t.key} to={tagPath(t.name)} title={`#${t.name}`} detail={plural(t.count, 'note', 'notes')} />)}
          </ul>
        )
      )}
      {!loading && tab === 'recent' && (
        recent.length === 0 ? (
          <EmptyState icon="notes" title="No linked notes yet" description="Notes that link to other notes, or are linked to, show up here." />
        ) : (
          <ul className={s.list} aria-label="Recently linked notes">
            {recent.map((n) => <NoteCard key={n.id} id={n.id} title={displayTitle(n)} text={preview(n.body, 120)} />)}
          </ul>
        )
      )}
    </div>
  );
}

/** What a tapped `[[topic]]` opens: who mentions it, and a button to create the note it stands for. */
export function TopicPage() {
  const { name = '' } = useParams();
  const { index, loading } = useWikiIndex();
  const topic = index.topic(name);
  const existing = index.resolve(name); // someone has since written the note this topic stands for
  const shown = topic?.name ?? name;
  const count = topic?.mentions.length ?? 0;
  if (loading) return <Spinner />;
  return (
    <div className={s.wikiPage}>
      <div className={s.editorBar}>
        <IconButton icon="arrow-left" label="Back to wiki" to="/notes/wiki" />
      </div>
      <h1 className={s.wikiTitle}>{shown}</h1>
      <div className={s.actions}>
        {existing ? (
          <Button variant="tonal" to={notePath(existing.id)}>Open note</Button>
        ) : (
          <Button icon="plus" to={`/notes/new?title=${encodeURIComponent(shown)}`}>Create note</Button>
        )}
      </div>
      <p className={s.muted}>{count === 0 ? 'Nothing links here yet.' : `Mentioned ${plural(count, 'time', 'times')}`}</p>
      <ul className={s.list} aria-label="Mentions">
        {topic?.mentions.map((m) => (
          <NoteCard key={`${m.noteId}-${m.start}`} id={m.noteId} title={index.note(m.noteId) ? displayTitle(index.note(m.noteId)!) : 'Note'} text={m.snippet} />
        ))}
      </ul>
    </div>
  );
}

/** A tag page: the notes carrying the tag or a tag nested below it, with the nested tags as chips. */
export function TagPage() {
  const { '*': splat = '' } = useParams();
  const tag = splat.replace(/^\/+|\/+$/g, '');
  const { index, loading } = useWikiIndex();
  if (loading) return <Spinner />;
  const notes = index.notesWithTag(tag);
  const children = index.childTags(tag);
  const parent = tag.includes('/') ? tag.slice(0, tag.lastIndexOf('/')) : null;
  return (
    <div className={s.wikiPage}>
      <div className={s.editorBar}>
        <IconButton icon="arrow-left" label={parent ? `Back to #${parent}` : 'Back to wiki'} to={parent ? tagPath(parent) : '/notes/wiki'} />
      </div>
      <h1 className={s.wikiTitle}>#{tag}</h1>
      {children.length > 0 && (
        <div className={s.chips} role="group" aria-label="Nested tags">
          {children.map((c) => (
            <Link key={c.key} to={tagPath(c.name)} className={s.noteCard} style={{ flex: 'none', padding: '6px 12px', borderRadius: 'var(--radius-pill)' }}>
              #{c.name} <span className={s.count}>{c.count}</span>
            </Link>
          ))}
        </div>
      )}
      <p className={s.muted}>{plural(notes.length, 'note', 'notes')}</p>
      {notes.length === 0 ? (
        <p className={s.muted}>No notes carry this tag.</p>
      ) : (
        <ul className={s.list} aria-label="Tagged notes" data-testid="tag-notes">
          {notes.map((n) => <NoteCard key={n.id} id={n.id} title={displayTitle(n)} text={preview(n.body, 120)} />)}
        </ul>
      )}
    </div>
  );
}
