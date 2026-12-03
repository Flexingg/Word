/** React hooks that derive the habit stats from the synced documents and run the milestone engine. */
import { useEffect, useMemo, useRef } from 'react';
import { useCollection, useSetting, useWriter } from '../../data';
import { books } from '../bible';
import { useTodayReadings, type PlansModel } from '../plans/hooks';
import { computeHabit, detectMilestones, localeFirstDay, type HabitStats } from './assemble';
import { milestoneById } from './milestones';
import type { BookInfo } from './types';

export const BOOK_INFOS: BookInfo[] = books.books.map((b) => ({ id: b.id, name: b.name, chapterCount: b.chapters, isNewTestament: b.testament === 'NT' }));

export interface HabitModel {
  stats: HabitStats;
  /** True until sessions, chapter progress and plans have all delivered their first snapshot. */
  loading: boolean;
  fromCache: boolean;
  hasPendingWrites: boolean;
}

/** Live stats for Today and Progress (Android `HabitRepository.stats`). */
export function useHabit(plans: PlansModel, opts: { heatmapWeeks?: number } = {}): HabitModel {
  const sessions = useCollection('sessions');
  const progress = useCollection('chapterProgress');
  const goalType = useSetting((s) => s.habit.goalType);
  const goalValue = useSetting((s) => s.habit.goalValue);
  const streakRule = useSetting((s) => s.habit.streakRule);
  const { progress: todayPlan } = useTodayReadings(plans);
  const firstDay = useMemo(() => localeFirstDay(), []);
  const completions = useMemo(
    () => plans.subDocs.flatMap((s) => Object.values(s.progress).map((p) => p.completedAt)),
    [plans.subDocs],
  );
  const stats = useMemo(
    () =>
      computeHabit({
        today: plans.today,
        zone: plans.zone,
        firstDayOfWeek: firstDay,
        settings: { goalType, goalValue, streakRule },
        sessions: sessions.docs,
        progress: progress.docs,
        planCompletions: completions,
        todayPlan,
        books: BOOK_INFOS,
        heatmapWeeks: opts.heatmapWeeks,
      }),
    [plans.today, plans.zone, firstDay, goalType, goalValue, streakRule, sessions.docs, progress.docs, completions, todayPlan, opts.heatmapWeeks],
  );
  return {
    stats,
    loading: sessions.loading || progress.loading || plans.loading,
    fromCache: sessions.fromCache || progress.fromCache,
    hasPendingWrites: sessions.hasPendingWrites || progress.hasPendingWrites,
  };
}

/** Records milestones when they are reached (Android `HabitEngine.sync` -> `detectMilestones`). Idempotent. */
export function useMilestoneEngine(model: HabitModel, enabled = true): void {
  const milestones = useCollection('milestones');
  const writer = useWriter('milestones');
  const written = useRef(new Set<string>());
  useEffect(() => {
    if (!enabled || model.loading || milestones.loading) return;
    const have = new Set(milestones.docs.map((m) => m.id));
    for (const m of detectMilestones(model.stats, have)) {
      if (written.current.has(m.id)) continue;
      written.current.add(m.id);
      writer.put({ achievedAt: Date.now(), seen: false }, m.id).done.catch(() => written.current.delete(m.id));
    }
  }, [enabled, model.loading, model.stats, milestones.loading, milestones.docs, writer]);
}

/** Achieved milestones, newest first, with their definitions (unknown ids are dropped, as on Android). */
export function useMilestones() {
  const { docs, loading } = useCollection('milestones');
  const writer = useWriter('milestones');
  const list = useMemo(
    () =>
      docs
        .flatMap((d) => {
          const m = milestoneById(d.id);
          return m ? [{ milestone: m, achievedAt: d.achievedAt, seen: d.seen }] : [];
        })
        .sort((a, b) => b.achievedAt - a.achievedAt),
    [docs],
  );
  return { list, loading, markSeen: (id: string) => writer.patch(id, { seen: true }) };
}
