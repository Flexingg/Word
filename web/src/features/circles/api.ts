/** Firestore operations for Circles. Paths and fields follow docs/circles-schema.md exactly. No React in this file. */
import {
  Timestamp,
  addDoc,
  arrayRemove,
  arrayUnion,
  collection,
  deleteDoc,
  deleteField,
  doc,
  getDoc,
  getDocs,
  increment,
  limit,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import { db } from '../../firebase';
import { generateToken, inviteExpiry, inviteUsable } from '../../lib/circles/links';
import {
  CLEANUP_BATCH,
  LIMITS,
  activityCutoff,
  clip,
  defaultShares,
  localDay,
  summaries,
  toMs,
  type ActivityType,
  type CircleKind,
  type CirclePrayer,
  type Circle,
  type ProgressPayload,
  type Shares,
} from '../../lib/circles/model';

export interface Who {
  uid: string;
  name: string;
  photoUrl: string | null;
}

export const whoOf = (u: { uid: string; displayName: string | null; email: string | null; photoURL: string | null }): Who => ({
  uid: u.uid,
  name: clip(u.displayName || u.email?.split('@')[0] || 'Member', LIMITS.displayName),
  photoUrl: u.photoURL && u.photoURL.length <= 500 ? u.photoURL : null,
});

export const circleRef = (cid: string) => doc(db, 'circles', cid);
const sub = (cid: string, name: string) => collection(db, 'circles', cid, name);

// ---- circles ----------------------------------------------------------------------------------------------------------

/** Creates the circle and the creator's member doc in one batch. Returns the new circle id. */
export async function createCircle(me: Who, name: string, kind: CircleKind, shareEverything: boolean): Promise<string> {
  const ref = doc(collection(db, 'circles'));
  const batch = writeBatch(db);
  batch.set(ref, {
    name: clip(name, LIMITS.circleName),
    kind,
    owners: [me.uid],
    members: [me.uid],
    created: serverTimestamp(),
    updated: serverTimestamp(),
  });
  batch.set(doc(ref, 'members', me.uid), {
    displayName: me.name,
    photoUrl: me.photoUrl,
    shares: defaultShares(kind === 'couple' && shareEverything),
    joined: serverTimestamp(),
  });
  await batch.commit();
  return ref.id;
}

export const renameCircle = (cid: string, name: string) => updateDoc(circleRef(cid), { name: clip(name, LIMITS.circleName), updated: serverTimestamp() });

/** Owner removes another member (their member doc and their entry in `members`). */
export async function removeMember(cid: string, uid: string): Promise<void> {
  const batch = writeBatch(db);
  batch.delete(doc(db, 'circles', cid, 'members', uid));
  batch.delete(doc(db, 'circles', cid, 'progress', uid));
  batch.delete(doc(db, 'circles', cid, 'highlights', uid));
  batch.update(circleRef(cid), { members: arrayRemove(uid), updated: serverTimestamp() });
  await batch.commit();
}

/** Owner promotes or demotes a member (`owners` stays a subset of `members`). */
export const setOwner = (cid: string, uid: string, owner: boolean) =>
  updateDoc(circleRef(cid), { owners: owner ? arrayUnion(uid) : arrayRemove(uid), updated: serverTimestamp() });

/**
 * Leaves a circle: removes my member, progress and highlights docs and my entry in `members` (and `owners`).
 * When I am the last member the circle and its subcollections are deleted instead.
 */
export async function leaveCircle(circle: Circle, uid: string): Promise<void> {
  if (circle.members.length <= 1 && circle.members[0] === uid) {
    await deleteCircleDeep(circle.id, uid);
    return;
  }
  const batch = writeBatch(db);
  batch.delete(doc(db, 'circles', circle.id, 'progress', uid));
  batch.delete(doc(db, 'circles', circle.id, 'highlights', uid));
  batch.delete(doc(db, 'circles', circle.id, 'members', uid));
  batch.update(circleRef(circle.id), {
    members: arrayRemove(uid),
    ...(circle.owners.includes(uid) ? { owners: arrayRemove(uid) } : {}),
    updated: serverTimestamp(),
  });
  await batch.commit();
}

async function deleteAll(refs: { path: string }[], remove: (path: string) => Promise<void>) {
  for (const r of refs) await remove(r.path);
}

/** Last member out: delete every subcollection (the rules need the caller to still be a member), then the circle. */
async function deleteCircleDeep(cid: string, me: string): Promise<void> {
  const drop = (path: string) => deleteDoc(doc(db, path));
  for (const p of (await getDocs(sub(cid, 'prayers'))).docs) {
    await deleteAll((await getDocs(collection(p.ref, 'updates'))).docs.map((d) => d.ref), drop);
    await drop(p.ref.path);
  }
  for (const b of (await getDocs(sub(cid, 'books'))).docs) {
    await deleteAll((await getDocs(collection(b.ref, 'chapters'))).docs.map((d) => d.ref), drop);
    await deleteAll((await getDocs(collection(b.ref, 'highlights'))).docs.map((d) => d.ref), drop);
    await drop(b.ref.path);
  }
  for (const st of (await getDocs(sub(cid, 'studies'))).docs) {
    for (const q of (await getDocs(collection(st.ref, 'questions'))).docs) {
      await deleteAll((await getDocs(collection(q.ref, 'answers'))).docs.map((d) => d.ref), drop);
      await drop(q.ref.path);
    }
    await drop(st.ref.path);
  }
  for (const pl of (await getDocs(sub(cid, 'plans'))).docs) {
    await deleteAll((await getDocs(collection(pl.ref, 'reflections'))).docs.map((d) => d.ref), drop);
    await drop(pl.ref.path);
  }
  for (const n of (await getDocs(sub(cid, 'notes'))).docs) {
    await deleteAll((await getDocs(collection(n.ref, 'presence'))).docs.map((d) => d.ref), drop);
    await drop(n.ref.path);
  }
  for (const name of ['activity', 'progress', 'highlights', 'invites', 'crossRefs', 'catechisms']) {
    await deleteAll((await getDocs(sub(cid, name))).docs.map((d) => d.ref), drop);
  }
  await drop(`circles/${cid}/members/${me}`);
  await deleteDoc(circleRef(cid));
}

export async function setShares(cid: string, uid: string, shares: Shares, prev: Shares): Promise<void> {
  await updateDoc(doc(db, 'circles', cid, 'members', uid), { shares });
  // The contract: progress/highlights docs exist only while their switch is on.
  if (prev.progress && !shares.progress) await deleteDoc(doc(db, 'circles', cid, 'progress', uid)).catch(() => undefined);
  if (prev.highlights && !shares.highlights) {
    await deleteDoc(doc(db, 'circles', cid, 'highlights', uid)).catch(() => undefined);
    const booksSnap = await getDocs(sub(cid, 'books')).catch(() => null);
    if (booksSnap) {
      for (const b of booksSnap.docs) {
        await deleteDoc(doc(db, 'circles', cid, 'books', b.id, 'highlights', uid)).catch(() => undefined);
      }
    }
  }
}

// ---- invites ----------------------------------------------------------------------------------------------------------

export interface InviteDoc {
  token: string;
  createdMs: number | null;
  expiresMs: number | null;
}

/** Creates an invite with a fresh 32-char token. Expires in 7 days. */
export async function createInvite(cid: string, circleName: string, me: Who): Promise<string> {
  const token = generateToken();
  await setDoc(doc(db, 'circles', cid, 'invites', token), {
    createdBy: me.uid,
    expires: Timestamp.fromMillis(inviteExpiry(Date.now())),
    created: serverTimestamp(),
    circleName: clip(circleName, LIMITS.circleName),
    inviterName: me.name,
  });
  return token;
}

export const revokeInvite = (cid: string, token: string) => deleteDoc(doc(db, 'circles', cid, 'invites', token));

export interface InvitePreview {
  circleName: string;
  inviterName: string;
  expiresMs: number | null;
}

/** Reads one invite by its exact path (anyone signed in may). Null when missing or expired. */
export async function getInvitePreview(cid: string, token: string): Promise<InvitePreview | null> {
  const snap = await getDoc(doc(db, 'circles', cid, 'invites', token));
  if (!snap.exists()) return null;
  const d = snap.data();
  const expiresMs = toMs(d.expires);
  if (!inviteUsable(expiresMs)) return null;
  return {
    circleName: typeof d.circleName === 'string' ? d.circleName : 'a circle',
    inviterName: typeof d.inviterName === 'string' ? d.inviterName : 'Someone',
    expiresMs,
  };
}

/** True when the signed-in user is already a member (a non-member's read is denied, which counts as "no"). */
export async function isMember(cid: string, uid: string): Promise<boolean> {
  try {
    const snap = await getDoc(circleRef(cid));
    const members = snap.data()?.members;
    return Array.isArray(members) && members.includes(uid);
  } catch {
    return false;
  }
}

/** The join batch from the contract: my member doc (with the token) and the circle update that adds me. */
export async function joinCircle(cid: string, token: string, me: Who, circleName: string): Promise<void> {
  const batch = writeBatch(db);
  batch.set(doc(db, 'circles', cid, 'members', me.uid), {
    displayName: me.name,
    photoUrl: me.photoUrl,
    shares: defaultShares(),
    joined: serverTimestamp(),
    token,
  });
  batch.update(circleRef(cid), {
    members: arrayUnion(me.uid),
    lastJoin: { uid: me.uid, token },
    updated: serverTimestamp(),
  });
  await batch.commit();
  // Activity needs membership, so it is a second write.
  await addActivity(cid, me, 'joined', summaries.joined(me.name, circleName)).catch(() => undefined);
}

// ---- progress ---------------------------------------------------------------------------------------------------------

export const writeProgress = (cid: string, uid: string, p: ProgressPayload) =>
  setDoc(doc(db, 'circles', cid, 'progress', uid), { ...p, updated: serverTimestamp() });

// ---- activity ---------------------------------------------------------------------------------------------------------

export function addActivity(cid: string, me: Who, type: ActivityType, summary: string, ref?: string) {
  return addDoc(sub(cid, 'activity'), {
    type,
    uid: me.uid,
    name: me.name,
    ...(ref ? { ref } : {}),
    summary: clip(summary, LIMITS.summary),
    reactions: {},
    at: serverTimestamp(),
  });
}

/** Sets or clears my reaction (each member writes only their own key). */
export const react = (cid: string, aid: string, uid: string, emoji: string | null) =>
  updateDoc(doc(db, 'circles', cid, 'activity', aid), { [`reactions.${uid}`]: emoji ?? deleteField() });

/** Opportunistic clean-up: deletes up to 50 activity docs older than 60 days. Failures are ignored. */
export async function cleanupActivity(cid: string, now = Date.now()): Promise<number> {
  try {
    const old = await getDocs(query(sub(cid, 'activity'), where('at', '<', Timestamp.fromMillis(activityCutoff(now))), limit(CLEANUP_BATCH)));
    if (old.empty) return 0;
    const batch = writeBatch(db);
    old.docs.forEach((d) => batch.delete(d.ref));
    await batch.commit();
    return old.size;
  } catch {
    return 0;
  }
}

// ---- prayers ----------------------------------------------------------------------------------------------------------

export interface NewPrayer {
  text: string;
  forWhom?: string;
  private?: boolean;
  /** Id of the personal prayer this was copied from (P4). */
  sourceId?: string;
}

export async function addPrayer(cid: string, me: Who, p: NewPrayer): Promise<string> {
  const ref = doc(sub(cid, 'prayers'));
  const text = clip(p.text, LIMITS.prayerText);
  const forWhom = p.forWhom?.trim() ? clip(p.forWhom, LIMITS.forWhom) : null;
  const batch = writeBatch(db);
  batch.set(ref, {
    text,
    forWhom,
    author: me.uid,
    authorName: me.name,
    private: p.private === true,
    answered: null,
    praise: null,
    prayedBy: {},
    prayedCount: 0,
    ...(p.sourceId ? { sourceId: p.sourceId } : {}),
    created: serverTimestamp(),
    updated: serverTimestamp(),
  });
  batch.set(doc(sub(cid, 'activity')), {
    type: 'prayer',
    uid: me.uid,
    name: me.name,
    ref: ref.path,
    summary: summaries.prayer(me.name, text, forWhom),
    reactions: {},
    at: serverTimestamp(),
  });
  await batch.commit();
  return ref.id;
}

export const editPrayer = (cid: string, pid: string, p: { text: string; forWhom?: string; private?: boolean }) =>
  updateDoc(doc(db, 'circles', cid, 'prayers', pid), {
    text: clip(p.text, LIMITS.prayerText),
    forWhom: p.forWhom?.trim() ? clip(p.forWhom, LIMITS.forWhom) : null,
    private: p.private === true,
    updated: serverTimestamp(),
  });

/** "I prayed": my own `prayedBy` key and +1 on `prayedCount`, in one write. */
export const prayed = (cid: string, pid: string, uid: string, day = localDay()) =>
  updateDoc(doc(db, 'circles', cid, 'prayers', pid), { [`prayedBy.${uid}`]: day, prayedCount: increment(1), updated: serverTimestamp() });

export async function markAnswered(cid: string, prayer: CirclePrayer, me: Who, praise: string): Promise<void> {
  const ref = doc(db, 'circles', cid, 'prayers', prayer.id);
  const batch = writeBatch(db);
  batch.update(ref, { answered: serverTimestamp(), praise: praise.trim() ? clip(praise, LIMITS.praise) : null, updated: serverTimestamp() });
  batch.set(doc(sub(cid, 'activity')), {
    type: 'answered',
    uid: me.uid,
    name: me.name,
    ref: ref.path,
    summary: summaries.answered(me.name, prayer.text),
    reactions: {},
    at: serverTimestamp(),
  });
  await batch.commit();
}

export const reopenPrayer = (cid: string, pid: string) =>
  updateDoc(doc(db, 'circles', cid, 'prayers', pid), { answered: null, praise: null, updated: serverTimestamp() });

/** Deletes a prayer and its updates (author or owner). */
export async function deletePrayer(cid: string, pid: string): Promise<void> {
  const ref = doc(db, 'circles', cid, 'prayers', pid);
  for (const u of (await getDocs(collection(ref, 'updates'))).docs) await deleteDoc(u.ref);
  await deleteDoc(ref);
}

export async function addPrayerUpdate(cid: string, pid: string, me: Who, text: string, prayerText: string): Promise<void> {
  const ref = doc(db, 'circles', cid, 'prayers', pid);
  const body = clip(text, LIMITS.update);
  const batch = writeBatch(db);
  batch.set(doc(collection(ref, 'updates')), { text: body, author: me.uid, authorName: me.name, created: serverTimestamp() });
  batch.set(doc(sub(cid, 'activity')), {
    type: 'prayerUpdate',
    uid: me.uid,
    name: me.name,
    ref: ref.path,
    summary: summaries.prayerUpdate(me.name, body || prayerText),
    reactions: {},
    at: serverTimestamp(),
  });
  await batch.commit();
}

export const editPrayerUpdate = (cid: string, pid: string, id: string, text: string) =>
  updateDoc(doc(db, 'circles', cid, 'prayers', pid, 'updates', id), { text: clip(text, LIMITS.update) });
export const deletePrayerUpdate = (cid: string, pid: string, id: string) => deleteDoc(doc(db, 'circles', cid, 'prayers', pid, 'updates', id));
