/**
 * S5: while `shares.highlights` is on for a circle, keep circles/{cid}/highlights/{uid} equal to my highlights
 * (compact `items` map), debounced. Mounted app-wide next to the progress writer.
 */
import { useEffect, useMemo, useState } from 'react';
import { doc, onSnapshot } from 'firebase/firestore';
import { useAuth } from '../../auth/AuthContext';
import { useCollection } from '../../data';
import { db } from '../../firebase';
import { buildLayerItems } from '../../lib/circles/extras';
import { writeLayer } from './api2';
import { useMyCircles } from './hooks';

const DEBOUNCE_MS = 1500;
const last = new Map<string, string>();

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

export function useCircleHighlightsWriter(): void {
  const { user } = useAuth();
  const uid = user?.uid;
  const circles = useMyCircles();
  const switches = useHighlightSwitches(useMemo(() => circles.data.map((c) => c.id), [circles.data]), uid);
  const hl = useCollection('highlights');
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
}
