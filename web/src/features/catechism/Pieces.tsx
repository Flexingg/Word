import { useEffect, useState, type ReactNode } from 'react';
import { doc, onSnapshot } from 'firebase/firestore';
import { useAuth } from '../../auth/AuthContext';
import { useUid } from '../../data';
import { db } from '../../firebase';
import { circleChanged, nextNumber, readCircleCatechism, toCircleFields, CAT_LIMITS, hasUpdate, type CatechismItem, type CircleCatechism } from '../../lib/catechism/model';
import type { Circle } from '../../lib/circles/model';
import { toast } from '../../lib/stores';
import { Button, Card, Sheet, Spinner } from '../../ui';
import { whoOf } from '../circles/api';
import { publishCatechism, setCatechismOfWeek } from '../circles/catechismApi';
import { useMyCircles } from '../circles/hooks';
import { useCards } from './hooks';
import { applyUpdate, saveCatechism, type CatechismDoc } from './ops';
import s from './catechism.module.css';

export const failToast = (what: string) => (e: unknown) => toast(`${what}: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });

// ---- details ----------------------------------------------------------------------------------------------------------

export function DetailsSheet({ open, onClose, initial, onSave, heading }: { open: boolean; onClose: () => void; initial: { title: string; description: string }; onSave: (v: { title: string; description: string }) => Promise<void>; heading: string }) {
  const [title, setTitle] = useState(initial.title);
  const [description, setDescription] = useState(initial.description);
  const [busy, setBusy] = useState(false);
  return (
    <Sheet open={open} onClose={onClose} title={heading}>
      <form
        className={s.form}
        onSubmit={(e) => {
          e.preventDefault();
          setBusy(true);
          onSave({ title: title.trim(), description: description.trim() }).then(onClose, failToast('Could not save')).finally(() => setBusy(false));
        }}
      >
        <label className={s.field}>
          Title
          <input className={s.input} value={title} maxLength={CAT_LIMITS.title} onChange={(e) => setTitle(e.target.value)} placeholder="Westminster Shorter Catechism" required />
        </label>
        <label className={s.field}>
          Description (optional)
          <textarea className={s.input} value={description} maxLength={CAT_LIMITS.description} onChange={(e) => setDescription(e.target.value)} />
        </label>
        <Button type="submit" loading={busy} disabled={!title.trim()}>
          Save
        </Button>
      </form>
    </Sheet>
  );
}

// ---- item editor ------------------------------------------------------------------------------------------------------

/** Adds or edits one question and answer. `item` undefined = a new one. */
export function ItemSheet({ open, onClose, item, items, onSave, onDelete }: { open: boolean; onClose: () => void; item: CatechismItem | undefined; items: readonly CatechismItem[]; onSave: (v: { n: number; q: string; a: string }) => Promise<void>; onDelete?: () => void }) {
  const [n, setN] = useState(String(item?.n ?? nextNumber(items)));
  const [q, setQ] = useState(item?.q ?? '');
  const [a, setA] = useState(item?.a ?? '');
  const [busy, setBusy] = useState(false);
  const num = Number.parseInt(n, 10);
  const clash = items.some((i) => i.n === num && i.id !== item?.id);
  return (
    <Sheet open={open} onClose={onClose} title={item ? `Edit Q${item.n}` : 'Add a question'} size="full">
      <form
        className={s.form}
        onSubmit={(e) => {
          e.preventDefault();
          setBusy(true);
          onSave({ n: num, q: q.trim(), a: a.trim() }).then(onClose, failToast('Could not save')).finally(() => setBusy(false));
        }}
      >
        <label className={s.field}>
          Number
          <input className={`${s.input} ${s.numberInput}`} inputMode="numeric" value={n} onChange={(e) => setN(e.target.value.replace(/\D/g, '').slice(0, 5))} required />
        </label>
        {clash && <p className={s.warn}>Another question already has this number. Both are kept; re-importing a file matches by number.</p>}
        <label className={s.field}>
          Question
          <input className={s.input} value={q} maxLength={CAT_LIMITS.question} onChange={(e) => setQ(e.target.value)} required />
        </label>
        <label className={s.field}>
          Answer (Markdown)
          <textarea className={s.input} value={a} maxLength={CAT_LIMITS.answer} onChange={(e) => setA(e.target.value)} rows={8} />
        </label>
        <p className={s.hint}>Write references like Rom 3:23 or Ps 73:25-26 in the answer: they become verse links and stay visible as hints while you memorize.</p>
        <div className={s.actions}>
          <Button type="submit" loading={busy} disabled={!q.trim() || !Number.isFinite(num)}>
            Save
          </Button>
          {item && onDelete && (
            <Button variant="danger" icon="trash" onClick={onDelete}>
              Delete
            </Button>
          )}
        </div>
      </form>
    </Sheet>
  );
}

// ---- circles: where is this catechism? --------------------------------------------------------------------------------

export interface Publication {
  circle: Circle;
  /** The id of the catechism doc in that circle that corresponds to mine. */
  docId: string;
  cc: CircleCatechism | null;
  loading: boolean;
}

/** The circle doc id for my catechism in a circle: the source id when I learned it there, else my own id. */
export const circleDocId = (cat: Pick<CatechismDoc, 'id' | 'source'>, cid: string): string => (cat.source?.circle === cid ? cat.source.id : cat.id);

/** For each of my circles: the circle catechism that corresponds to mine (live). */
export function usePublications(cat: Pick<CatechismDoc, 'id' | 'source'> | undefined): Publication[] {
  const circles = useMyCircles();
  const [docs, setDocs] = useState<Record<string, CircleCatechism | null>>({});
  const key = cat ? circles.data.map((c) => `${c.id}:${circleDocId(cat, c.id)}`).join(',') : '';
  useEffect(() => {
    if (!key) return;
    const unsubs = key.split(',').map((pair) => {
      const [cid, docId] = pair.split(':') as [string, string];
      return onSnapshot(
        doc(db, 'circles', cid, 'catechisms', docId),
        (snap) => setDocs((prev) => ({ ...prev, [pair]: snap.exists() ? readCircleCatechism(snap.id, snap.data({ serverTimestamps: 'estimate' })) : null })),
        () => setDocs((prev) => ({ ...prev, [pair]: null })),
      );
    });
    return () => unsubs.forEach((u) => u());
  }, [key]);
  if (!cat) return [];
  return circles.data.map((c) => {
    const docId = circleDocId(cat, c.id);
    const pair = `${c.id}:${docId}`;
    return { circle: c, docId, cc: docs[pair] ?? null, loading: !(pair in docs) };
  });
}

/** Publish (or update) a catechism in one of my circles. */
export function PublishSheet({ open, onClose, cat }: { open: boolean; onClose: () => void; cat: CatechismDoc }) {
  const { user } = useAuth();
  const pubs = usePublications(cat);
  const [busy, setBusy] = useState<string | null>(null);
  const publish = async (p: Publication) => {
    if (!user) return;
    setBusy(p.circle.id);
    try {
      const r = await publishCatechism(p.circle.id, whoOf(user), { id: p.docId, title: cat.title, description: cat.description, items: cat.items });
      // The publisher's own copy records where it was published (source), like a learned one; the first circle wins.
      if (!cat.source || (cat.source.circle === p.circle.id && cat.source.id === p.docId)) {
        saveCatechism(user.uid, cat.id, { title: cat.title, description: cat.description, items: cat.items, source: { circle: p.circle.id, id: p.docId, rev: r.rev } });
      }
      toast(r.changed ? (p.cc ? `Updated in ${p.circle.name}` : `Published to ${p.circle.name}`) : `${p.circle.name} is already up to date`, { kind: 'success' });
    } catch (e) {
      failToast(`Could not publish to ${p.circle.name}`)(e);
    } finally {
      setBusy(null);
    }
  };
  return (
    <Sheet open={open} onClose={onClose} title="Publish to a circle">
      <div className={s.form}>
        <p className={s.hint}>Members see it in the circle and can tap &quot;Learn this&quot; to copy it into their own catechisms. If you publish again after editing, they get an update prompt.</p>
        {pubs.length === 0 && <p className={s.muted}>You are not in a circle yet.</p>}
        <ul className={s.list}>
          {pubs.map((p) => {
            const mineToUpdate = p.cc ? p.cc.publishedBy === user?.uid || p.circle.owners.includes(user?.uid ?? '') : true;
            const changed = !p.cc || circleChanged(p.cc, toCircleFields(cat));
            let action: ReactNode;
            if (p.loading) action = <Spinner size={18} />;
            else if (!mineToUpdate) action = <span className={s.small}>Published by someone else</span>;
            else if (!changed) action = <span className={s.small}>Up to date</span>;
            else
              action = (
                <Button size="sm" variant="tonal" loading={busy === p.circle.id} onClick={() => void publish(p)}>
                  {p.cc ? 'Update' : 'Publish'}
                </Button>
              );
            return (
              <li key={p.circle.id}>
                <Card variant="surface" className={s.row} data-testid="publish-circle">
                  <span className={s.grow}>
                    <span className={s.title}>{p.circle.name}</span>
                    {p.cc && (
                      <span className={s.small} style={{ display: 'block' }}>
                        In the circle, version {p.cc.rev}
                      </span>
                    )}
                  </span>
                  {action}
                </Card>
              </li>
            );
          })}
        </ul>
      </div>
    </Sheet>
  );
}

/** Choose a circle where this catechism is published and make one of its questions the question of the week. */
export function WeekSheet({ open, onClose, cat, item }: { open: boolean; onClose: () => void; cat: CatechismDoc; item: CatechismItem }) {
  const { user } = useAuth();
  const pubs = usePublications(cat).filter((p) => p.cc);
  const [busy, setBusy] = useState<string | null>(null);
  const set = async (p: Publication) => {
    if (!user || !p.cc) return;
    // The circle's copy may carry another id for this item (when it was re-published from a different file).
    const inCircle = p.cc.items.find((i) => i.id === item.id) ?? p.cc.items.find((i) => i.n === item.n);
    if (!inCircle) return toast(`Q${item.n} is not in the published version yet. Update it in ${p.circle.name} first.`, { kind: 'error' });
    setBusy(p.circle.id);
    try {
      await setCatechismOfWeek(p.circle.id, whoOf(user), p.cc, inCircle);
      toast(`Question of the week set in ${p.circle.name}`, { kind: 'success' });
      onClose();
    } catch (e) {
      failToast('Could not set the question')(e);
    } finally {
      setBusy(null);
    }
  };
  return (
    <Sheet open={open} onClose={onClose} title={`Question of the week: Q${item.n}`}>
      <div className={s.form}>
        {pubs.length === 0 ? <p className={s.muted}>Publish this catechism to a circle first.</p> : <p className={s.hint}>Choose the circle that should see this question on its home screen and Today card.</p>}
        <ul className={s.list}>
          {pubs.map((p) => (
            <li key={p.circle.id}>
              <Card variant="surface" className={s.row}>
                <span className={`${s.grow} ${s.title}`}>{p.circle.name}</span>
                <Button size="sm" variant="tonal" loading={busy === p.circle.id} onClick={() => void set(p)}>
                  Set
                </Button>
              </Card>
            </li>
          ))}
        </ul>
      </div>
    </Sheet>
  );
}

// ---- "Catechism updated, apply?" ---------------------------------------------------------------------------------------

/** Shown when the circle holds a newer version than the one I learned. Applying keeps my review history. */
export function UpdatePrompt({ mine, cc, circleName }: { mine: CatechismDoc; cc: CircleCatechism; circleName?: string }) {
  const uid = useUid();
  const cards = useCards();
  const [busy, setBusy] = useState(false);
  if (!mine.source || !hasUpdate(mine, cc)) return null;
  const apply = async () => {
    setBusy(true);
    try {
      const r = applyUpdate(uid, mine, cc, mine.source!.circle, cards.docs);
      toast(`Updated: ${r.changed} changed, ${r.added} added, ${r.removed} removed`, { kind: 'success' });
    } catch (e) {
      failToast('Could not apply the update')(e);
    } finally {
      setBusy(false);
    }
  };
  return (
    <Card variant="gold" className={s.row} data-testid="catechism-update">
      <span className={s.grow}>
        <span className={s.title}>Catechism updated, apply?</span>
        <span className={s.small} style={{ display: 'block' }}>
          {circleName ? `${circleName} has a newer version of ${cc.title}.` : `There is a newer version of ${cc.title}.`} Your review history is kept.
        </span>
      </span>
      <Button size="sm" loading={busy} onClick={() => void apply()}>
        Apply
      </Button>
    </Card>
  );
}
