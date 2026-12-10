/**
 * Which reminders are due right now. Pure: the clock, the zone and every input are arguments, so day boundaries and DST
 * are testable. A reminder is due when its time today has passed, it is not more than 3 hours late (6 for the weekly
 * summary, as on Android) and it has not been shown yet (`delivered` holds the occurrence keys already shown).
 */
import { daysBetween, dayOfWeek, localDateOf, minusDays, startOfDayMs, type LocalDate, type Zone } from '../habit/dates';
import { dailyMessage, prayerTitle, weeklyMessage, type Message, type WeeklyFacts } from './copy';
import { learnReminderTime, type LearnedTime } from './learner';
import { WEEKLY_MAX_LATE_MS, WEEKLY_MINUTE, shouldShowLate, wallMs } from './time';

export type ReminderKind = 'daily' | 'prayer' | 'weekly';

export interface DueReminder {
  /** One key per occurrence (`daily:2026-10-12`); stored once shown so it never repeats. */
  key: string;
  kind: ReminderKind;
  title: string;
  body: string;
  /** In-app route that opens when the reminder is tapped. */
  url: string;
  dueAt: number;
  prayerId?: string;
}

export interface PrayerReminderLite {
  minuteOfDay: number;
  /** Bit 0 = Monday .. bit 6 = Sunday; 0 = once on `date`. */
  days: number;
  date?: string | undefined;
  enabled: boolean;
}

export interface PrayerLite {
  id: string;
  title: string;
  details?: string;
  /** Person or group the prayer is for, when there is one. */
  who: string | null;
  answered: boolean;
  lastPrayed?: number | undefined;
  reminders: readonly PrayerReminderLite[];
}

export interface HabitReminderSettings {
  remindersEnabled: boolean;
  reminderMode: 'auto' | 'fixed';
  fixedReminderMinute: number;
  weeklySummary: boolean;
}

export interface DueInput {
  now: number;
  zone: Zone;
  habit: HabitReminderSettings;
  /** Today's goal is already met: no daily reminder. */
  goalMet: boolean;
  /** Start times (ms) of recent reading and listening sessions, for "learn my usual time". */
  sessionStarts: readonly number[];
  /** What the daily reminder points at ("John 11"), and the streak for the wording. */
  target: string | null;
  streak: number;
  prayers: readonly PrayerLite[];
  weekly: WeeklyFacts | null;
  /** Local date of the last weekly summary shown, if any. */
  lastWeeklyDate: LocalDate | null;
}

/** The time of the daily reminder in the current settings (minutes after midnight). */
export function dailyReminderTime(h: HabitReminderSettings, sessionStarts: readonly number[], zone: Zone, now: number): LearnedTime {
  return h.reminderMode === 'fixed' ? { minute: h.fixedReminderMinute, learned: false } : learnReminderTime(sessionStarts, zone, now);
}

/** Bit 0 = Monday .. bit 6 = Sunday for a local date. */
export const dayBitOf = (date: LocalDate): number => 1 << (dayOfWeek(date) - 1);

/** True when a prayer reminder fires on this local date. */
export function reminderFiresOn(r: PrayerReminderLite, date: LocalDate): boolean {
  if (!r.enabled) return false;
  if (r.days === 0) return r.date === date;
  return (r.days & dayBitOf(date)) !== 0;
}

export function computeDue(i: DueInput, delivered: ReadonlySet<string>): DueReminder[] {
  const out: DueReminder[] = [];
  const today = localDateOf(i.now, i.zone);
  const yesterday = minusDays(today, 1);

  // Daily habit reminder: once a day, never when the goal is already met (Android `ReminderPlanner.shouldRemind`).
  if (i.habit.remindersEnabled && !i.goalMet) {
    const key = `daily:${today}`;
    const at = wallMs(today, dailyReminderTime(i.habit, i.sessionStarts, i.zone, i.now).minute, i.zone);
    if (!delivered.has(key) && shouldShowLate(i.now, at)) {
      const m = dailyMessage(today, i.target, i.streak);
      out.push({ key, kind: 'daily', ...m, url: '/', dueAt: at });
    }
  }

  // Prayer reminders: yesterday too, so one set for 23:30 still shows when Word is opened at 00:10.
  for (const p of i.prayers) {
    if (p.answered) continue;
    p.reminders.forEach((r, idx) => {
      for (const date of [yesterday, today]) {
        if (!reminderFiresOn(r, date)) continue;
        const key = `prayer:${p.id}:${idx}:${date}`;
        const at = wallMs(date, r.minuteOfDay, i.zone);
        if (delivered.has(key) || !shouldShowLate(i.now, at)) continue;
        out.push({ key, kind: 'prayer', title: prayerTitle(p.who), body: [p.title, p.details?.trim()].filter(Boolean).join('\n'), url: `/prayer/${p.id}`, dueAt: at, prayerId: p.id });
      }
    });
  }

  // Weekly summary: Sunday 18:30, at most every 6 days.
  if (i.habit.weeklySummary && i.weekly) {
    for (const date of [yesterday, today]) {
      if (dayOfWeek(date) !== 7) continue;
      const key = `weekly:${date}`;
      const at = wallMs(date, WEEKLY_MINUTE, i.zone);
      if (delivered.has(key) || !shouldShowLate(i.now, at, WEEKLY_MAX_LATE_MS)) continue;
      if (i.lastWeeklyDate && daysBetween(i.lastWeeklyDate, date) < 6) continue;
      const m: Message | null = weeklyMessage(i.weekly);
      if (m) out.push({ key, kind: 'weekly', ...m, url: '/progress', dueAt: at });
    }
  }
  return out.sort((a, b) => a.dueAt - b.dueAt);
}

/**
 * Active prayers with a reminder whose time today has passed and that were not prayed for yet today: the prayer part of
 * the app badge.
 */
export function duePrayerCount(prayers: readonly PrayerLite[], now: number, zone: Zone): number {
  const today = localDateOf(now, zone);
  const start = startOfDayMs(today, zone);
  let n = 0;
  for (const p of prayers) {
    if (p.answered) continue;
    if (p.lastPrayed !== undefined && p.lastPrayed >= start) continue;
    if (p.reminders.some((r) => reminderFiresOn(r, today) && wallMs(today, r.minuteOfDay, zone) <= now)) n++;
  }
  return n;
}

/** App badge: memory cards waiting for review plus prayers due. */
export const badgeCount = (memoryDue: number, prayersDue: number): number => Math.max(0, Math.trunc(memoryDue)) + Math.max(0, Math.trunc(prayersDue));


