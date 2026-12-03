/** React hooks over the plan catalog and the user's `plans` / `customPlans` docs. */
import { useEffect, useMemo, useRef, useState } from 'react';
import { useCollection, useUid, useWriter } from '../../data';
import { browserZone, msUntilMidnight, todayIn, type LocalDate } from '../habit/dates';
import { loadBundledPlans, parseCustomPlan, parsePlanText } from './catalog';
import type { Plan } from './model';
import { autoCompleted } from './schedule';
import {
  buildSubscribed,
  completedDaysOf,
  todayProgress,
  todayReadings,
  type ProgressMap,
  type SubDoc,
  type SubscribedPlan,
  type TodayPlanReading,
} from './subscribed';
import type { ChapterRef } from './model';

/** Today's local date; re-evaluated at local midnight and when the tab becomes visible again. */
export function useToday(zone: string = browserZone()): LocalDate {
  const [today, setToday] = useState(() => todayIn(zone));
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout>;
    const tick = () => {
      setToday(todayIn(zone));
      timer = setTimeout(tick, msUntilMidnight(zone));
    };
    timer = setTimeout(tick, msUntilMidnight(zone));
    const onVisible = () => {
      if (document.visibilityState === 'visible') setToday(todayIn(zone));
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      clearTimeout(timer);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [zone]);
  return today;
}

export function useBundledPlans(): { plans: Plan[]; loading: boolean } {
  const [plans, setPlans] = useState<Plan[] | null>(null);
  useEffect(() => {
    let live = true;
    loadBundledPlans().then(
      (p) => live && setPlans(p),
      () => live && setPlans([]),
    );
    return () => {
      live = false;
    };
  }, []);
  return { plans: plans ?? [], loading: plans === null };
}

export interface PlansModel {
  /** Bundled plans followed by the user's custom plans. */
  catalog: Plan[];
  bundled: Plan[];
  custom: Plan[];
  /** Subscribed plans in the order they were created. */
  subs: SubscribedPlan[];
  subDocs: SubDoc[];
  today: LocalDate;
  zone: string;
  loading: boolean;
  fromCache: boolean;
  hasPendingWrites: boolean;
}

const tryParse = (json: string): Plan | null => {
  try {
    return parsePlanText(json);
  } catch {
    return null;
  }
};

export function usePlans(): PlansModel {
  const zone = useMemo(() => browserZone(), []);
  const today = useToday(zone);
  const { plans: bundled, loading: bundledLoading } = useBundledPlans();
  const customDocs = useCollection('customPlans');
  const planDocs = useCollection('plans');

  const custom = useMemo(
    () =>
      customDocs.docs.flatMap((d) => {
        const p = parseCustomPlan(d.id, d.json, d);
        return p ? [{ ...p, id: d.id, custom: true }] : [];
      }),
    [customDocs.docs],
  );
  const catalog = useMemo(() => [...bundled, ...custom], [bundled, custom]);
  const subDocs = useMemo<SubDoc[]>(
    () =>
      [...planDocs.docs]
        .sort((a, b) => a.created.getTime() - b.created.getTime())
        .map((d) => ({ id: d.id, startDate: d.startDate, progress: d.progress, override: d.override })),
    [planDocs.docs],
  );
  const subs = useMemo(() => buildSubscribed(catalog, subDocs, tryParse, today), [catalog, subDocs, today]);
  return {
    catalog,
    bundled,
    custom,
    subs,
    subDocs,
    today,
    zone,
    loading: bundledLoading || customDocs.loading || planDocs.loading,
    fromCache: planDocs.fromCache,
    hasPendingWrites: planDocs.hasPendingWrites || customDocs.hasPendingWrites,
  };
}

/** Today's plan readings with per-chapter completion (from chapterProgress), and the plan goal progress. */
export function useTodayReadings(model: PlansModel): { readings: TodayPlanReading[]; progress: { done: number; total: number } } {
  const progress = useCollection('chapterProgress');
  return useMemo(() => {
    const byId = new Map(progress.docs.map((d) => [d.id, d]));
    const readings = todayReadings(model.subs, (c: ChapterRef) => byId.get(String(c.book * 1000 + c.chapter)), model.zone);
    return { readings, progress: todayProgress(readings) };
  }, [model.subs, model.zone, progress.docs]);
}

/** Subscribe / unsubscribe / manual day marks, and the automatic completion pass. */
export function usePlanActions() {
  const writer = useWriter('plans');
  const uid = useUid();
  return useMemo(
    () => ({
      subscribe: (planId: string, startDate: LocalDate) => writer.put({ startDate, mode: 'subscription', progress: {} }, planId),
      unsubscribe: (planId: string) => writer.remove(planId),
      setProgress: (planId: string, progress: ProgressMap) => writer.patch(planId, { progress }),
      setOverride: (planId: string, override: string) => writer.patch(planId, { override }),
      uid,
    }),
    [writer, uid],
  );
}

/**
 * The plan engine (Android `PlanRepository.autoComplete`): completes plan days whose chapters were read or listened since
 * the day began. Idempotent; safe to mount on any screen that shows plans.
 */
export function usePlanAutoComplete(model: PlansModel, enabled = true): void {
  const progress = useCollection('chapterProgress');
  const writer = useWriter('plans');
  const inFlight = useRef(new Set<string>());
  useEffect(() => {
    if (!enabled || model.loading || progress.loading) return;
    const byId = new Map(progress.docs.map((d) => [d.id, d]));
    const times = (c: ChapterRef) => byId.get(String(c.book * 1000 + c.chapter));
    for (const sp of model.subs) {
      const found = autoCompleted(sp.plan, sp.startDate, model.today, model.zone, times, completedDaysOf(sp));
      if (found.size === 0) continue;
      const key = `${sp.plan.id}:${[...found.keys()].join(',')}`;
      if (inFlight.current.has(key)) continue;
      inFlight.current.add(key);
      const doc = model.subDocs.find((s) => s.id === sp.plan.id);
      if (!doc) continue;
      const next: ProgressMap = {};
      for (const [k, v] of Object.entries(doc.progress)) next[k] = { completedAt: v.completedAt, via: v.via === 'listen' ? 'listen' : 'read' };
      const now = Date.now();
      for (const [day, via] of found) next[String(day)] = { completedAt: now, via };
      writer.patch(sp.plan.id, { progress: next }).catch(() => inFlight.current.delete(key));
    }
  }, [enabled, model.loading, model.subs, model.subDocs, model.today, model.zone, progress.loading, progress.docs, writer]);
}

