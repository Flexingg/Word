import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { collection, limit, onSnapshot, orderBy, query } from 'firebase/firestore';
import { db } from '../../firebase';
import { readActivity, timeAgo, type Activity } from '../../lib/circles/model';
import { Button, Card, Icon } from '../../ui';
import { useMyCircles } from './hooks';
import { Passage } from './Passage';
import { rangeLabel } from '../../lib/circles/extras';
import s from './circles.module.css';

type Item = Activity & { circleId: string; circleName: string };
const SHOWN = 3;

/** "Your circles" card for Today (C1): the newest activity across my circles, or a prompt to start one. */
export default function CirclesTodayCard() {
  const circles = useMyCircles();
  const [byCircle, setByCircle] = useState<Record<string, Activity[]>>({});
  const key = circles.data.map((c) => c.id).join(',');

  useEffect(() => {
    if (!key) return;
    const unsubs = key.split(',').map((cid) =>
      onSnapshot(
        query(collection(db, 'circles', cid, 'activity'), orderBy('at', 'desc'), limit(SHOWN)),
        (snap) => setByCircle((prev) => ({ ...prev, [cid]: snap.docs.map((d) => readActivity(d.id, d.data({ serverTimestamps: 'estimate' }))) })),
        () => undefined,
      ),
    );
    return () => unsubs.forEach((u) => u());
  }, [key]);

  if (circles.loading || circles.error) return null;
  if (circles.data.length === 0) {
    return (
      <Card variant="outline" to="/circles" aria-label="Circles">
        <span className={s.row}>
          <Icon name="user" size={22} />
          <span className={s.grow}>
            <span className={s.title}>Read and pray together</span>
            <span className={s.muted} style={{ display: 'block' }}>
              Start a circle for family or a Bible study.
            </span>
          </span>
          <Icon name="chevron-right" size={20} />
        </span>
      </Card>
    );
  }
  const names = new Map(circles.data.map((c) => [c.id, c.name]));
  const items: Item[] = circles.data
    .flatMap((c) => (byCircle[c.id] ?? []).map((a) => ({ ...a, circleId: c.id, circleName: names.get(c.id) ?? '' })))
    .sort((a, b) => (b.atMs ?? Infinity) - (a.atMs ?? Infinity))
    .slice(0, SHOWN);
  return (
    <Card variant="surface" aria-label="Your circles" data-testid="circles-card">
      <div className={s.sectionHead}>
        <h3 className={s.sectionTitle}>Your circles</h3>
        <Button to="/circles" variant="ghost" size="sm">
          All circles
        </Button>
      </div>
      {items.length === 0 ? (
        <p className={s.muted}>Nothing new yet.</p>
      ) : (
        <ul className={s.list}>
          {items.map((a) => (
            <li key={`${a.circleId}/${a.id}`}>
              <span>{a.summary}</span>
              <span className={s.small} style={{ display: 'block' }}>
                {a.circleName} · {timeAgo(a.atMs)}
              </span>
            </li>
          ))}
        </ul>
      )}
      {circles.data.some((c) => c.verseOfWeek) && (
        <div className={s.section} style={{ marginTop: 8 }} data-testid="today-vow">
          {circles.data
            .filter((c) => c.verseOfWeek)
            .slice(0, 1)
            .map((c) => (
              <div key={c.id} className={s.section}>
                <span className={s.small}>
                  Verse of the week in {c.name}: {rangeLabel(c.verseOfWeek!)}
                </span>
                <Passage range={c.verseOfWeek!} max={3} />
              </div>
            ))}
        </div>
      )}
      {circles.data.some((c) => c.catechismOfWeek) && (
        <div className={s.section} style={{ marginTop: 8 }} data-testid="today-qow">
          {circles.data
            .filter((c) => c.catechismOfWeek)
            .slice(0, 2)
            .map((c) => (
              <Link key={c.id} to={`/circles/${c.id}`} className={s.section}>
                <span className={s.small}>Question of the week in {c.name}</span>
                <span className={s.title}>
                  Q{c.catechismOfWeek!.n}. {c.catechismOfWeek!.q}
                </span>
              </Link>
            ))}
        </div>
      )}
      <div className={s.actions} style={{ marginTop: 8 }}>
        {circles.data.map((c) => (
          <Card key={c.id} variant="tonal" padding="sm" to={`/circles/${c.id}`}>
            {c.name}
          </Card>
        ))}
      </div>
    </Card>
  );
}
