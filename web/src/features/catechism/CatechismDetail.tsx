import { useMemo, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { useUid } from '../../data';
import { dueCount, isNewCard, statusLabel } from '../../lib/catechism/cards';
import { exportCatechismMarkdown, exportFileName, mergeImport, parseCatechismMarkdown } from '../../lib/catechism/markdown';
import { MAX_DOC_BYTES, docBytes, isMemorized, sortedItems, type CatechismItem } from '../../lib/catechism/model';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, IconButton, PageHeader, Spinner, SyncBadge } from '../../ui';
import { useCircleCatechisms } from '../circles/hooks';
import { useMyCircles } from '../circles/hooks';
import { AnswerView } from './AnswerView';
import { downloadText, readTextFile } from './files';
import { useCards, useCatechism } from './hooks';
import { cardsByItem, deleteCatechism, ensureCards, removeCardsOf, saveCatechism, type CatechismDoc } from './ops';
import { DetailsSheet, ItemSheet, PublishSheet, UpdatePrompt, WeekSheet, failToast } from './Pieces';
import s from './catechism.module.css';

function SourceUpdate({ cat }: { cat: CatechismDoc }) {
  const src = cat.source;
  const circles = useMyCircles();
  const list = useCircleCatechisms(src?.circle);
  if (!src) return null;
  const cc = list.data.find((c) => c.id === src.id);
  if (!cc) return null;
  return <UpdatePrompt mine={cat} cc={cc} circleName={circles.data.find((c) => c.id === src.circle)?.name} />;
}

