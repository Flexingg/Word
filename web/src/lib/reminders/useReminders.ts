import { useCallback, useEffect, useMemo, useRef } from 'react';
import { useCollection, useSettings, useUid } from '../../data';
import { useMemoryDue } from '../../features/memory/hooks';
import { books, formatPassage } from '../bible';
import type { HabitModel } from '../habit/hooks';
import { weeklyTotalMinutes } from '../habit/types';
import { nextUndone, readingComplete } from '../plans/subscribed';
import { useTodayReadings, type PlansModel } from '../plans/hooks';
import { usePosition } from '../stores';
import { applyBadge, resetBadge } from './badge';
import { showBanner } from './banner';
import { badgeCount, computeDue, duePrayerCount, type PrayerLite } from './due';
import { showSystemNotification } from './notify';
import { lastWeeklyDate, loadShown, markShown } from './store';

/** How often a running page re-checks (the clock is also checked when the page becomes visible or focused). */
export const CHECK_EVERY_MS = 30_000;

/**
 * The in-app reminders engine. While Word is open (and when it is opened or focused again) it works out which reminders are
 * due (daily habit, prayers, weekly summary), shows each occurrence once as an in-app banner (plus a system notification
 * when the tab is in the background and permission was granted) and keeps the app badge at the number of memory cards and
 * prayers that are waiting. There is no push server: nothing happens while Word is closed.
 */
export function useReminderEngine(plans: PlansModel, habit: HabitModel): void {
  const uid = useUid();
  const { settings, loaded } = useSettings();
  const sessions = useCollection('sessions');
  const prayers = useCollection('prayers');
  const people = useCollection('prayerPeople');
  const groups = useCollection('prayerGroups');
  const { readings } = useTodayReadings(plans);
  const pos = usePosition();
  const memoryDue = useMemoryDue();

  const prayerLites = useMemo<PrayerLite[]>(() => {
    const person = new Map(people.docs.map((p) => [p.id, p.name]));
    const group = new Map(groups.docs.map((g) => [g.id, g.name]));
    return prayers.docs.map((p) => ({
      id: p.id,
      title: p.title,
      details: p.details,
      who: (p.personId && person.get(p.personId)) || (p.groupId && group.get(p.groupId)) || null,
      answered: p.status === 'answered',
      lastPrayed: p.lastPrayed,
      reminders: p.reminders,
    }));
  }, [prayers.docs, people.docs, groups.docs]);

  const target = useMemo(() => {
    const r = readings.find((x) => !readingComplete(x));
    const c = r ? nextUndone(r) : undefined;
    if (c) return formatPassage(books.name(c.book), c.chapter);
    return pos.updatedAt === 0 ? null : formatPassage(books.name(pos.book), pos.chapter);
  }, [readings, pos.book, pos.chapter, pos.updatedAt]);

  const ready = loaded && !habit.loading && !sessions.loading && !prayers.loading && !people.loading && !groups.loading;
  const stats = habit.stats;
  const latest = useRef({ uid, ready, settings, stats, sessions: sessions.docs, prayerLites, target, memoryDue, zone: plans.zone });
  latest.current = { uid, ready, settings, stats, sessions: sessions.docs, prayerLites, target, memoryDue, zone: plans.zone };

  const check = useCallback(() => {
    const c = latest.current;
    if (!c.ready) return;
    const now = Date.now();
    const shown = loadShown(c.uid, now);
    const w = c.stats.weekly;
    const due = computeDue(
      {
        now,
        zone: c.zone,
        habit: c.settings.habit,
        goalMet: c.stats.goalProgress.met,
        sessionStarts: c.sessions.map((s) => s.start),
        target: c.target,
        streak: c.stats.streak.current,
        prayers: c.prayerLites,
        weekly: {
          totalMinutes: weeklyTotalMinutes(w),
          chaptersCompleted: w.chaptersCompleted,
          topBookName: w.topBook !== null ? books.name(w.topBook) : null,
          topBookChapters: w.topBookChapters,
        },
        lastWeeklyDate: lastWeeklyDate(shown),
      },
      shown,
    );
    for (const d of due) {
      markShown(c.uid, d.key, now);
      showBanner(d);
      if (typeof document !== 'undefined' && document.visibilityState === 'hidden') void showSystemNotification(d);
    }
    applyBadge(badgeCount(c.memoryDue, duePrayerCount(c.prayerLites, now, c.zone)));
  }, []);

  // Re-check whenever the inputs change (settings edits, a goal being met, a prayer being marked prayed, ...).
  useEffect(() => {
    check();
  }, [check, ready, settings.habit, stats.goalProgress.met, stats.weekly, stats.streak.current, sessions.docs, prayerLites, target, memoryDue]);

  // ... and on a timer, when the page comes back to the foreground, and when the browser restores it from the cache.
  useEffect(() => {
    const t = setInterval(check, CHECK_EVERY_MS);
    const onVisible = () => {
      if (document.visibilityState === 'visible') check();
    };
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('focus', check);
    window.addEventListener('pageshow', check);
    return () => {
      clearInterval(t);
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('focus', check);
      window.removeEventListener('pageshow', check);
    };
  }, [check]);

  useEffect(() => () => resetBadge(), []);
}
