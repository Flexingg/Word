import { useEffect, useMemo, useRef } from 'react';
import { useNavigate } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { books, readPath, verseId } from '../../lib/bible';
import { FOLLOW_THROTTLE_MS, followLive, followTarget, layerForChapter, personColor, throttleLatest } from '../../lib/circles/extras';
import { useStore, usePosition } from '../../lib/stores';
import { Button } from '../../ui';
import * as api2 from './api2';
import { whoOf } from './api';
import { followStore, setAway, setLayerCircle, stopFollowing, stopLeading } from './follow';
import { useMembers, useMyCircles } from './hooks';
import { useLayers, useStudyDoc } from './hooks2';
import s from './circles.module.css';

/** Leading: writes `follow` (throttled to once per 2 s) as my reading position moves. */
function LeaderWriter({ cid, sid }: { cid: string; sid: string }) {
  const { user } = useAuth();
  const pos = usePosition();
  const me = user ? whoOf(user) : null;
  const write = useMemo(
    () =>
      throttleLatest((book: number, chapter: number, verse: number) => {
        if (!me) return;
        void api2
          .writeFollow(cid, sid, me, { start: verseId(book, chapter, 1), end: verseId(book, chapter, Math.max(1, books.verseCount(book, chapter))), verse: verseId(book, chapter, verse) })
          .catch(() => undefined);
      }, FOLLOW_THROTTLE_MS),
    [cid, sid, me?.uid, me?.name], // eslint-disable-line react-hooks/exhaustive-deps
  );
  useEffect(() => {
    write(pos.book, pos.chapter, pos.verse);
  }, [pos.book, pos.chapter, pos.verse, write]);
  useEffect(() => () => write.cancel(), [write]);
  return null;
}

/** Following: jumps the reader to the leader's passage and verse; "Back to leader" after stepping away. */
function FollowerBar({ cid, sid }: { cid: string; sid: string }) {
  const { user } = useAuth();
  const navigate = useNavigate();
  const study = useStudyDoc(cid, sid);
  const away = useStore(followStore, (x) => x.away);
  const pos = usePosition();
  const lastKey = useRef<string>('');
  const jumpAt = useRef(0);
  const target = study && followLive(study.follow) && study.follow.uid !== user?.uid ? study.follow : null;
  const tgt = target ? followTarget(target) : null;
  const here = tgt !== null && pos.book === tgt.book && pos.chapter === tgt.chapter;

  const jump = () => {
    if (!tgt) return;
    jumpAt.current = Date.now();
    navigate(readPath(tgt));
  };

  // Follow every leader update unless I stepped away.
  useEffect(() => {
    if (!target || !tgt) return;
    const key = `${target.uid}/${target.atMs}/${target.verse}/${target.start}`;
    if (key === lastKey.current) return;
    lastKey.current = key;
    if (!away) jump();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [target?.atMs, target?.verse, target?.start, away]);

  // A move of my own away from the leader's chapter means I stepped away.
  useEffect(() => {
    if (tgt && !here && !away && Date.now() - jumpAt.current > 2500) setAway(true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pos.book, pos.chapter]);

  if (!study) return null;
  return (
    <div className={s.bannerWrap}>
      <div className={`${s.banner} glass`} role="status" data-testid="follow-banner">
        <span>{target ? `Following ${target.name || 'the leader'}` : `${study.title}: nobody is leading right now`}</span>
        {target && (away || !here) && (
          <Button
            size="sm"
            onClick={() => {
              setAway(false);
              jump();
            }}
          >
            Back to leader
          </Button>
        )}
        <Button size="sm" variant="ghost" onClick={stopFollowing}>
          Stop
        </Button>
      </div>
    </div>
  );
}

function LeaderBar({ cid, sid }: { cid: string; sid: string }) {
  const study = useStudyDoc(cid, sid);
  return (
    <div className={s.bannerWrap}>
      <div className={`${s.banner} glass`} role="status" data-testid="lead-banner">
        <span>Leading {study?.title ?? 'the study'}. Followers move with you.</span>
        <Button
          size="sm"
          variant="tonal"
          onClick={() => {
            void api2.clearFollow(cid, sid).catch(() => undefined);
            stopLeading();
          }}
        >
          Stop leading
        </Button>
      </div>
    </div>
  );
}

/** Mounted once by the reader: lead / follow banners. */
export default function CircleReaderBar() {
  const leading = useStore(followStore, (x) => x.leading);
  const following = useStore(followStore, (x) => x.following);
  return (
    <>
      {leading && (
        <>
          <LeaderWriter cid={leading.cid} sid={leading.sid} />
          <LeaderBar cid={leading.cid} sid={leading.sid} />
        </>
      )}
      {following && <FollowerBar cid={following.cid} sid={following.sid} />}
    </>
  );
}

/**
 * S5: verse -> "color:name,color:name" for the verses given, from the members' shared layers of the circle picked in
 * the reader (null circle = off). The reader renders a dot per person.
 */
export function useReaderLayer(): (verseIds: readonly number[]) => Map<number, string> {
  const cid = useStore(followStore, (x) => x.layer);
  const { user } = useAuth();
  const members = useMembers(cid ?? undefined);
  const layers = useLayers(cid ?? undefined, cid !== null);
  return useMemo(() => {
    const order = members.data.map((m) => m.uid);
    const names = new Map(members.data.map((m) => [m.uid, m.displayName]));
    const others = layers.filter((l) => l.uid !== user?.uid).map((l) => ({ uid: l.uid, name: names.get(l.uid) ?? 'Member', ranges: l.ranges }));
    return (ids: readonly number[]) => {
      const out = new Map<number, string>();
      for (const [v, who] of layerForChapter(others, ids)) {
        out.set(v, who.map((uid) => `${personColor(uid, order)}|${names.get(uid) ?? 'Member'}`).join(','));
      }
      return out;
    };
  }, [members.data, layers, user?.uid]);
}

/** The reader's small control for the layer: pick a circle (or turn it off). */
export function LayerPicker() {
  const circles = useMyCircles();
  const layer = useStore(followStore, (x) => x.layer);
  if (circles.data.length === 0) return null;
  return (
    <label className={s.muted} style={{ display: 'inline-flex', gap: 6, alignItems: 'center' }}>
      Circle highlights
      <select value={layer ?? ''} onChange={(e) => setLayerCircle(e.target.value || null)} aria-label="Show circle highlights">
        <option value="">Off</option>
        {circles.data.map((c) => (
          <option key={c.id} value={c.id}>
            {c.name}
          </option>
        ))}
      </select>
    </label>
  );
}