/** /catechism/:id */
export default function CatechismDetail() {
  const { id } = useParams();
  const uid = useUid();
  const navigate = useNavigate();
  const { cat, loading } = useCatechism(id);
  const cards = useCards();
  const fileInput = useRef<HTMLInputElement>(null);
  const [editing, setEditing] = useState<{ item?: CatechismItem } | null>(null);
  const [details, setDetails] = useState(false);
  const [publish, setPublish] = useState(false);
  const [week, setWeek] = useState<CatechismItem | null>(null);
  const items = useMemo(() => sortedItems(cat?.items ?? []), [cat?.items]);
  const byItem = useMemo(() => (cat ? cardsByItem(cards.docs, cat.id) : new Map()), [cards.docs, cat]);

  if (loading) {
    return (
      <div className={s.center}>
        <Spinner />
      </div>
    );
  }
  if (!cat) {
    return <EmptyState icon="read" title="Catechism not found" description="It may have been deleted on another device." action={<Button to="/catechism">All catechisms</Button>} />;
  }
  const now = Date.now();
  const due = dueCount(cards.docs, now, cat.id);
  const withoutCard = items.filter((i) => !byItem.has(i.id));
  const memorizing = byItem.size > 0;

  const save = (next: { title?: string; description?: string; items?: CatechismItem[] }) => {
    const data = { title: next.title ?? cat.title, description: next.description ?? cat.description, items: next.items ?? cat.items, ...(cat.source ? { source: cat.source } : {}) };
    if (docBytes(data) > MAX_DOC_BYTES) throw new Error('This catechism is too large to sync (over 250 KB).');
    saveCatechism(uid, cat.id, data);
  };

  const saveItem = async (item: CatechismItem | undefined, v: { n: number; q: string; a: string }) => {
    if (item) {
      save({ items: cat.items.map((i) => (i.id === item.id ? { ...i, ...v } : i)) });
    } else {
      const created: CatechismItem = { id: crypto.randomUUID(), ...v };
      save({ items: [...cat.items, created] });
      // Someone memorizing this catechism gets the new question in their deck.
      if (memorizing) ensureCards(uid, cat.id, [created], []);
    }
  };

  const deleteItem = async (item: CatechismItem) => {
    if (!window.confirm(`Delete Q${item.n}? Its memory card and review history go too.`)) return;
    try {
      save({ items: cat.items.filter((i) => i.id !== item.id) });
      removeCardsOf(uid, cat.id, new Set([item.id]), cards.docs);
      setEditing(null);
    } catch (e) {
      failToast('Could not delete')(e);
    }
  };

  const memorizeAll = () => {
    const created = ensureCards(uid, cat.id, items, cards.docs);
    toast(`${created} ${created === 1 ? 'card' : 'cards'} added to your memory deck`, { kind: 'success' });
  };

  const remove = () => {
    if (!window.confirm(`Delete "${cat.title}"? Its memory cards and review history are deleted too. Circles keep their own copy.`)) return;
    try {
      deleteCatechism(uid, cat.id, cards.docs);
      navigate('/catechism', { replace: true });
    } catch (e) {
      failToast('Could not delete')(e);
    }
  };

  const reimport = async (file: File) => {
    try {
      const parsed = parseCatechismMarkdown(await readTextFile(file));
      if (parsed.found === 0) return toast('No questions found in that file.', { kind: 'error' });
      const merged = mergeImport(cat.items, parsed.items, () => crypto.randomUUID());
      const addedItems = merged.items.filter((i) => !cat.items.some((o) => o.id === i.id));
      save({ ...(parsed.title ? { title: parsed.title } : {}), ...(parsed.description ? { description: parsed.description } : {}), items: merged.items });
      if (memorizing && addedItems.length > 0) ensureCards(uid, cat.id, addedItems, []);
      toast(`${merged.updated} updated, ${merged.added} added, ${merged.unchanged} unchanged`, { kind: 'success' });
    } catch (e) {
      failToast('Could not import')(e);
    }
  };

  return (
    <div className={s.page}>
      <PageHeader
        title={cat.title}
        subtitle={`${items.length} ${items.length === 1 ? 'question' : 'questions'}${memorizing ? ` · ${due} due` : ''}`}
        actions={
          <>
            <IconButton icon="arrow-left" label="All catechisms" to="/catechism" />
            <IconButton icon="edit" label="Edit title and description" onClick={() => setDetails(true)} />
          </>
        }
      />
      {cat.description && <AnswerDescription md={cat.description} />}
      <SourceUpdate cat={cat} />

      <div className={s.actions}>
        <Button size="sm" icon="play" to={`/catechism/${cat.id}/recite`} disabled={items.length === 0} data-testid="recite">
          Recite
        </Button>
        <Button size="sm" variant="tonal" icon="sparkle" to={`/catechism/review?c=${cat.id}`} disabled={!memorizing}>
          {due > 0 ? `Review (${due} due)` : 'Review'}
        </Button>
        {withoutCard.length > 0 && (
          <Button size="sm" variant="tonal" icon="plus" onClick={memorizeAll} data-testid="memorize-all">
            {memorizing ? `Add ${withoutCard.length} to memory` : 'Memorize all'}
          </Button>
        )}
        <Button size="sm" variant="tonal" icon="share" onClick={() => setPublish(true)} data-testid="publish">
          Publish to a circle
        </Button>
      </div>
      <div className={s.actions}>
        <Button size="sm" variant="ghost" icon="download" onClick={() => downloadText(exportFileName(cat.title), exportCatechismMarkdown({ title: cat.title, description: cat.description, items }))} data-testid="export">
          Export Markdown
        </Button>
        <Button size="sm" variant="ghost" icon="refresh" onClick={() => fileInput.current?.click()}>
          Re-import Markdown
        </Button>
        <input
          ref={fileInput}
          type="file"
          accept=".md,.markdown,.txt,text/markdown,text/plain"
          className={s.hidden}
          aria-label="Re-import this catechism from a Markdown file"
          data-testid="reimport-file"
          onChange={(e) => {
            const f = e.target.files?.[0];
            e.target.value = '';
            if (f) void reimport(f);
          }}
        />
        <Button size="sm" variant="ghost" icon="trash" onClick={remove}>
          Delete
        </Button>
      </div>

      <section className={s.section} aria-label="Questions">
        <div className={s.sectionHead}>
          <h2 className={s.sectionTitle}>Questions</h2>
          <Button size="sm" icon="plus" variant="tonal" onClick={() => setEditing({})} data-testid="add-item">
            Add
          </Button>
        </div>
        {items.length === 0 ? (
          <p className={s.muted}>No questions yet. Add one, or import a Markdown file.</p>
        ) : (
          <ul className={s.list}>
            {items.map((i) => {
              const card = byItem.get(i.id);
              return (
                <li key={i.id}>
                  <Card variant="surface" className={s.item} data-testid="catechism-item">
                    <div className={s.itemHead}>
                      <span className={s.qNum}>Q{i.n}.</span>
                      <span className={s.q}>{i.q}</span>
                      <span className={s.itemTools}>
                        <IconButton icon="star" label={`Make Q${i.n} the question of the week`} size="sm" onClick={() => setWeek(i)} />
                        <IconButton icon="edit" label={`Edit Q${i.n}`} size="sm" onClick={() => setEditing({ item: i })} />
                      </span>
                    </div>
                    <AnswerView md={i.a} />
                    <div className={s.actions}>
                      {card ? (
                        <span className={s.badge}>{isMemorized(card) ? 'Memorized' : statusLabel(card, now)}</span>
                      ) : (
                        <Button size="sm" variant="ghost" icon="plus" onClick={() => ensureCards(uid, cat.id, [i], cards.docs)}>
                          Memorize
                        </Button>
                      )}
                      {card && isNewCard(card) && <span className={s.small}>Not started</span>}
                    </div>
                  </Card>
                </li>
              );
            })}
          </ul>
        )}
      </section>

      <SyncBadge fromCache={cards.fromCache} hasPendingWrites={cat.pending} />
      {details && <DetailsSheet open heading="Edit catechism" onClose={() => setDetails(false)} initial={cat} onSave={async (v) => save(v)} />}
      {editing && (
        <ItemSheet
          open
          onClose={() => setEditing(null)}
          item={editing.item}
          items={cat.items}
          onSave={(v) => saveItem(editing.item, v)}
          {...(editing.item ? { onDelete: () => void deleteItem(editing.item!) } : {})}
        />
      )}
      {publish && <PublishSheet open onClose={() => setPublish(false)} cat={cat} />}
      {week && <WeekSheet open onClose={() => setWeek(null)} cat={cat} item={week} />}
    </div>
  );
}

function AnswerDescription({ md }: { md: string }) {
  return <AnswerView md={md} />;
}
