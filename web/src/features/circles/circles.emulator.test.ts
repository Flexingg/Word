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

import { getDoc as getDocR } from 'firebase/firestore';
import * as api2 from './api2';

describe('round two against the real rules', () => {
  it('live notes (transactional merge), journal, studies, plans, layer, verse of the week', async () => {
    const owner = await newUser('Owner Ora');
    const cid = await api.createCircle(owner, 'Us', 'couple', true);
    const token = await api.createInvite(cid, 'Us', owner);
    const guest = await newUser('Guest Gil');
    await api.joinCircle(cid, token, guest, 'Us');

    // journal: ensureNote is idempotent
    const day = '2026-12-08';
    await api2.ensureNote(cid, api2.journalId(day), guest, { title: `Journal ${day}`, kind: 'journal', day });
    await api2.ensureNote(cid, api2.journalId(day), guest, { title: 'other', kind: 'journal', day });
    const j = (await getDocR(doc(db, 'circles', cid, 'notes', api2.journalId(day)))).data()!;
    expect(j).toMatchObject({ title: `Journal ${day}`, rev: 0, kind: 'journal', day });

    // two members edit different places from the same base: both words survive
    const nid = await api2.createNote(cid, guest, { title: 'Notes', kind: 'note', body: 'line one\n\nline two\n' });
    await api2.saveNote(cid, nid, guest.uid, { baseRev: 0, base: 'line one\n\nline two\n', local: 'line one!\n\nline two\n' });
    const res = await api2.saveNote(cid, nid, guest.uid, { baseRev: 0, base: 'line one\n\nline two\n', local: 'line one\n\nline two?\n' });
    expect(res.rev).toBe(2);
    expect(res.body).toBe('line one!\n\nline two?\n');
    await api2.setPresence(cid, nid, guest, true);
    await api2.clearPresence(cid, nid, guest.uid);

    // study, questions, answers, follow, current week
    const sid = await api2.createStudy(cid, guest, { title: 'Romans', description: '', schedule: [{ start: 45001001, end: 45001032, label: 'Romans 1', week: 1 }, { start: 45002001, end: 45002029, label: 'Romans 2', week: 2 }] });
    await api2.setCurrentWeek(cid, sid, 1);
    await api2.addQuestion(cid, sid, guest, 'What is the gospel?', 1);
    await api2.writeFollow(cid, sid, guest, { start: 45002001, end: 45002029, verse: 45002005 });
    await api2.announceLeading(cid, sid, guest, 'Romans');
    await api2.clearFollow(cid, sid);
    await api2.ensureNote(cid, api2.meetingId(sid, day), guest, { title: 'Meeting', kind: 'meeting', studyId: sid, day, passage: { start: 45001001, end: 45001032 } });

    // plan together
    const pid = await api2.createCirclePlan(cid, guest, { planRef: 'gospels-30', name: 'Gospels', days: ['43003001-43003036'], startDate: day });
    await api2.setMyDay(cid, pid, guest, 1, 'Gospels', true);
    await api2.saveReflection(cid, pid, guest, 1, 'Loved it');
    await api2.saveReflection(cid, pid, guest, 1, 'Loved it more');
    const plan = (await getDocR(doc(db, 'circles', cid, 'plans', pid))).data()!;
    expect(plan.progress[guest.uid].day).toBe(1);

    // highlights layer, verse share, verse of the week
    await api.setShares(cid, guest.uid, { progress: true, highlights: true, memory: false }, { progress: true, highlights: false, memory: false });
    await api2.writeLayer(cid, guest.uid, { '43003016-43003016': 'yellow' });
    await api2.shareVerse(cid, guest, 43003016, 43003017, 'Read this');
    await api2.setVerseOfWeek(cid, guest, 43003016, 43003016);
    const c = (await getDocR(api.circleRef(cid))).data()!;
    expect(c.verseOfWeek.start).toBe(43003016);
    const kinds = (await getDocs(collection(db, 'circles', cid, 'activity'))).docs.map((d) => d.data().type);
    expect(kinds).toEqual(expect.arrayContaining(['verse', 'verseOfWeek', 'plan', 'note', 'study', 'follow']));
    await api2.deleteNote(cid, nid);
  });

  it('best-effort scrub of a prayedBy key (own keys allowed; other members keys are denied by the rules and ignored)', async () => {
    const owner = await newUser('Owner Ola2');
    const cid = await api.createCircle(owner, 'Study', 'group', false);
    const token = await api.createInvite(cid, 'Study', owner);
    const guest = await newUser('Guest Gus2');
    await api.joinCircle(cid, token, guest, 'Study');
    const pid = await api.addPrayer(cid, guest, { text: 'x' });
    await api.prayed(cid, pid, guest.uid, '2026-12-08');
    // Exercised as the guest (their own keys are allowed). An owner scrubbing someone else's keys is denied by the rules and ignored.
    const r = await api2.scrubMemberKeys(cid, guest.uid);
    expect(r.prayers).toBe(1);
    expect((await getDoc(doc(db, 'circles', cid, 'prayers', pid))).data()?.prayedBy).toEqual({});
  });
});
