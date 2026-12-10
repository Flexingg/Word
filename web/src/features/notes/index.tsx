import { Navigate, Route, Routes, useMatch } from 'react-router';
import { EmptyState } from '../../ui';
import { useIsLarge } from '../../lib/layout';
import { NoteEditor } from './NoteEditor';
import { NotesList } from './NotesList';
import { GraphPage } from './GraphPage';
import { TagPage, TopicPage, WikiHome } from './WikiPages';
import s from './notes.module.css';

/**
 * Notes, mounted at `/notes/*`:
 *   index                    list with search, filters, tags, timeline and export
 *   new?kind=&anchorStart=&anchorEnd=&day=&planId=&planDay=   a new note (stored once it has content)
 *   :id                      open and edit a note (the reader links here after creating a verse note)
 *   wiki, wiki/topic/:name, wiki/tag/*   the wiki home, a topic page, a (nested) tag page
 *   graph, graph/:id         the link graph of all notes, or the neighbourhood of one note
 *
 * On large screens (>= 1100px) the list and the open note sit side by side: the same routes, the list stays mounted on
 * the left and the editor (or an empty state) fills the right. On narrower screens each route is a full page.
 */
export default function NotesRoutes() {
  const large = useIsLarge();
  const open = useMatch('/notes/:id');
  const onWiki = useMatch('/notes/wiki/*');
  const onGraph = useMatch('/notes/graph/*');
  const wikiPage = onWiki ?? onGraph;
  // The wiki and graph pages are full pages at every width; only the list/editor routes split on large screens.
  if (!large || wikiPage) {
    return (
      <Routes>
        <Route index element={<NotesList />} />
        <Route path="wiki" element={<WikiHome />} />
        <Route path="wiki/topic/:name" element={<TopicPage />} />
        <Route path="wiki/tag/*" element={<TagPage />} />
        <Route path="graph" element={<GraphPage />} />
        <Route path="graph/:id" element={<GraphPage />} />
        <Route path="new" element={<NoteEditor />} />
        <Route path=":id" element={<NoteEditor />} />
        <Route path="*" element={<Navigate to="/notes" replace />} />
      </Routes>
    );
  }
  const selected = open?.params.id && open.params.id !== 'new' ? open.params.id : undefined;
  return (
    <div className={s.split} data-testid="notes-split">
      <aside className={s.splitList} aria-label="All notes">
        <NotesList selectedId={selected} />
      </aside>
      <section className={s.splitDetail} aria-label="Open note">
        <Routes>
          <Route index element={<EmptyState icon="notes" title="Select a note" description="Pick a note on the left, or start a new one." />} />
          <Route path="new" element={<NoteEditor />} />
          <Route path=":id" element={<NoteEditor />} />
          <Route path="*" element={<Navigate to="/notes" replace />} />
        </Routes>
      </section>
    </div>
  );
}
