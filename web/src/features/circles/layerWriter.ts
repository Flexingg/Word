/**
 * S5: while `shares.highlights` is on for a circle, keep circles/{cid}/highlights/{uid} equal to my highlights
 * (compact `items` map), debounced. Mounted app-wide next to the progress writer.
 */
import { useEffect, useMemo, useState } from 'react';
import { collection, doc, onSnapshot } from 'firebase/firestore';
import { useAuth } from '../../auth/AuthContext';
import { useCollection } from '../../data';
import { db } from '../../firebase';
import { buildBookLayerItems, buildLayerItems } from '../../lib/circles/extras';
import { writeBookLayer, writeLayer } from './api2';
import { useMyCircles } from './hooks';

const DEBOUNCE_MS = 1500;
const last = new Map<string, string>();
const lastBook = new Map<string, string>();

function useHighlightSwitches(cids: readonly string[], uid: string | undefined): Map<string, boolean> {
  const [state, setState] = useState<Map<string, boolean>>(new Map());
  const ids = cids.join(',');
  useEffect(() => {
    if (!uid || !ids) {
      setState(new Map());
      return;
    }
    const unsubs = ids.split(',').map((cid) =>
      onSnapshot(
        doc(db, 'circles', cid, 'members', uid),
        (s) => setState((p) => new Map(p).set(cid, s.exists() && s.data().shares?.highlights === true)),
        () => setState((p) => new Map(p).set(cid, false)),
      ),
    );
    return () => unsubs.forEach((u) => u());
  }, [ids, uid]);
  return state;
}

function useCircleBookIds(cids: readonly string[]): Map<string, string[]> {
  const [state, setState] = useState<Map<string, string[]>>(new Map());
  const ids = cids.join(',');
  useEffect(() => {
    if (!ids) {
      setState(new Map());
      return;
    }
    const unsubs = ids.split(',').map((cid) =>
      onSnapshot(
        collection(db, 'circles', cid, 'books'),
        (s) => setState((p) => new Map(p).set(cid, s.docs.map((d) => d.id))),
        () => setState((p) => new Map(p).set(cid, [])),
      ),
    );
    return () => unsubs.forEach((u) => u());
  }, [ids]);
  return state;
}

export function useCircleHighlightsWriter(): void {
  const { user } = useAuth();
  const uid = user?.uid;
  const circles = useMyCircles();
  const cids = useMemo(() => circles.data.map((c) => c.id), [circles.data]);
  const switches = useHighlightSwitches(cids, uid);
  const circleBookIds = useCircleBookIds(cids);
  const hl = useCollection('highlights');
  const bookHl = useCollection('bookHighlights');

  const items = useMemo(() => buildLayerItems(hl.docs.map((d) => ({ verseStart: d.verseStart, verseEnd: d.verseEnd, color: d.color }))), [hl.docs]);
  const key = JSON.stringify(items);

  useEffect(() => {
    if (!uid || hl.loading) return;
    const t = setTimeout(() => {
      for (const [cid, on] of switches) {
        const k = `${uid}/${cid}`;
        if (!on) {
          last.delete(k);
          continue;
        }
        if (last.get(k) === key) continue;
        last.set(k, key);
        writeLayer(cid, uid, items).catch(() => last.delete(k));
      }
    }, DEBOUNCE_MS);
    return () => clearTimeout(t);
  }, [uid, hl.loading, key, items, switches]);

  const byBook = useMemo(() => {
    const map = new Map<string, Record<string, string>>();
    const grouped = new Map<string, { section: number; blockStart: number; blockEnd: number; color: string }[]>();
    for (const d of bookHl.docs) {
      const list = grouped.get(d.bookId) ?? [];
      list.push({ section: d.section, blockStart: d.blockStart, blockEnd: d.blockEnd, color: d.color });
      grouped.set(d.bookId, list);
    }
    for (const [bookId, list] of grouped) map.set(bookId, buildBookLayerItems(list));
    return map;
  }, [bookHl.docs]);

  useEffect(() => {
    if (!uid || bookHl.loading) return;
    const t = setTimeout(() => {
      for (const [cid, on] of switches) {
        const sharedBooks = circleBookIds.get(cid) ?? [];
        for (const bookId of sharedBooks) {
          const k = `${uid}/${cid}/${bookId}`;
          if (!on) {
            lastBook.delete(k);
            continue;
          }
          const payload = byBook.get(bookId) ?? {};
          const pKey = JSON.stringify(payload);
          if (lastBook.get(k) === pKey) continue;
          lastBook.set(k, pKey);
          writeBookLayer(cid, bookId, uid, payload).catch(() => lastBook.delete(k));
        }
      }
    }, DEBOUNCE_MS);
    return () => clearTimeout(t);
  }, [uid, bookHl.loading, byBook, switches, circleBookIds]);
}
