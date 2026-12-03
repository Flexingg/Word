/**
 * Round trip of every synced collection against the Auth + Firestore emulators with the REAL firestore.rules:
 * `npm run test:emu` (starts and stops the emulators; honours EMU_PORT_BASE).
 */
import { createUserWithEmailAndPassword, signOut } from 'firebase/auth';
import { doc, getDoc } from 'firebase/firestore';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { auth, db } from '../firebase';
import { patch, put, remove, subscribe, type CollectionSnapshot } from './collection';
import { samples } from './__fixtures__/samples';
import { COLLECTION_NAMES, type CollectionMap, type CollectionName } from './schema';
import { settingsStore, startSettingsSync, updateSettings } from './settings';

let uid = '';

async function waitFor<T>(read: () => T | undefined | false, what: string, ms = 8000): Promise<T> {
  const t0 = Date.now();
  for (;;) {
    const v = read();
    if (v) return v;
    if (Date.now() - t0 > ms) throw new Error(`timed out waiting for ${what}`);
    await new Promise((r) => setTimeout(r, 50));
  }
}

beforeAll(async () => {
  const email = `emu.${Date.now().toString(36)}.${Math.random().toString(36).slice(2, 8)}@example.com`;
  const cred = await createUserWithEmailAndPassword(auth, email, `pw-${Math.random().toString(36).slice(2)}-A1`);
  uid = cred.user.uid;
});

afterAll(async () => {
  await signOut(auth);
});

describe('synced collections against the real rules', () => {
  for (const name of COLLECTION_NAMES) {
    it(`${name}: put -> live -> patch -> tombstone`, async () => {
      let snap: CollectionSnapshot<CollectionName> | undefined;
      const stop = subscribe(uid, name, (s) => (snap = s as CollectionSnapshot<CollectionName>));
      const sample = samples[name] as CollectionMap[CollectionName];
      const explicitId = name === 'bookmarks' || name === 'verseFlags' ? '43003016' : name === 'chapterProgress' ? '43003' : name === 'plans' ? 'bible-in-a-year' : name === 'milestones' ? 'first_chapter' : undefined;

      const { id, done } = put(uid, name, sample as never, explicitId);
      if (explicitId) expect(id).toBe(explicitId);
      await done;
      const created = await waitFor(() => snap?.docs.find((d) => d.id === id), `${name} to appear`);
      expect(created).toMatchObject(sample as object);
      expect(created.deleted).toBe(false);
      expect(created.created).toBeInstanceOf(Date);
      expect(created.updated).toBeInstanceOf(Date);
      await waitFor(() => snap && !snap.hasPendingWrites, `${name} write ack`);

      // update: `put` keeps `created`
      const acked = snap?.docs.find((d) => d.id === id);
      const before = acked!.created.getTime();
      await put(uid, name, sample as never, id).done;
      await waitFor(() => snap && !snap.hasPendingWrites, 'second put ack');
      const again = snap!.docs.find((d) => d.id === id)!;
      expect(again.created.getTime()).toBe(before);
      expect(again.updated.getTime()).toBeGreaterThanOrEqual(acked!.updated.getTime());

      // partial update
      if (name === 'notes') {
        await patch(uid, 'notes', id, { title: 'renamed', anchorEnd: undefined });
        const p = await waitFor(() => snap?.docs.find((d) => d.id === id && (d as { title?: string }).title === 'renamed'), 'patch');
        expect((p as { anchorEnd?: number }).anchorEnd).toBeUndefined();
      }

      // tombstone: filtered from reads but the document remains with deleted: true
      await remove(uid, name, id);
      await waitFor(() => snap && !snap.docs.some((d) => d.id === id) && snap, `${name} to disappear`);
      const raw = await getDoc(doc(db, 'users', uid, 'apps', 'word', name, id));
      expect(raw.exists()).toBe(true);
      expect(raw.data()?.deleted).toBe(true);
      stop();
    });
  }

  it('shares one listener between identical subscriptions and replays the state', async () => {
    let first: CollectionSnapshot<'highlights'> | undefined;
    const a = subscribe(uid, 'highlights', (s) => (first = s));
    await waitFor(() => first?.ready, 'first snapshot');
    let second: CollectionSnapshot<'highlights'> | undefined;
    const b = subscribe(uid, 'highlights', (s) => (second = s));
    expect(second?.ready).toBe(true); // replayed synchronously
    a();
    b();
  });

  it('rejects data the rules do not accept (bad note kind)', async () => {
    await expect(put(uid, 'notes', { ...(samples.notes as CollectionMap['notes']), kind: 'bogus' as never }).done).rejects.toThrow(/permission|PERMISSION/i);
  });

  it('settings: update merges into users/{uid}/apps/word and round-trips', async () => {
    const stop = startSettingsSync(uid);
    await waitFor(() => settingsStore.get().loaded, 'settings loaded');
    await updateSettings({ reader: { fontSize: 23 }, appearance: { theme: 'amoled' }, readerPosition: { book: 43, chapter: 3, verse: 16, scrollOffset: 0, updatedAt: 42 } });
    await waitFor(() => settingsStore.get().settings.reader.fontSize === 23 && settingsStore.get().settings.readerPosition?.updatedAt === 42, 'settings snapshot');
    const direct = await getDoc(doc(db, 'users', uid, 'apps', 'word'));
    expect(direct.data()?.reader).toMatchObject({ fontSize: 23 });
    expect(direct.data()?.appearance).toMatchObject({ theme: 'amoled' });
    stop();
  });
});
