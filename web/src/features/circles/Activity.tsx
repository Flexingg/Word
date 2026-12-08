import { useEffect, useMemo } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { REACTIONS, reactionCounts, timeAgo, type Activity } from '../../lib/circles/model';
import { toast } from '../../lib/stores';
import { Card, EmptyState, Spinner } from '../../ui';
import { cleanupActivity, react } from './api';
import { useActivity, useMembers } from './hooks';
import { VerseActivityCard } from './VerseActivityCard';
import s from './circles.module.css';

/** The circle's last 50 activity items with reactions (C1, C2). Also runs the opportunistic >60-day clean-up once. */
export function ActivityList({ cid }: { cid: string }) {
  const { user } = useAuth();
  const uid = user?.uid ?? '';
  const activity = useActivity(cid);
  const members = useMembers(cid);
  const current = useMemo(() => new Set(members.data.map((m) => m.uid)), [members.data]);
  useEffect(() => {
    void cleanupActivity(cid);
  }, [cid]);

  const toggle = (a: Activity, emoji: string) => {
    const mine = a.reactions[uid] === emoji ? null : emoji;
    react(cid, a.id, uid, mine).catch((e: unknown) => toast(`Could not react: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' }));
  };

  if (activity.loading) return <Spinner />;
  if (activity.data.length === 0) return <EmptyState icon="sparkle" title="Nothing yet" description="Prayer requests, updates and new members show up here." />;
  return (
    <ul className={s.list} aria-label="Recent activity">
      {activity.data.map((a) => (
        <li key={a.id}>
          <Card variant="surface" className={s.activity} data-testid="activity-item">
            {a.type === 'verse' && a.verse ? <VerseActivityCard a={a} /> : <span>{a.summary}</span>}
            <span className={s.small}>{timeAgo(a.atMs)}</span>
            <div className={s.react}>
              {REACTIONS.map((e) => {
                const count = reactionCounts(a.reactions, current).find((r) => r.emoji === e)?.count ?? 0;
                return (
                  <button key={e} type="button" className={s.reactBtn} aria-pressed={a.reactions[uid] === e} aria-label={`React ${e}`} onClick={() => toggle(a, e)}>
                    {e}
                    {count > 0 ? ` ${count}` : ''}
                  </button>
                );
              })}
            </div>
          </Card>
        </li>
      ))}
    </ul>
  );
}
