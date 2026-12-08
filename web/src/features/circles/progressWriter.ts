/**
 * Keeps circles/{cid}/progress/{uid} current while `shares.progress` is on for that circle, from the app's existing
 * habit and plan data. Mounted once for the whole signed-in app (app/HabitEngines.tsx). Writes on load and whenever
 * the streak, today's reading or the plan day changes; unchanged data is not rewritten.
 */
import { useEffect, useMemo } from 'react';
import { useAuth } from '../../auth/AuthContext';
import { useCollection } from '../../data';
import { books, formatPassage } from '../../lib/bible';
import { startOfDayMs } from '../../lib/habit/dates';
import type { HabitModel } from '../../lib/habit/hooks';
import type { PlansModel } from '../../lib/plans/hooks';
import { todayDayOf } from '../../lib/plans/subscribed';
import { buildProgress, sameProgress, type ProgressPayload } from '../../lib/circles/model';
import { writeProgress } from './api';
import { useMyCircles, useMyProgressSwitches } from './hooks';

const lastWritten = new Map<string, ProgressPayload>();

export function useCircleProgressPayload(plans: PlansModel, habit: HabitModel): ProgressPayload | null {
  const chapters = useCollection('chapterProgress');
  const { today, zone } = plans;
  const streak = habit.stats.streak.current;
  const todayDone = habit.stats.streak.todayDone;
  const loading = habit.loading || chapters.loading;
  return useMemo(() => {
    if (loading) return null;
    const since = startOfDayMs(today, zone);
    const passages = chapters.docs
      .filter((c) => Math.max(c.readAt ?? 0, c.listenedAt ?? 0) >= since)
      .sort((a, b) => Math.max(a.readAt ?? 0, a.listenedAt ?? 0) - Math.max(b.readAt ?? 0, b.listenedAt ?? 0))
      .flatMap((c) => {
        const id = Number(c.id);
        const book = Math.floor(id / 1000);
        const chapter = id % 1000;
        return books.get(book) ? [formatPassage(books.name(book), chapter)] : [];
      });
    const sub = plans.subs.find((s) => todayDayOf(s) >= 1 && todayDayOf(s) <= s.plan.days.length);
    return buildProgress({ streak, todayDone, todayPassages: passages, planName: sub?.plan.name ?? null, planDay: sub ? todayDayOf(sub) : null });
  }, [loading, today, zone, chapters.docs, plans.subs, streak, todayDone]);
}

export function useCircleProgressWriter(plans: PlansModel, habit: HabitModel): void {
  const { user } = useAuth();
  const uid = user?.uid;
  const circles = useMyCircles();
  const switches = useMyProgressSwitches(circles.data, uid);
  const payload = useCircleProgressPayload(plans, habit);
  useEffect(() => {
    if (!uid || !payload) return;
    for (const [cid, on] of switches) {
      if (!on) {
        lastWritten.delete(`${uid}/${cid}`);
        continue;
      }
      const key = `${uid}/${cid}`;
      const prev = lastWritten.get(key);
      if (prev && sameProgress(prev, payload)) continue;
      lastWritten.set(key, payload);
      writeProgress(cid, uid, payload).catch(() => lastWritten.delete(key));
    }
  }, [uid, payload, switches]);
}
