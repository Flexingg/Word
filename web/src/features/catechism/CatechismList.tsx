import { useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { useUid } from '../../data';
import { dueCount, isNewCard } from '../../lib/catechism/cards';
import { isMemorized } from '../../lib/catechism/model';
import { parseCatechismMarkdown } from '../../lib/catechism/markdown';
import { docBytes, MAX_DOC_BYTES } from '../../lib/catechism/model';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, PageHeader, Spinner, SyncBadge } from '../../ui';
import { readTextFile } from './files';
import { useCards, useCatechisms } from './hooks';
import { createCatechism, cardsByItem } from './ops';
import { DetailsSheet, failToast } from './Pieces';
import s from './catechism.module.css';

/** /catechism */
export default function CatechismList() {
  const uid = useUid();
  const navigate = useNavigate();
  const cats = useCatechisms();
  const cards = useCards();
  const [creating, setCreating] = useState(false);
  const fileInput = useRef<HTMLInputElement>(null);
  const now = Date.now();
  const totalDue = dueCount(cards.docs, now);

  const importFile = async (file: File) => {
    try {
      const parsed = parseCatechismMarkdown(await readTextFile(file));
      if (parsed.found === 0) return toast('No questions found. Questions start with a line like "## 1. What is...?"', { kind: 'error' });
      const title = parsed.title || file.name.replace(/\.[^.]+$/, '') || 'Imported catechism';
      const data = { title, description: parsed.description, items: parsed.items.map((i) => ({ id: crypto.randomUUID(), ...i })) };
      if (docBytes(data) > MAX_DOC_BYTES) return toast('This catechism is too large to sync (over 250 KB). Split it into two files.', { kind: 'error' });
      const id = createCatechism(uid, data);
      toast(`Imported ${parsed.found} ${parsed.found === 1 ? 'question' : 'questions'}${parsed.warnings.length ? `. ${parsed.warnings[0]}` : ''}`, { kind: 'success' });
      navigate(`/catechism/${id}`);
    } catch (e) {
      failToast('Could not import')(e);
    }
  };

  return (
    <div className={s.page}>
      <PageHeader
        title="Catechisms"
        subtitle="Write them, memorize them, share them"
        actions={
          <Button size="sm" icon="plus" onClick={() => setCreating(true)}>
            New
          </Button>
        }
      />
      <div className={s.actions}>
        <Button size="sm" variant="tonal" icon="sparkle" to="/catechism/review" data-testid="start-review">
          {totalDue > 0 ? `Review (${totalDue} due)` : 'Review'}
        </Button>
        <Button size="sm" variant="tonal" icon="download" onClick={() => fileInput.current?.click()}>
          Import Markdown
        </Button>
        <input
          ref={fileInput}
          type="file"
          accept=".md,.markdown,.txt,text/markdown,text/plain"
          className={s.hidden}
          aria-label="Import a catechism from a Markdown file"
          data-testid="import-file"
          onChange={(e) => {
            const f = e.target.files?.[0];
            e.target.value = '';
            if (f) void importFile(f);
          }}
        />
      </div>

      {cats.loading ? (
        <div className={s.center}>
          <Spinner />
        </div>
      ) : cats.docs.length === 0 ? (
        <EmptyState
          icon="read"
          title="No catechisms yet"
          description="Create one, import a Markdown file, or learn one a circle shared with you."
          action={
            <Button icon="plus" onClick={() => setCreating(true)}>
              New catechism
            </Button>
          }
        />
      ) : (
        <ul className={s.list} aria-label="Your catechisms">
          {cats.docs.map((c) => {
            const mine = cardsByItem(cards.docs, c.id);
            const memorized = [...mine.values()].filter(isMemorized).length;
            const due = dueCount(cards.docs, now, c.id);
            const fresh = [...mine.values()].filter(isNewCard).length;
            return (
              <li key={c.id}>
                <Card variant="surface" to={`/catechism/${c.id}`} data-testid="catechism-card">
                  <span className={s.row}>
                    <span className={s.grow}>
                      <span className={s.title}>{c.title}</span>
                      <span className={s.muted} style={{ display: 'block' }}>
                        {c.items.length} {c.items.length === 1 ? 'question' : 'questions'}
                        {mine.size > 0 ? ` · ${memorized} memorized · ${due} due${fresh ? ` · ${fresh} new` : ''}` : ''}
                      </span>
                    </span>
                    {c.source && <span className={s.badge}>From a circle</span>}
                  </span>
                </Card>
              </li>
            );
          })}
        </ul>
      )}
      <SyncBadge fromCache={cats.fromCache} hasPendingWrites={cats.hasPendingWrites} />
      {creating && (
        <DetailsSheet
          open
          heading="New catechism"
          onClose={() => setCreating(false)}
          initial={{ title: '', description: '' }}
          onSave={async (v) => {
            navigate(`/catechism/${createCatechism(uid, { ...v, items: [] })}`);
          }}
        />
      )}
    </div>
  );
}
