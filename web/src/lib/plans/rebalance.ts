/**
 * Catch-up options for a plan that fell behind: port of Android `PlanRebalance`. Both return a new plan; days before
 * today keep their numbers (missed ones become empty "moved" days, so history and progress stay valid) and nothing is lost.
 */
import { dayChapters, isEmptyDay, planDay, type ChapterRef, type Plan, type PlanDay } from './model';
import { sectionsOf } from './json';
import { missedDays } from './schedule';
import { split } from './splitter';

const dayOf = (day: number, chapters: readonly ChapterRef[], bookName: (id: number) => string): PlanDay => ({
  day,
  sections: sectionsOf(chapters, bookName),
});

/**
 * "Spread missed readings over the remaining days": the chapters of missed days plus the chapters of the not-yet-done days
 * from `todayDay` on are redistributed, evenly by `weight`, over those same open days. The end date does not change. If no
 * open day is left (the plan's end has passed), this falls back to `shiftEndDate`.
 */
export function spread(
  plan: Plan,
  completed: ReadonlySet<number>,
  todayDay: number,
  bookName: (id: number) => string,
  weight: (c: ChapterRef) => number = () => 1,
): Plan {
  const missed = missedDays(plan, completed, todayDay);
  if (missed.length === 0) return plan;
  const open = plan.days.filter((d) => d.day >= todayDay && !completed.has(d.day) && !isEmptyDay(d));
  if (open.length === 0) return shiftEndDate(plan, completed, todayDay, bookName);
  const pool = [...missed.flatMap((m) => dayChapters(planDay(plan, m)!)), ...open.flatMap(dayChapters)];
  const groups = split(pool, open.length, weight);
  const byDay = new Map<number, PlanDay>();
  open.forEach((d, i) => {
    // If there are fewer chapters than open days, trailing open days become empty.
    byDay.set(d.day, dayOf(d.day, groups[i] ?? [], bookName));
  });
  const missedSet = new Set(missed);
  return {
    ...plan,
    days: plan.days.map((d) => (missedSet.has(d.day) ? { day: d.day, sections: [] } : (byDay.get(d.day) ?? d))),
  };
}

/**
 * "Shift my end date": missed days are done first, starting on `todayDay`, and every later day moves back by as many days
 * as needed. Days already completed ahead of time keep their place. The plan gets longer.
 */
export function shiftEndDate(plan: Plan, completed: ReadonlySet<number>, todayDay: number, bookName: (id: number) => string): Plan {
  const missed = missedDays(plan, completed, todayDay);
  if (missed.length === 0) return plan;
  const queue: ChapterRef[][] = [];
  for (const m of missed) queue.push(dayChapters(planDay(plan, m)!));
  for (const d of plan.days) if (d.day >= todayDay && !completed.has(d.day) && !isEmptyDay(d)) queue.push(dayChapters(d));

  const missedSet = new Set(missed);
  const result: PlanDay[] = [];
  for (const d of plan.days.filter((x) => x.day < todayDay)) result.push(missedSet.has(d.day) ? { day: d.day, sections: [] } : d);
  // Pad if todayDay is beyond the current plan end.
  let day = result.length + 1;
  while (day < todayDay) {
    result.push({ day, sections: [] });
    day++;
  }
  const future = new Map(plan.days.filter((d) => d.day >= todayDay).map((d) => [d.day, d]));
  day = todayDay;
  const total = plan.days.length;
  while (queue.length > 0 || day <= total) {
    const existing = future.get(day);
    if (existing && completed.has(day)) {
      result.push(existing); // read ahead: stays put
    } else if (queue.length > 0) {
      result.push(dayOf(day, queue.shift()!, bookName));
    } else {
      result.push({ day, sections: [] });
    }
    day++;
  }
  // Trailing empty days add nothing; trim them (but never below the original length).
  while (result.length > total && isEmptyDay(result[result.length - 1]!)) result.pop();
  return { ...plan, days: result };
}
