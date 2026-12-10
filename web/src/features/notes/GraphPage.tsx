import { useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { Chip, EmptyState, IconButton, PageHeader, Spinner } from '../../ui';
import { readPath } from '../../lib/bible';
import type { GraphNode } from '../../lib/notes/wikiGraph';
import { GraphCanvas, KIND_NAME, NODE_COLOR } from './GraphCanvas';
import { buildGraph, notePath, tagPath, topicPath, useWikiIndex } from './useWiki';
import s from './notes.module.css';

function pathOf(n: GraphNode): string {
  switch (n.kind) {
    case 'note':
      return notePath(n.ref);
    case 'topic':
      return topicPath(n.label);
    case 'tag':
      return tagPath(n.label.replace(/^#/, ''));
    case 'book':
      return readPath({ book: Number(n.ref), chapter: 1 });
  }
}

/** The graph of the whole wiki (`/notes/graph`) or of the neighbourhood of one note (`/notes/graph/:id`). */
export function GraphPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const { index, loading } = useWikiIndex();
  const [books, setBooks] = useState(false);
  const [orphans, setOrphans] = useState(false);
  const [depth, setDepth] = useState(1);
  const [listOpen, setListOpen] = useState(false);
  const local = id !== undefined;
  const graph = useMemo(() => buildGraph(index, { books, orphans, centerId: id, depth }), [index, books, orphans, id, depth]);
  const centerNote = id ? index.note(id) : undefined;
  const sorted = useMemo(() => [...graph.nodes].sort((a, b) => b.degree - a.degree || a.label.localeCompare(b.label)), [graph]);

  return (
    <div className={s.graphPage}>
      <PageHeader
        title={local ? 'Local graph' : 'Graph'}
        subtitle={local ? centerNote?.title.trim() || 'This note and what it connects to' : 'Notes, topics and tags, connected by links'}
        actions={<IconButton icon="arrow-left" label={local ? 'Back to note' : 'Back to wiki'} to={local ? `/notes/${id}` : '/notes/wiki'} />}
      />
      <div className={s.chips} role="group" aria-label="Graph options">
        {local ? (
          <>
            <Chip selected={depth === 1} onClick={() => setDepth(1)}>1 hop</Chip>
            <Chip selected={depth === 2} onClick={() => setDepth(2)}>2 hops</Chip>
          </>
        ) : (
          <Chip selected={orphans} onClick={() => setOrphans(!orphans)}>Unlinked notes</Chip>
        )}
        <Chip selected={books} onClick={() => setBooks(!books)}>Verses by book</Chip>
      </div>
      {loading ? (
        <Spinner />
      ) : graph.nodes.length === 0 ? (
        <EmptyState
          icon="share"
          title="Nothing to show yet"
          description={local ? 'Nothing links to or from this note yet.' : 'Link notes with [[ ]] or tag them with #.'}
        />
      ) : (
        <>
          <GraphCanvas graph={graph} centerId={local ? `n:${id}` : undefined} onOpen={(n) => navigate(pathOf(n))} />
          <div className={s.legend} aria-hidden="true">
            {(Object.keys(NODE_COLOR) as (keyof typeof NODE_COLOR)[]).map((k) => (
              <span key={k}>
                <i style={{ background: `var(${NODE_COLOR[k]})` }} />
                {KIND_NAME[k]}
              </span>
            ))}
          </div>
          <details className={s.fallback} onToggle={(e) => setListOpen(e.currentTarget.open)}>
            <summary>List view ({graph.nodes.length} items)</summary>
            {listOpen && (
              <ul aria-label="Graph items">
                {sorted.map((n) => (
                  <li key={n.id}>
                    <Link to={pathOf(n)}>{n.label}</Link> <span className={s.hint}>{KIND_NAME[n.kind]} · {n.degree}</span>
                  </li>
                ))}
              </ul>
            )}
          </details>
        </>
      )}
    </div>
  );
}
