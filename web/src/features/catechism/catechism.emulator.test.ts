/**
 * Publish -> learn -> update against the Auth + Firestore emulators with the REAL firestore.rules (`npm run test:emu`;
 * needs the catechism rules of the cor925 repo, FIRESTORE_RULES points at them).
 */
import { createUserWithEmailAndPassword, signInWithEmailAndPassword, signOut, updateProfile } from 'firebase/auth';
import { collection, doc, getDoc, getDocs } from 'firebase/firestore';
import { afterAll, describe, expect, it } from 'vitest';
import { collectionRef, put } from '../../data';
import { auth, db } from '../../firebase';
import { gradeCard } from '../../lib/catechism/cards';
import { hasUpdate, personalFor, progressMap, readCircleCatechism, readCatechismOfWeek, type CatechismData } from '../../lib/catechism/model';
import { readCircle } from '../../lib/circles/model';
import * as api from '../circles/api';
import { deleteCircleCatechism, publishCatechism, setCatechismOfWeek } from '../circles/catechismApi';
import { applyUpdate, learnCatechism, ensureCards, saveReview, type CardDoc, type CatechismDoc } from './ops';

interface User extends api.Who {
  email: string;
  password: string;
}

async function newUser(name: string): Promise<User> {
  await signOut(auth).catch(() => undefined);
  const email = `cat.${Date.now().toString(36)}.${Math.random().toString(36).slice(2, 8)}@example.com`;
  const password = `pw-${Math.random().toString(36).slice(2)}-A1`;
  const cred = await createUserWithEmailAndPassword(auth, email, password);
  await updateProfile(cred.user, { displayName: name });
  return { ...api.whoOf({ uid: cred.user.uid, displayName: name, email, photoURL: null }), email, password };
}

async function signInAs(u: User): Promise<void> {
  await signOut(auth).catch(() => undefined);
  await signInWithEmailAndPassword(auth, u.email, u.password);
}

/** Polls until `check` returns a truthy value (background writes reach the emulator a moment after the call). */
async function eventually<T>(check: () => Promise<T | false | undefined>, what: string): Promise<T> {
  for (let i = 0; i < 60; i++) {
    const v = await check();
    if (v) return v;
    await new Promise((r) => setTimeout(r, 150));
  }
  throw new Error(`Timed out waiting for ${what}`);
}

afterAll(async () => {
  await signOut(auth);
});

const items = (extra = '') => [
  { id: 'item-1', n: 1, q: 'What is the chief end of man?', a: `Man's chief end is to glorify God (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26).${extra}` },
  { id: 'item-2', n: 2, q: 'What rule hath God given?', a: 'The Word of God (2 Tim 3:16; Eph 2:20).' },
  { id: 'item-3', n: 3, q: 'What do the Scriptures principally teach?', a: 'What man is to believe concerning God.' },
];

type Raw<T> = T & { id: string };
const myDocs = async <T,>(uid: string, name: 'catechisms' | 'memoryCards'): Promise<Raw<T>[]> =>
  (await getDocs(collectionRef(uid, name))).docs.map((d) => ({ id: d.id, ...(d.data() as T) }));
const live = async <T,>(uid: string, name: 'catechisms' | 'memoryCards'): Promise<Raw<T>[]> => (await myDocs<T & { deleted?: boolean }>(uid, name)).filter((d) => !d.deleted);

/** A memory card as the app holds it (a `Doc<'memoryCards'>`), from the raw server fields. */
const asCard = (c: Raw<Record<string, unknown>>): CardDoc => ({ ...(c as unknown as CardDoc), created: new Date(), updated: new Date(), deleted: false, pending: false });

