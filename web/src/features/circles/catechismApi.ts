/** Firestore operations for circle catechisms (docs/catechism.md, "Cloud: circles"). No React in this file. */
import { collection, deleteDoc, doc, getDocs, serverTimestamp, writeBatch } from 'firebase/firestore';
import { db } from '../../firebase';
import { catechismSummaries, circleChanged, clipCatechism, toCircleFields, type CatechismItem, type CircleCatechism } from '../../lib/catechism/model';
import { ellipsize, LIMITS } from '../../lib/circles/model';
import { circleRef, type Who } from './api';

const catRef = (cid: string, catId: string) => doc(db, 'circles', cid, 'catechisms', catId);
const activityRef = (cid: string) => doc(collection(db, 'circles', cid, 'activity'));

export interface PublishInput {
  /** The personal catechism's id: it doubles as the circle doc id, so the publisher can update the same doc later. */
  id: string;
  title: string;
  description: string;
  items: readonly CatechismItem[];
}

/**
 * Publishes a catechism to a circle. The first publish creates the doc (rev 1) and writes a `catechism` activity; publishing
 * again updates it (rev + 1) and writes an activity only when something changed. Returns the rev now in the circle.
 */
export async function publishCatechism(cid: string, me: Who, input: PublishInput, existing: CircleCatechism | undefined): Promise<number> {
  const fields = toCircleFields(input);
  const batch = writeBatch(db);
  let rev: number;
  let activity = true;
  if (!existing) {
    rev = 1;
    batch.set(catRef(cid, input.id), { ...fields, rev, publishedBy: me.uid, publishedByName: me.name, created: serverTimestamp(), updated: serverTimestamp() });
  } else {
    activity = circleChanged(existing, fields);
    rev = activity ? existing.rev + 1 : existing.rev;
    if (!activity) return rev;
    batch.update(catRef(cid, input.id), { ...fields, rev, updated: serverTimestamp() });
  }
  if (activity) {
    const summary = existing ? catechismSummaries.updated(me.name, fields.title) : catechismSummaries.shared(me.name, fields.title);
    batch.set(activityRef(cid), {
      type: 'catechism',
      uid: me.uid,
      name: me.name,
      ref: `circles/${cid}/catechisms/${input.id}`,
      summary: ellipsize(summary, LIMITS.summary),
      reactions: {},
      at: serverTimestamp(),
    });
  }
  await batch.commit();
  return rev;
}

/** The publisher or an owner removes a catechism from the circle (members keep their own copies). */
export const deleteCircleCatechism = (cid: string, catId: string) => deleteDoc(catRef(cid, catId));

/** Question of the week: a snapshot of the question on the circle doc, plus a `catechismOfWeek` activity. */
export async function setCatechismOfWeek(cid: string, me: Who, cc: Pick<CircleCatechism, 'id'>, item: CatechismItem): Promise<void> {
  const q = clipCatechism({ title: '', description: '', items: [item] }).items[0]!.q;
  const batch = writeBatch(db);
  batch.update(circleRef(cid), {
    catechismOfWeek: { catechismId: cc.id, itemId: item.id, n: item.n, q, setBy: me.uid, at: serverTimestamp() },
    updated: serverTimestamp(),
  });
  batch.set(activityRef(cid), {
    type: 'catechismOfWeek',
    uid: me.uid,
    name: me.name,
    ref: `circles/${cid}/catechisms/${cc.id}`,
    summary: ellipsize(catechismSummaries.questionOfWeek(me.name, item.n, q), LIMITS.summary),
    reactions: {},
    at: serverTimestamp(),
  });
  await batch.commit();
}

/** One-off read of a circle's catechism ids (for tests and clean-up). */
export async function listCircleCatechismIds(cid: string): Promise<string[]> {
  return (await getDocs(collection(db, 'circles', cid, 'catechisms'))).docs.map((d) => d.id);
}
