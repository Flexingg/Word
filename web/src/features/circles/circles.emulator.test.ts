/**
 * Create -> invite -> join -> prayers -> leave against the Auth + Firestore emulators with the REAL firestore.rules:
 * `npm run test:emu` (needs the circles rules from the cor925 repo; FIRESTORE_RULES points at them).
 */
import { createUserWithEmailAndPassword, signOut, updateProfile } from 'firebase/auth';
import { doc, getDoc, getDocs, collection } from 'firebase/firestore';
import { afterAll, describe, expect, it } from 'vitest';
import { auth, db } from '../../firebase';
import { parseInviteLink, buildInviteLink } from '../../lib/circles/links';
import { readCircle } from '../../lib/circles/model';
import * as api from './api';

async function newUser(name: string): Promise<api.Who> {
  await signOut(auth).catch(() => undefined);
  const email = `circ.${Date.now().toString(36)}.${Math.random().toString(36).slice(2, 8)}@example.com`;
  const cred = await createUserWithEmailAndPassword(auth, email, `pw-${Math.random().toString(36).slice(2)}-A1`);
  await updateProfile(cred.user, { displayName: name });
  return api.whoOf({ uid: cred.user.uid, displayName: name, email, photoURL: null });
}

afterAll(async () => {
  await signOut(auth);
});

describe('circles against the real rules', () => {
  it('create -> invite -> join -> pray -> leave', async () => {
    const owner = await newUser('Owner Olive');
    const cid = await api.createCircle(owner, 'Us', 'couple', true);
    const snap = await getDoc(api.circleRef(cid));
    const circle = readCircle(cid, snap.data()!);
    expect(circle).toMatchObject({ name: 'Us', kind: 'couple', owners: [owner.uid], members: [owner.uid] });
    const mine = await getDoc(doc(db, 'circles', cid, 'members', owner.uid));
    expect(mine.data()?.shares).toEqual({ progress: true, highlights: true, memory: true });

    await api.writeProgress(cid, owner.uid, { streak: 3, todayDone: true, todayLabel: 'John 3', planName: null, planDay: null });

    const token = await api.createInvite(cid, 'Us', owner);
    const link = buildInviteLink(cid, token);
    expect(parseInviteLink(link)).toEqual({ cid, token });

    const guest = await newUser('Guest Gus');
    expect(await api.isMember(cid, guest.uid)).toBe(false);
    const preview = await api.getInvitePreview(cid, token);
    expect(preview).toMatchObject({ circleName: 'Us', inviterName: 'Owner Olive' });
    await api.joinCircle(cid, token, guest, 'Us');
    expect(await api.isMember(cid, guest.uid)).toBe(true);

    const pid = await api.addPrayer(cid, guest, { text: 'Wisdom for the week', forWhom: 'Gus' });
    await api.prayed(cid, pid, guest.uid, '2026-12-08');
    const prayer = (await getDoc(doc(db, 'circles', cid, 'prayers', pid))).data()!;
    expect(prayer.prayedBy).toEqual({ [guest.uid]: '2026-12-08' });
    expect(prayer.prayedCount).toBe(1);
    await api.addPrayerUpdate(cid, pid, guest, 'Thank you all', 'Wisdom');
    const acts = await getDocs(collection(db, 'circles', cid, 'activity'));
    expect(acts.docs.map((d) => d.data().type).sort()).toEqual(['joined', 'prayer', 'prayerUpdate']);

    await api.leaveCircle(readCircle(cid, (await getDoc(api.circleRef(cid))).data()!), guest.uid);
    expect(await api.isMember(cid, guest.uid)).toBe(false);
  });

  it('rejects a join with a revoked token', async () => {
    const owner = await newUser('Owner Ola');
    const cid = await api.createCircle(owner, 'Study', 'group', false);
    const token = await api.createInvite(cid, 'Study', owner);
    await api.revokeInvite(cid, token);
    const guest = await newUser('Guest Gia');
    expect(await api.getInvitePreview(cid, token)).toBeNull();
    await expect(api.joinCircle(cid, token, guest, 'Study')).rejects.toThrow();
  });
});
