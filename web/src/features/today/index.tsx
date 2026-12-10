import { lazy, Suspense } from 'react';
import { Link } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { useSetting } from '../../data';
import { books, formatPassage, readPath } from '../../lib/bible';
import { useHabit, useMilestoneEngine } from '../../lib/habit/hooks';
import { usePlanAutoComplete, usePlans, useTodayReadings } from '../../lib/plans/hooks';
import { loadResume } from '../../lib/audio/resume';
import { player, usePlayer, usePosition } from '../../lib/stores';
import { Button, Card, Icon, PageHeader, Spinner } from '../../ui';
import { DayNoteCard } from './DayNoteCard';
import { GoalRing } from './GoalRing';
import { MilestoneHost } from './MilestoneHost';
import { PlanReadings } from './PlanReadings';
import { ReminderPrompt } from './ReminderPrompt';
import { StreakCard } from './StreakCard';
import { VerseCard } from './VerseCard';
import s from './today.module.css';

const MemoryDueCard = lazy(() => import('../memory/DueCard'));
const CirclesCard = lazy(() => import('../circles/TodayCard'));

function greeting(d = new Date()): string {
  const h = d.getHours();
  return h < 5 ? 'Peace to you' : h < 12 ? 'Good morning' : h < 18 ? 'Good afternoon' : 'Good evening';
}

/** Today: continue card, daily goal ring, streak, verse of the day, today's plan readings, today's note, the reminder prompt and milestone celebrations. */
export default function TodayPage() {
  const { user } = useAuth();
  const pos = usePosition();
  const lastMode = useSetting((x) => x.lastMode);
  const plans = usePlans();
  const model = useHabit(plans);
  const { readings } = useTodayReadings(plans);
  useMilestoneEngine(model);
  usePlanAutoComplete(plans);

  const first = (user?.displayName ?? '').split(' ')[0];
  const listenFirst = lastMode === 'listen';
  const playerIdle = usePlayer((p) => p.chapter === null);
  // Last listened chapter on this device (audio engine's resume point). When listening was the last thing done and it is
  // newer than the reading position, the card continues the listening instead.
  const resume = listenFirst ? loadResume() : null;
  const resumeListening = resume !== null && resume.updatedAt >= pos.updatedAt;
  const fresh = pos.updatedAt === 0 && !resumeListening;
  const target = resumeListening ? { book: resume.book, chapter: resume.chapter, verse: 1 } : fresh ? { book: 43, chapter: 1, verse: 1 } : pos;
  const where = formatPassage(books.name(target.book), target.chapter);
  const listen = () => {
    if (resumeListening && playerIdle) player.resume();
    else player.play({ book: target.book, chapter: target.chapter });
  };
  const { stats } = model;

  const readBtn = (
    <Button to={readPath({ book: target.book, chapter: target.chapter, verse: target.verse })} icon="read" variant={listenFirst ? 'tonal' : 'filled'}>
      Read
    </Button>
  );
  const listenBtn = (
    <Button icon="listen" variant={listenFirst ? 'filled' : 'tonal'} onClick={listen}>
      Listen
    </Button>
  );

  return (
    <>
      <PageHeader title={first ? `${greeting()}, ${first}` : greeting()} subtitle="A few quiet minutes in the Word" />

      <Card variant="tonal" padding="lg" className={s.hero} data-testid="continue-card">
        <span className={s.heroEyebrow}>{fresh ? 'Begin' : 'Continue'}</span>
        <h2 className={s.heroTitle}>{where}</h2>
        <p className={s.heroText}>
          {resumeListening ? 'Keep listening where you stopped.' : fresh ? 'A good place to start: the Gospel of John.' : target.verse > 1 ? `Pick up at verse ${target.verse}.` : 'Pick up exactly where you left off.'}
        </p>
        <div className={s.heroActions}>
          {listenFirst ? (
            <>
              {listenBtn}
              {readBtn}
            </>
          ) : (
            <>
              {readBtn}
              {listenBtn}
            </>
          )}
        </div>
      </Card>

      <div className={s.board}>
        {model.loading ? (
          <div className={s.loading}>
            <Spinner />
          </div>
        ) : (
          <>
            <div className={s.grid}>
              <Card variant="surface" className={s.tile}>
                <GoalRing progress={stats.goalProgress} />
                <div>
                  <h3 className={s.tileTitle}>Daily goal</h3>
                  <p className={s.muted}>
                    {stats.goal.type === 'minutes'
                      ? `${stats.goal.value} minutes`
                      : stats.goal.type === 'chapters'
                        ? `${stats.goal.value} ${stats.goal.value === 1 ? 'chapter' : 'chapters'}`
                        : 'Today’s plan reading'}
                  </p>
                </div>
              </Card>
              <Link to="/progress" className={s.progressLink} aria-label="Open progress">
                <Icon name="progress" size={28} />
                <span>
                  <strong>{stats.weekly.readMinutes + stats.weekly.listenMinutes} min</strong>
                  <br />
                  this week
                </span>
              </Link>
            </div>
            <StreakCard streak={stats.streak} dots={stats.weekDots} />
          </>
        )}

        <VerseCard date={plans.today} />
        <Suspense fallback={null}>
          <MemoryDueCard />
        </Suspense>
        <PlanReadings readings={readings} hasSubscriptions={plans.subs.length > 0} />
        <DayNoteCard date={plans.today} />
        <ReminderPrompt />
        <Suspense fallback={null}>
          <CirclesCard />
        </Suspense>
      </div>
      <MilestoneHost />
    </>
  );
}
