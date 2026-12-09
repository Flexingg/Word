import { useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { saveBook, useLocalBooks } from '../../lib/books/store';
import { LIMITS, allShared, defaultShares, progressLine, type Circle, type CircleBook, type Member, type Shares } from '../../lib/circles/model';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, Icon, IconButton, PageHeader, Sheet, Spinner, SyncBadge } from '../../ui';
import * as api from './api';
import { downloadCircleBookChapters } from './api2';
import { ActivityList } from './Activity';
import { useCircleCatechisms, useMembers, useMyCircles, useProgressDocs } from './hooks';
import { useCircleBooks } from './hooks2';
import { CatechismSection, QuestionOfWeekCard, catechismProgressLines } from './CatechismSection';
import type { CircleCatechism } from '../../lib/catechism/model';
import { InviteSheet } from './InviteSheet';
import { PrayerForm, PrayerListBody } from './Prayers';
import { VerseOfWeekCard } from './VerseOfWeek';
import { Avatar, Switch } from './ui';
import s from './circles.module.css';

const fail = (what: string) => (e: unknown) => toast(`${what}: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });

function SettingsSheet({ open, onClose, circle, mine }: { open: boolean; onClose: () => void; circle: Circle; mine: Member | undefined }) {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [name, setName] = useState(circle.name);
  const owner = !!user && circle.owners.includes(user.uid);
  const shares = mine?.shares ?? defaultShares();
  const lastOwner = owner && circle.owners.length === 1 && circle.members.length > 1;

  const change = (patch: Partial<Shares>) => {
    if (!user) return;
    api.setShares(circle.id, user.uid, { ...shares, ...patch }, shares).catch(fail('Could not save'));
  };
  const rename = () => {
    if (name.trim() && name.trim() !== circle.name) api.renameCircle(circle.id, name).then(() => toast('Renamed', { kind: 'success' }), fail('Could not rename'));
  };
  const leave = () => {
    if (!user) return;
    const last = circle.members.length <= 1;
    const msg = last ? `You are the last member. Leaving deletes "${circle.name}" and everything in it. This cannot be undone.` : `Leave "${circle.name}"? You will need a new invite link to rejoin.`;
    if (!window.confirm(msg)) return;
    api.leaveCircle(circle, user.uid).then(() => {
      onClose();
      navigate('/circles', { replace: true });
    }, fail('Could not leave'));
  };

  return (
    <Sheet open={open} onClose={onClose} title="Circle settings">
      <div className={s.form}>
        {owner && (
          <form
            className={s.inline}
            onSubmit={(e) => {
              e.preventDefault();
              rename();
            }}
          >
            <input className={s.input} aria-label="Circle name" value={name} maxLength={LIMITS.circleName} onChange={(e) => setName(e.target.value)} />
            <Button type="submit" variant="tonal" disabled={!name.trim() || name.trim() === circle.name}>
              Rename
            </Button>
          </form>
        )}
        <h3 className={s.sectionTitle}>What I share with this circle</h3>
        {circle.kind === 'couple' && (
          <Switch label="Share everything" checked={allShared(shares)} onChange={(v) => change({ progress: v, highlights: v, memory: v })} />
        )}
        <Switch label="Reading progress" hint="Streak, today's reading and plan day." checked={shares.progress} onChange={(v) => change({ progress: v })} />
        <Switch label="Highlights" hint="Your highlights in the circle's reader layer." checked={shares.highlights} onChange={(v) => change({ highlights: v })} />
        <Switch label="Memory verses and catechisms" hint="How many catechism questions you have memorized." checked={shares.memory} onChange={(v) => change({ memory: v })} />
        <p className={s.hint}>Notes and prayers are never shared automatically.</p>
        {lastOwner && <p className={s.hint}>You are the only owner. Make someone else an owner before you leave.</p>}
        <Button variant="danger" icon="sign-out" onClick={leave} disabled={lastOwner}>
          Leave circle
        </Button>
      </div>
    </Sheet>
  );
}

function MemberRow({ circle, m, myUid, owner, progress, catechisms }: { circle: Circle; m: Member; myUid: string; owner: boolean; progress: ReturnType<typeof useProgressDocs>['data']; catechisms: readonly CircleCatechism[] }) {
  const p = progress.get(m.uid);
  const memoryLines = catechismProgressLines(m, p, catechisms);
  const isOwner = circle.owners.includes(m.uid);
  const remove = () => {
    if (window.confirm(`Remove ${m.displayName} from "${circle.name}"?`)) api.removeMember(circle.id, m.uid).catch(fail('Could not remove'));
  };
  return (
    <li>
      <Card variant="surface" className={s.row} data-testid="circle-member">
        <Avatar name={m.displayName} photoUrl={m.photoUrl} />
        <span className={s.grow}>
          <span className={s.title}>
            {m.displayName}
            {m.uid === myUid ? ' (you)' : ''} {isOwner && <span className={s.badge}>Owner</span>}
          </span>
          <span className={`${s.muted} ${p?.todayDone && m.shares.progress ? s.done : ''}`} style={{ display: 'block' }}>
            {progressLine(p, m.shares.progress)}
          </span>
          {memoryLines.map((line) => (
            <span key={line} className={s.muted} style={{ display: 'block' }} data-testid="catechism-progress">
              {line}
            </span>
          ))}
        </span>
        {m.shares.progress && p && p.streak > 0 && (
          <span className={s.streak} title="Day streak">
            <Icon name="flame" size={16} />
            {p.streak}
          </span>
        )}
        {owner && m.uid !== myUid && (
          <>
            {!isOwner && <IconButton icon="star" label={`Make ${m.displayName} an owner`} size="sm" onClick={() => api.setOwner(circle.id, m.uid, true).catch(fail('Could not update'))} />}
            {!isOwner && <IconButton icon="trash" label={`Remove ${m.displayName}`} size="sm" onClick={remove} />}
          </>
        )}
      </Card>
    </li>
  );
}

/** /circles/:cid */
export default function CircleHome() {
  const { cid } = useParams();
  const navigate = useNavigate();
  const { user } = useAuth();
  const circles = useMyCircles();
  const members = useMembers(cid);
  const progress = useProgressDocs(cid);
  const circleBooks = useCircleBooks(cid);
  const localBooks = useLocalBooks();
  const catechisms = useCircleCatechisms(cid);
  const [inviting, setInviting] = useState(false);
  const [settings, setSettings] = useState(false);
  const [adding, setAdding] = useState(false);
  const [downloadingId, setDownloadingId] = useState<string | null>(null);

  const circle = circles.data.find((c) => c.id === cid);
  if (circles.loading) {
    return (
      <div className={s.center}>
        <Spinner />
      </div>
    );
  }
  if (!circle || !user) {
    return <EmptyState icon="user" title="Circle not found" description="You may have left it, or the link is wrong." action={<Button to="/circles">Back to circles</Button>} />;
  }
  const owner = circle.owners.includes(user.uid);
  const mine = members.data.find((m) => m.uid === user.uid);
  const me = api.whoOf(user);
  const installedIds = new Set(localBooks.books.map((b) => b.id));

  const downloadBook = async (b: CircleBook) => {
    setDownloadingId(b.id);
    try {
      const chapters = await downloadCircleBookChapters(circle.id, b.id);
      if (chapters.length === 0) throw new Error('No chapters found');
      await saveBook(
        {
          id: b.id,
          title: b.title,
          author: b.author,
          language: b.language,
          about: b.about,
          format: b.format,
          contentHash: b.contentHash,
          sectionCount: chapters.length,
          toc: b.toc,
          importedAt: Date.now(),
          cloudSynced: false,
        },
        chapters,
      );
      toast(`Downloaded ${b.title}`, { kind: 'success' });
      navigate(`/books/${b.id}/0`);
    } catch (e) {
      fail('Could not download book')(e);
    } finally {
      setDownloadingId(null);
    }
  };

  return (
    <div className={s.page}>
      <PageHeader
        title={circle.name}
        subtitle={`${circle.kind === 'couple' ? 'Couple' : 'Group'} · ${circle.members.length} ${circle.members.length === 1 ? 'member' : 'members'}`}
        actions={
          <>
            <IconButton icon="arrow-left" label="All circles" to="/circles" />
            <IconButton icon="settings" label="Circle settings" onClick={() => setSettings(true)} />
          </>
        }
      />

      <section className={s.section} aria-label="Members">
        <div className={s.sectionHead}>
          <h2 className={s.sectionTitle}>Members</h2>
          {owner && (
            <Button size="sm" icon="plus" variant="tonal" onClick={() => setInviting(true)}>
              Invite
            </Button>
          )}
        </div>
        {members.loading ? (
          <Spinner />
        ) : (
          <ul className={s.list}>
            {members.data.map((m) => (
              <MemberRow key={m.uid} circle={circle} m={m} myUid={user.uid} owner={owner} progress={progress.data} catechisms={catechisms.data} />
            ))}
          </ul>
        )}
      </section>

      <VerseOfWeekCard circle={circle} />
      <QuestionOfWeekCard circle={circle} catechisms={catechisms.data} />
      <CatechismSection circle={circle} catechisms={catechisms.data} loading={catechisms.loading} />

      <section className={s.section} aria-label="Together">
        <h2 className={s.sectionTitle}>Together</h2>
        <div className={s.actions}>
          {circle.kind === 'couple' && (
            <Button size="sm" icon="notes" to={`/circles/${circle.id}/journal`}>
              Today&apos;s journal
            </Button>
          )}
          <Button size="sm" variant="tonal" icon="notes" to={`/circles/${circle.id}/notes`}>
            Shared notes
          </Button>
          <Button size="sm" variant="tonal" icon="read" to={`/circles/${circle.id}/studies`}>
            Studies
          </Button>
          <Button size="sm" variant="tonal" icon="plans" to={`/circles/${circle.id}/plans`}>
            Plans together
          </Button>
        </div>
      </section>

      {circleBooks.data.length > 0 && (
        <section className={s.section} aria-label="Shared books">
          <div className={s.sectionHead}>
            <h2 className={s.sectionTitle}>Shared books</h2>
            <Button size="sm" variant="ghost" to="/books">
              Library
            </Button>
          </div>
          <ul className={s.list}>
            {circleBooks.data.map((b) => {
              const installed = installedIds.has(b.id);
              return (
                <li key={b.id}>
                  <Card variant="surface" className={s.row}>
                    <span className={s.grow}>
                      <span className={s.title}>{b.title}</span>
                      <span className={s.muted} style={{ display: 'block' }}>
                        {[b.author, `${b.sectionCount} ${b.sectionCount === 1 ? 'section' : 'sections'}`].filter(Boolean).join(' · ')}
                      </span>
                    </span>
                    {installed ? (
                      <Button size="sm" variant="tonal" icon="read" to={`/books/${b.id}/0`}>
                        Read
                      </Button>
                    ) : (
                      <Button size="sm" variant="tonal" icon="download" loading={downloadingId === b.id} onClick={() => void downloadBook(b)}>
                        Download
                      </Button>
                    )}
                  </Card>
                </li>
              );
            })}
          </ul>
        </section>
      )}

      <section className={s.section} aria-label="Prayer list">
        <div className={s.sectionHead}>
          <h2 className={s.sectionTitle}>Prayer list</h2>
          <Button size="sm" icon="plus" variant="tonal" onClick={() => setAdding(true)}>
            Add
          </Button>
        </div>
        <PrayerListBody circle={circle} limit={3} />
        <Button variant="ghost" size="sm" to={`/circles/${circle.id}/prayers`}>
          Open prayer list and answered
        </Button>
      </section>

      <section className={s.section} aria-label="Recent activity">
        <h2 className={s.sectionTitle}>Recent activity</h2>
        <ActivityList cid={circle.id} />
      </section>

      <SyncBadge fromCache={members.fromCache} hasPendingWrites={false} />
      {owner && <InviteSheet open={inviting} onClose={() => setInviting(false)} cid={circle.id} circleName={circle.name} />}
      {settings && <SettingsSheet open onClose={() => setSettings(false)} circle={circle} mine={mine} />}
      <PrayerForm open={adding} onClose={() => setAdding(false)} circle={circle} me={me} />
    </div>
  );
}