describe('catechisms against the real rules', () => {
  it('personal collections: catechism and memory card docs are accepted', async () => {
    const me = await newUser('Solo Sam');
    const data: CatechismData = { title: 'Heidelberg', description: '', items: items(), source: { circle: 'c', id: 'k', rev: 1 } };
    const { id, done } = put(me.uid, 'catechisms', data);
    await done;
    const snap = await getDoc(doc(collectionRef(me.uid, 'catechisms'), id));
    expect(snap.data()).toMatchObject({ title: 'Heidelberg', deleted: false, source: { circle: 'c', id: 'k', rev: 1 } });
    expect(snap.data()?.items).toHaveLength(3);
    expect(ensureCards(me.uid, id, data.items, [])).toBe(3);
    const cards = await eventually(async () => {
      const c = await live<{ kind: string; catechismId: string; verseStart: number; state: number }>(me.uid, 'memoryCards');
      return c.length === 3 ? c : false;
    }, '3 cards');
    expect(cards[0]).toMatchObject({ kind: 'catechism', catechismId: id, verseStart: 0, state: 0 });
  });

  it('publish -> learn -> update (keeps review history) -> question of the week -> progress', async () => {
    const owner = await newUser('Owner Olive');
    const cid = await api.createCircle(owner, 'Study group', 'group', false);
    // my own catechism; its id doubles as the circle doc id
    const mineId = put(owner.uid, 'catechisms', { title: 'Westminster Shorter Catechism', description: 'Short.', items: items() }).id;
    const first = await publishCatechism(cid, owner, { id: mineId, title: 'Westminster Shorter Catechism', description: 'Short.', items: items() });
    expect(first).toEqual({ rev: 1, changed: true });

    const readPub = async () => readCircleCatechism(mineId, (await getDoc(doc(db, 'circles', cid, 'catechisms', mineId))).data()!);
    const pub = await readPub();
    expect(pub).toMatchObject({ title: 'Westminster Shorter Catechism', rev: 1, publishedBy: owner.uid, publishedByName: 'Owner Olive' });
    expect(pub.items).toEqual(items());
    const activity = async () => (await getDocs(collection(db, 'circles', cid, 'activity'))).docs.map((d) => d.data());
    expect((await activity()).find((a) => a.type === 'catechism')?.summary).toBe('Owner Olive shared the Westminster Shorter Catechism');
    const token = await api.createInvite(cid, 'Study group', owner);

    // a member joins and learns it
    const guest = await newUser('Guest Gus');
    await api.joinCircle(cid, token, guest, 'Study group');
    const learnedId = learnCatechism(guest.uid, await readPub(), cid);
    const cards = await eventually(async () => {
      const c = await live<Record<string, unknown>>(guest.uid, 'memoryCards');
      return c.length === 3 ? c : false;
    }, 'the 3 cards of the learned catechism');
    const learned = await eventually(async () => (await live<CatechismData>(guest.uid, 'catechisms')).find((c) => c.id === learnedId), 'the learned catechism');
    expect(learned.source).toEqual({ circle: cid, id: mineId, rev: 1 });
    expect(learned.items.map((i) => i.id)).toEqual(['item-1', 'item-2', 'item-3']);

    // the guest reviews Q1 once (history to keep) and the rules stop them from touching the publisher's copy
    const q1 = asCard(cards.find((c) => c.itemId === 'item-1')!);
    saveReview(guest.uid, q1.id, gradeCard(q1, 3, Date.now()));
    await eventually(async () => (await live<{ reps: number }>(guest.uid, 'memoryCards')).find((c) => c.id === q1.id && c.reps === 1), 'the review to sync');
    await expect(publishCatechism(cid, guest, { id: mineId, title: 'Hijacked', description: '', items: items() })).rejects.toThrow(/permission/i);
    await expect(deleteCircleCatechism(cid, mineId)).rejects.toThrow(/permission/i);

    // the owner edits Q1, drops Q3 and adds Q4, and publishes again: rev 2 and an "updated" activity
    await signInAs(owner);
    const edited = [{ ...items()[0]!, a: 'To glorify God and enjoy him forever (1 Cor 10:31; Ps 73:25–26).' }, items()[1]!, { id: 'item-4', n: 4, q: 'What is God?', a: 'A Spirit (John 4:24).' }];
    const second = await publishCatechism(cid, owner, { id: mineId, title: 'Westminster Shorter Catechism', description: 'Short.', items: edited });
    expect(second).toEqual({ rev: 2, changed: true });
    expect((await activity()).filter((a) => a.type === 'catechism').map((a) => a.summary).sort()).toEqual(['Owner Olive shared the Westminster Shorter Catechism', 'Owner Olive updated the Westminster Shorter Catechism']);
    // publishing the same thing again changes nothing (no rev bump, no new activity)
    expect(await publishCatechism(cid, owner, { id: mineId, title: 'Westminster Shorter Catechism', description: 'Short.', items: edited })).toEqual({ rev: 2, changed: false });
    expect((await activity()).filter((a) => a.type === 'catechism')).toHaveLength(2);

    // question of the week
    await setCatechismOfWeek(cid, owner, { id: mineId }, edited[1]!);
    const circle = readCircle(cid, (await getDoc(api.circleRef(cid))).data()!);
    expect(circle.catechismOfWeek).toMatchObject({ catechismId: mineId, itemId: 'item-2', n: 2, q: 'What rule hath God given?', setBy: owner.uid });
    expect(readCatechismOfWeek((await getDoc(api.circleRef(cid))).data()!.catechismOfWeek)?.atMs).toBeGreaterThan(0);
    expect((await activity()).find((a) => a.type === 'catechismOfWeek')?.summary).toBe('Owner Olive set the question of the week: Q2. What rule hath God given?');

    // the guest sees the update prompt and applies it
    await signInAs(guest);
    const newer = await readPub();
    const mine = (await live<CatechismData>(guest.uid, 'catechisms')).find((c) => c.id === learnedId)!;
    const mineDoc: CatechismDoc = { ...mine, created: new Date(), updated: new Date(), deleted: false, pending: false };
    expect(hasUpdate(mineDoc, newer)).toBe(true);
    expect(applyUpdate(guest.uid, mineDoc, newer, cid, cards.map(asCard))).toEqual({ added: 1, removed: 1, changed: 1 });
    const after = await eventually(async () => {
      const c = (await live<CatechismData>(guest.uid, 'catechisms')).find((x) => x.id === learnedId);
      return c?.source?.rev === 2 ? c : false;
    }, 'the update to sync');
    expect(after.items.map((i) => i.id)).toEqual(['item-1', 'item-2', 'item-4']);
    const cardsAfter = await eventually(async () => {
      const c = await live<{ itemId: string; reps: number }>(guest.uid, 'memoryCards');
      return c.length === 3 && c.some((x) => x.itemId === 'item-4') ? c : false;
    }, 'cards to follow the update');
    expect(cardsAfter.map((c) => c.itemId).sort()).toEqual(['item-1', 'item-2', 'item-4']);
    expect(cardsAfter.find((c) => c.itemId === 'item-1')).toMatchObject({ id: q1.id, reps: 1 }); // review history kept

    // progress: the count of memorized cards is allowed in my progress doc while I share progress
    await api.setShares(cid, guest.uid, { progress: true, highlights: false, memory: true }, { progress: true, highlights: false, memory: false });
    const counts = progressMap(cid, [mineId], [{ ...after, id: learnedId }], cardsAfter.map((c) => ({ kind: 'catechism', catechismId: learnedId, itemId: c.itemId, state: 2, stability: 30 })));
    expect(counts).toEqual({ [mineId]: 3 });
    expect(personalFor([{ id: learnedId, source: after.source }], cid, { id: mineId })?.id).toBe(learnedId);
    await api.writeProgress(cid, guest.uid, { streak: 1, todayDone: false, todayLabel: '', planName: null, planDay: null, catechisms: counts });
    expect((await getDoc(doc(db, 'circles', cid, 'progress', guest.uid))).data()?.catechisms).toEqual({ [mineId]: 3 });

    // the publisher removes the catechism from the circle; the guest's copy stays
    await signInAs(owner);
    await deleteCircleCatechism(cid, mineId);
    expect((await getDocs(collection(db, 'circles', cid, 'catechisms'))).size).toBe(0);
  });
});
