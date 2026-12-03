/**
 * Derives everything Today and Progress show from the synced documents: port of Android `HabitRepository.compute`.
 * Pure: the same `sessions` / `chapterProgress` / `plans` docs give the same streaks and goal on every platform.
 */
import type { LastMode } from '../../data/schema';
import { addDays as addDaysIso, previousOrSame, type LocalDate, type Zone } from './dates';
import { newlyAchieved, type Milestone } from './milestones';
import { coverage, dailyActivity, goalProgress, heatmap, streaks, weekDots, weeklySummary } from './stats';
import {
  dayActivity,
  totalSeconds,
  type BookInfo,
  type ChapterEvent,
  type Coverage,
  type DailyGoal,
  type DayActivity,
  type GoalProgress,
  type GoalType,
  type Heatmap,
  type PlanDayProgress,
  type SessionRecord,
  type StreakRule,
  type StreakState,
  type WeekDot,
  type WeeklySummary,
} from './types';

export interface HabitSettings {
  goalType: GoalType;
  goalValue: number;
  streakRule: StreakRule;
}

export const goalOfSettings = (s: HabitSettings): DailyGoal => ({ type: s.goalType, value: s.goalValue });

export interface SessionLike {
  start: number;
  end: number;
  kind: string;
  seconds: number;
}
export interface ChapterProgressLike {
  id: string;
  readAt?: number | null;
  listenedAt?: number | null;
}

export interface HabitInputs {
  today: LocalDate;
  zone: Zone;
  /** 1 = Monday .. 7 = Sunday. */
  firstDayOfWeek: number;
  settings: HabitSettings;
  sessions: readonly SessionLike[];
  progress: readonly ChapterProgressLike[];
  /** Completion times (epoch ms) of every completed plan day, across plans. */
  planCompletions: readonly number[];
  todayPlan: PlanDayProgress;
  books: readonly BookInfo[];
  /** Weeks of heatmap to build (Android shows 26; the web Progress screen a year). */
  heatmapWeeks?: number;
}

export interface HabitStats {
  today: LocalDate;
  goal: DailyGoal;
  todayActivity: DayActivity;
  goalProgress: GoalProgress;
  streak: StreakState;
  weekDots: WeekDot[];
  daily: Map<LocalDate, DayActivity>;
  coverage: Coverage;
  heatmap: Heatmap;
  weekly: WeeklySummary;
  /** Same 7-day window ending a week earlier, for "this week vs last". */
  previousWeekly: WeeklySummary;
  totalMinutes: number;
  totalReadMinutes: number;
  totalListenMinutes: number;
  todayPlan: PlanDayProgress;
  /** Every chapter marked read or listened, with when (for the year in review). */
  chapterEvents: ChapterEvent[];
}

export function chapterEventsOf(progress: readonly ChapterProgressLike[]): ChapterEvent[] {
  const out: ChapterEvent[] = [];
  for (const r of progress) {
    const id = Number(r.id);
    if (!Number.isFinite(id)) continue;
    if (r.readAt != null) out.push({ chapterId: id, atMs: r.readAt, listened: false });
    if (r.listenedAt != null) out.push({ chapterId: id, atMs: r.listenedAt, listened: true });
  }
  return out;
}

export function sessionRecordsOf(sessions: readonly SessionLike[]): SessionRecord[] {
  return sessions.map((s) => ({ startMs: s.start, endMs: s.end, kind: s.kind === 'listen' ? 'listen' : 'read', seconds: s.seconds }));
}

export function computeHabit(i: HabitInputs): HabitStats {
  const ev = chapterEventsOf(i.progress);
  const daily = dailyActivity(sessionRecordsOf(i.sessions), ev, i.planCompletions, i.zone);
  const goal = goalOfSettings(i.settings);
  const streak = streaks(daily, i.today, i.settings.streakRule, goal, i.todayPlan);
  const rows = i.progress.map((p) => ({ chapterId: Number(p.id), readAt: p.readAt, listenedAt: p.listenedAt }));
  const all = [...daily.values()];
  const weekEnd = i.today;
  return {
    today: i.today,
    goal,
    todayActivity: daily.get(i.today) ?? dayActivity(i.today),
    goalProgress: goalProgress(daily.get(i.today), goal, i.todayPlan),
    streak,
    weekDots: weekDots(daily, i.today, streak, i.settings.streakRule, goal, i.firstDayOfWeek, i.todayPlan),
    daily,
    coverage: coverage(rows, i.books),
    heatmap: heatmap(daily, i.today, i.heatmapWeeks ?? 26, i.firstDayOfWeek),
    weekly: weeklySummary(daily, ev, weekEnd, i.zone),
    previousWeekly: weeklySummary(daily, ev, addDaysIso(weekEnd, -7), i.zone),
    totalMinutes: Math.trunc(all.reduce((a, d) => a + totalSeconds(d), 0) / 60),
    totalReadMinutes: Math.trunc(all.reduce((a, d) => a + d.readSeconds, 0) / 60),
    totalListenMinutes: Math.trunc(all.reduce((a, d) => a + d.listenSeconds, 0) / 60),
    todayPlan: i.todayPlan,
    chapterEvents: ev,
  };
}


/** Milestones reached by `stats` that are not stored yet (Android `HabitRepository.detectMilestones`). */
export function detectMilestones(stats: Pick<HabitStats, 'coverage' | 'streak'>, have: ReadonlySet<string>): Milestone[] {
  return newlyAchieved(stats.coverage, stats.streak.longest, have);
}

/** First day of week from the browser locale (Intl.Locale weekInfo), Monday when unknown. 1 = Monday .. 7 = Sunday. */
export function localeFirstDay(): number {
  try {
    const loc = new Intl.Locale(navigator.language) as Intl.Locale & { weekInfo?: { firstDay: number }; getWeekInfo?: () => { firstDay: number } };
    const info = loc.getWeekInfo?.() ?? loc.weekInfo;
    if (info && info.firstDay >= 1 && info.firstDay <= 7) return info.firstDay;
  } catch {
    /* ignore */
  }
  return 1;
}

export { previousOrSame };
export type { LastMode };
