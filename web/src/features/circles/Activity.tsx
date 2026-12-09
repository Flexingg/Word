import { useEffect, useMemo } from 'react';
import { Link } from 'react-router';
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
            {a.type === 'verse' && a.verse ? (
              <VerseActivityCard a={a} />
            ) : a.bookQuote ? (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                <span>{a.summary}</span>
                <Link
                  to={`/books/${a.bookQuote.bookId}/${a.bookQuote.section}${a.bookQuote.start > 0 ? `?block=${a.bookQuote.start}` : ''}`}
                  style={{
                    display: 'block',
                    padding: '10px 12px',
                    borderRadius: 'var(--radius-sm)',
                    background: 'var(--surface-2)',
                    textDecoration: 'none',
                    color: 'inherit',
                  }}
                >
                  <div style={{ fontSize: '0.8rem', fontWeight: 600, color: 'var(--primary)' }}>
                    {a.bookQuote.bookTitle} · §{a.bookQuote.section + 1}
                    {a.bookQuote.start > 0 ? `, ¶${a.bookQuote.start}` : ''}
                  </div>
                  {a.bookQuote.quote && (
                    <div style={{ fontStyle: 'italic', marginTop: 4 }}>“{a.bookQuote.quote}”</div>
                  )}
                  {a.bookQuote.comment && (
                    <div className={s.muted} style={{ marginTop: 4 }}>{a.bookQuote.comment}</div>
                  )}
                </Link>
              </div>
            ) : (
              <span>{a.summary}</span>
            )}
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
