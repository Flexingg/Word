/** Gentle reminder wording (port of Android `ReminderCopy`). Never guilt-based. */
import { toEpochDay, type LocalDate } from '../habit/dates';

export interface Message {
  title: string;
  body: string;
}

/** `target` is e.g. "John 11" (next plan reading or where the user left off), or null. */
export function dailyMessage(date: LocalDate, target: string | null, streak: number): Message {
  const v = ((toEpochDay(date) % 4) + 4) % 4;
  let m: Message;
  if (target) {
    m =
      v === 0
        ? { title: 'A quiet moment?', body: `5 minutes in ${target}?` }
        : v === 1
          ? { title: 'Ready when you are', body: `${target} is waiting. Read it or listen to it, whichever suits today.` }
          : v === 2
            ? { title: 'A little time in the Word', body: `Pick up at ${target}. Even a few verses count.` }
            : { title: 'Good to see you', body: `How about ${target} today?` };
  } else {
    m =
      v === 0
        ? { title: 'A quiet moment?', body: 'A few minutes in the Word today?' }
        : v === 1
          ? { title: 'Ready when you are', body: 'Read or listen, whichever suits today.' }
          : v === 2
            ? { title: 'A little time in the Word', body: 'Even a few verses count.' }
            : { title: 'Good to see you', body: 'Your Bible is right here when you want it.' };
  }
  return streak >= 3 && v === 3 ? { title: m.title, body: `You have been in the Word ${streak} days running. ${m.body}` } : m;
}

export interface WeeklyFacts {
  totalMinutes: number;
  chaptersCompleted: number;
  topBookName: string | null;
  topBookChapters: number;
}

/** Null when there was no activity this week. */
export function weeklyMessage(w: WeeklyFacts): Message | null {
  if (w.totalMinutes <= 0 && w.chaptersCompleted === 0) return null;
  const head = w.totalMinutes > 0 ? `You spent ${w.totalMinutes} min in the Word this week` : 'You made progress in the Word this week';
  const tail = w.topBookName && w.topBookChapters > 0 ? `, ${w.topBookChapters} chapter${w.topBookChapters === 1 ? '' : 's'} in ${w.topBookName}` : '';
  return { title: 'Your week in the Word', body: `${head}${tail}.` };
}

export const prayerTitle = (who: string | null): string => (who ? `Pray for ${who}` : 'Time to pray');
