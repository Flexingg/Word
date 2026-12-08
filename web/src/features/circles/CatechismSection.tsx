import { useMemo, useState } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { useCollection, useUid } from '../../data';
import { personalFor, hasUpdate, progressText, sortedItems, type CircleCatechism } from '../../lib/catechism/model';
import type { Circle, Member, MemberProgress } from '../../lib/circles/model';
import { toast } from '../../lib/stores';
import { Button, Card, IconButton, Spinner } from '../../ui';
import { learnCatechism } from '../catechism/ops';
import { UpdatePrompt, failToast } from '../catechism/Pieces';
import { whoOf } from './api';
import { deleteCircleCatechism, setCatechismOfWeek } from './catechismApi';
import s from './circles.module.css';

/** The question of the week: a snapshot on the circle doc, and a form to set another one from the circle's catechisms. */
export function QuestionOfWeekCard({ circle, catechisms }: { circle: Circle; catechisms: readonly CircleCatechism[] }) {
  const { user } = useAuth();
  const mine = useCollection('catechisms');
  const qow = circle.catechismOfWeek;
  const [catId, setCatId] = useState('');
  const [itemId, setItemId] = useState('');
  const [busy, setBusy] = useState(false);
  const cc = catechisms.find((c) => c.id === (catId || catechisms[0]?.id));
  const items = useMemo(() => sortedItems(cc?.items ?? []), [cc]);
  const learned = qow ? personalFor(mine.docs, circle.id, { id: qow.catechismId }) : undefined;

  const set = async () => {
    const item = items.find((i) => i.id === itemId) ?? items[0];
    if (!user || !cc || !item) return;
    setBusy(true);
    try {
      await setCatechismOfWeek(circle.id, whoOf(user), cc, item);
    } catch (e) {
      failToast('Could not set the question')(e);
    } finally {
      setBusy(false);
    }
  };

  if (!qow && catechisms.length === 0) return null;
  return (
    <Card variant="gold" className={s.vow} data-testid="catechism-of-week">
      <h2 className={s.sectionTitle}>Question of the week</h2>
      {qow ? (
        <p className={s.title} data-testid="qow-text">
          Q{qow.n}. {qow.q}
        </p>
      ) : (
        <span className={s.muted}>No question yet. Pick one below.</span>
      )}
      {qow && learned && (
        <Button size="sm" variant="tonal" to={`/catechism/${learned.id}`}>
          Open in my catechism
        </Button>
      )}
      {catechisms.length > 0 && (
        <form
          className={s.section}
          onSubmit={(e) => {
            e.preventDefault();
            void set();
          }}
        >
          <div className={s.inline}>
            <select className={s.input} aria-label="Catechism" value={cc?.id ?? ''} onChange={(e) => { setCatId(e.target.value); setItemId(''); }}>
              {catechisms.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.title}
                </option>
              ))}
            </select>
          </div>
          <div className={s.inline}>
            <select className={s.input} aria-label="Question" value={itemId || items[0]?.id || ''} onChange={(e) => setItemId(e.target.value)}>
              {items.map((i) => (
                <option key={i.id} value={i.id}>
                  Q{i.n}. {i.q.length > 70 ? `${i.q.slice(0, 69)}…` : i.q}
                </option>
              ))}
            </select>
            <Button type="submit" size="sm" variant="tonal" loading={busy} disabled={items.length === 0}>
              Set
            </Button>
          </div>
        </form>
      )}
    </Card>
  );
}

function CatechismRow({ circle, cc, myUid, owner }: { circle: Circle; cc: CircleCatechism; myUid: string; owner: boolean }) {
  const uid = useUid();
  const mine = useCollection('catechisms');
  const [busy, setBusy] = useState(false);
  const copy = personalFor(mine.docs, circle.id, cc);
  const canRemove = cc.publishedBy === myUid || owner;
  const learn = () => {
    setBusy(true);
    try {
      learnCatechism(uid, cc, circle.id);
      toast(`Learning ${cc.title}`, { kind: 'success' });
    } finally {
      setBusy(false);
    }
  };
  const remove = () => {
    if (window.confirm(`Remove "${cc.title}" from ${circle.name}? Members who learned it keep their copies.`)) deleteCircleCatechism(circle.id, cc.id).catch(failToast('Could not remove'));
  };
  return (
    <li>
      <Card variant="surface" className={s.activity} data-testid="circle-catechism">
        <span className={s.row}>
          <span className={s.grow}>
            <span className={s.title}>{cc.title}</span>
            <span className={s.muted} style={{ display: 'block' }}>
              {cc.items.length} {cc.items.length === 1 ? 'question' : 'questions'} · shared by {cc.publishedByName || 'a member'}
            </span>
          </span>
          {copy ? (
            <Button size="sm" variant="tonal" to={`/catechism/${copy.id}`}>
              {cc.publishedBy === myUid ? 'Yours' : 'Open'}
            </Button>
          ) : (
            <Button size="sm" loading={busy} onClick={learn} data-testid="learn-this">
              Learn this
            </Button>
          )}
          {canRemove && (
            <IconButton icon="trash" size="sm" label={`Remove ${cc.title} from the circle`} onClick={remove} />
          )}
        </span>
        {copy && copy.source && hasUpdate(copy, cc) && <UpdatePrompt mine={copy} cc={cc} circleName={circle.name} />}
      </Card>
    </li>
  );
}

/** The circle's published catechisms: "Learn this", and the update prompt for the ones I already learned. */
export function CatechismSection({ circle, catechisms, loading }: { circle: Circle; catechisms: readonly CircleCatechism[]; loading: boolean }) {
  const { user } = useAuth();
  if (!user) return null;
  const owner = circle.owners.includes(user.uid);
  return (
    <section className={s.section} aria-label="Catechisms">
      <div className={s.sectionHead}>
        <h2 className={s.sectionTitle}>Catechisms</h2>
        <Button size="sm" variant="tonal" icon="read" to="/catechism">
          My catechisms
        </Button>
      </div>
      {loading ? (
        <Spinner />
      ) : catechisms.length === 0 ? (
        <p className={s.muted}>Nothing shared yet. Open one of your catechisms and choose &quot;Publish to a circle&quot;.</p>
      ) : (
        <ul className={s.list}>
          {catechisms.map((cc) => (
            <CatechismRow key={cc.id} circle={circle} cc={cc} myUid={user.uid} owner={owner} />
          ))}
        </ul>
      )}
    </section>
  );
}

/** "Westminster: 12 of 107 memorized" lines of a member's progress (only while they share memory). */
export function catechismProgressLines(member: Member, p: MemberProgress | undefined, catechisms: readonly CircleCatechism[]): string[] {
  if (!member.shares.memory || !p?.catechisms) return [];
  return catechisms.flatMap((cc) => {
    const n = p.catechisms?.[cc.id];
    return n && n > 0 ? [`${cc.title}: ${progressText(n, cc.items.length)}`] : [];
  });
}

