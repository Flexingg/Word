/** Pure prayer logic (port of Android `PrayerIndex`, `PrayerSchedule` and the editor's passage parsing). */
import { chapterAnchor, END_OF_CHAPTER, parseReference, verseId, books } from '../bible';
import * as RefText from '../notes/refText';
import type { Doc } from '../../data/schema';

export type Prayer = Doc<'prayers'>;
export type Person = Doc<'prayerPeople'>;
export type Group = Doc<'prayerGroups'>;
export type Reminder = Prayer['reminders'][number];
export type Passage = Prayer['verses'][number];

export const MY_PRAYER_LIFE = 'My prayer life';

export type SectionBy = 'person' | 'group';
export type GroupFilter = { kind: 'all' } | { kind: 'me' } | { kind: 'group'; id: string };
export const ALL: GroupFilter = { kind: 'all' };

export type PrayerFor =
  | { kind: 'me' }
  | { kind: 'person'; person: Person }
  | { kind: 'group'; group: Group }
  | { kind: 'unknown' };

export interface PrayerSection {
  key: string;
  title: string;
  subtitle?: string;
  personId?: string;
  prayers: Prayer[];
}

export const isPersonal = (p: Pick<Prayer, 'personId' | 'groupId'>) => !p.personId && !p.groupId;
export const isAnswered = (p: Pick<Prayer, 'status'>) => p.status === 'answered';
const byUpdatedDesc = (a: Prayer, b: Prayer) => b.updated.getTime() - a.updated.getTime();
const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];

export class PrayerIndex {
  readonly peopleById: Map<string, Person>;
  readonly groupsById: Map<string, Group>;

  constructor(
    readonly all: readonly Prayer[],
    readonly people: readonly Person[],
    readonly groups: readonly Group[],
  ) {
    this.peopleById = new Map(people.map((p) => [p.id, p]));
    this.groupsById = new Map(groups.map((g) => [g.id, g]));
  }

  forOf(p: Prayer): PrayerFor {
    if (p.personId) {
      const person = this.peopleById.get(p.personId);
      return person ? { kind: 'person', person } : { kind: 'unknown' };
    }
    if (p.groupId) {
      const group = this.groupsById.get(p.groupId);
      return group ? { kind: 'group', group } : { kind: 'unknown' };
    }
    return { kind: 'me' };
  }

  whoName(p: Prayer): string {
    const f = this.forOf(p);
    return f.kind === 'person' ? f.person.name : f.kind === 'group' ? f.group.name : f.kind === 'me' ? 'Me' : 'Someone';
  }

  /** The groups a prayer files under: its own group, or its person's groups. */
  groupIdsOf(p: Prayer): string[] {
    if (p.groupId && !p.personId) return [p.groupId];
    if (p.personId) return this.peopleById.get(p.personId)?.groupIds ?? [];
    return [];
  }

  matches(p: Prayer, filter: GroupFilter, query: string): boolean {
    const inFilter =
      filter.kind === 'all' ? true : filter.kind === 'me' ? isPersonal(p) : this.groupIdsOf(p).includes(filter.id);
    if (!inFilter) return false;
    const q = query.trim().toLowerCase();
    if (!q) return true;
    const f = this.forOf(p);
    const who = f.kind === 'person' ? f.person.name : f.kind === 'group' ? f.group.name : '';
    return [p.title, p.details, p.answerNote, who].some((s) => s.toLowerCase().includes(q));
  }

  /** Prayers still being prayed for: the user's own first, then people or groups alphabetically. */
  praying(by: SectionBy, filter: GroupFilter, query: string): PrayerSection[] {
    const active = this.all.filter((p) => !isAnswered(p) && this.matches(p, filter, query)).sort(byUpdatedDesc);
    if (active.length === 0) return [];
    const sections: PrayerSection[] = [];
    const mine = active.filter(isPersonal);
    if (mine.length) sections.push({ key: 'me', title: MY_PRAYER_LIFE, prayers: mine });
    if (by === 'person') {
      // A deletion can sync before the updates that clear individual prayer links.
      const unassigned = active.filter((p) => this.forOf(p).kind === 'unknown');
      if (unassigned.length) sections.push({ key: 'unassigned', title: 'Unassigned', prayers: unassigned });
      const perPerson = new Map<string, Prayer[]>();
      for (const p of active) if (p.personId) perPerson.set(p.personId, [...(perPerson.get(p.personId) ?? []), p]);
      [...perPerson]
        .flatMap(([id, list]) => {
          const person = this.peopleById.get(id);
          return person ? [[person, list] as const] : [];
        })
        .sort((a, b) => a[0].name.toLowerCase().localeCompare(b[0].name.toLowerCase()))
        .forEach(([person, list]) => {
          const names = person.groupIds.flatMap((g) => this.groupsById.get(g)?.name ?? []).join(' · ');
          sections.push({ key: `person-${person.id}`, title: person.name, ...(names ? { subtitle: names } : {}), personId: person.id, prayers: list });
        });
      const perGroup = new Map<string, Prayer[]>();
      for (const p of active) if (!p.personId && p.groupId) perGroup.set(p.groupId, [...(perGroup.get(p.groupId) ?? []), p]);
      [...perGroup]
        .flatMap(([id, list]) => {
          const g = this.groupsById.get(id);
          return g ? [[g, list] as const] : [];
        })
        .sort((a, b) => a[0].sort - b[0].sort)
        .forEach(([g, list]) => sections.push({ key: `group-${g.id}`, title: g.name, subtitle: 'Whole group', prayers: list }));
    } else {
      const visible = filter.kind === 'group' ? this.groups.filter((g) => g.id === filter.id) : this.groups;
      for (const g of visible) {
        const list = active.filter((p) => !isPersonal(p) && this.groupIdsOf(p).includes(g.id));
        if (list.length) sections.push({ key: `group-${g.id}`, title: g.name, prayers: list });
      }
      const loose = active.filter((p) => !isPersonal(p) && !this.groupIdsOf(p).some((id) => this.groupsById.has(id)));
      if (loose.length) sections.push({ key: 'nogroup', title: 'Not in a group', prayers: loose });
    }
    return sections;
  }

  /** Answered prayers, newest answer first, in month sections. */
  answered(filter: GroupFilter, query: string): PrayerSection[] {
    const list = this.all
      .filter((p) => isAnswered(p) && this.matches(p, filter, query))
      .sort((a, b) => (b.answeredAt ?? b.updated.getTime()) - (a.answeredAt ?? a.updated.getTime()));
    const out: PrayerSection[] = [];
    for (const p of list) {
      const d = new Date(p.answeredAt ?? p.updated.getTime());
      const key = `month-${d.getFullYear()}-${d.getMonth()}`;
      const sec = out.find((s) => s.key === key);
      if (sec) sec.prayers.push(p);
      else out.push({ key, title: `${MONTHS[d.getMonth()]} ${d.getFullYear()}`, prayers: [p] });
    }
    return out;
  }

  peopleIn(filter: GroupFilter, query: string): Person[] {
    const base = filter.kind === 'all' ? [...this.people] : filter.kind === 'me' ? [] : this.people.filter((p) => p.groupIds.includes(filter.id));
    const q = query.trim().toLowerCase();
    return base.filter((p) => !q || p.name.toLowerCase().includes(q) || p.note.toLowerCase().includes(q)).sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()));
  }

  /** [active, answered] prayer counts of a person. */
  counts(personId: string): [number, number] {
    const mine = this.all.filter((p) => p.personId === personId);
    return [mine.filter((p) => !isAnswered(p)).length, mine.filter(isAnswered).length];
  }
}

// ---- pray now ----------------------------------------------------------------------------------------------------------

export function startOfLocalDay(ms: number): number {
  const d = new Date(ms);
  return new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
}

/**
 * Today's prayers for the "pray now" flow: active prayers not yet prayed today, those with a reminder due today first,
 * then never-prayed, then the longest since prayed. `includePrayed` returns every active prayer (pray through again).
 */
export function prayNowQueue(index: PrayerIndex, now: number, includePrayed = false, filter: GroupFilter = ALL): Prayer[] {
  const today = startOfLocalDay(now);
  const rank = (p: Prayer) => (p.reminders.some((r) => dueToday(r, now)) ? 0 : p.lastPrayed === undefined ? 1 : 2);
  return index.all
    .filter((p) => !isAnswered(p) && index.matches(p, filter, '') && (includePrayed || p.lastPrayed === undefined || p.lastPrayed < today))
    .sort((a, b) => rank(a) - rank(b) || (a.lastPrayed ?? 0) - (b.lastPrayed ?? 0) || byUpdatedDesc(a, b));
}

export const prayedToday = (p: Prayer, now: number) => p.lastPrayed !== undefined && p.lastPrayed >= startOfLocalDay(now);

// ---- reminders ---------------------------------------------------------------------------------------------------------

export const EVERY_DAY = 0b1111111;
export const WEEKDAYS = 0b0011111;
export const WEEKENDS = 0b1100000;
export const DAY_LABELS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'] as const;

/** Bit 0 = Monday .. bit 6 = Sunday, for a JS `Date.getDay()` (0 = Sunday). */
export const dayBit = (jsDay: number) => 1 << ((jsDay + 6) % 7);

export function formatMinute(minuteOfDay: number): string {
  const m = Math.min(Math.max(Math.floor(minuteOfDay), 0), 1439);
  const h = Math.floor(m / 60);
  return `${h % 12 === 0 ? 12 : h % 12}:${String(m % 60).padStart(2, '0')} ${h < 12 ? 'AM' : 'PM'}`;
}

export const toTimeInput = (minuteOfDay: number) =>
  `${String(Math.floor(minuteOfDay / 60)).padStart(2, '0')}:${String(minuteOfDay % 60).padStart(2, '0')}`;

export function fromTimeInput(v: string): number | undefined {
  const m = /^(\d{1,2}):(\d{2})/.exec(v);
  if (!m) return undefined;
  const h = Number(m[1]);
  const mi = Number(m[2]);
  return h < 24 && mi < 60 ? h * 60 + mi : undefined;
}

function parseDate(date: string): Date | undefined {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  return m ? new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3])) : undefined;
}

/** "Every day at 7:00 AM", "Weekdays at 6:30 AM", "Mon, Wed, Fri at 9:00 PM" or "Once, Tue Dec 3 at 8:00 AM". */
export function describeReminder(r: Reminder): string {
  const at = formatMinute(r.minuteOfDay);
  if (r.days === 0) {
    const d = r.date ? parseDate(r.date) : undefined;
    if (!d) return `Once at ${at}`;
    const dow = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'][d.getDay()]!;
    return `Once, ${dow} ${MONTHS[d.getMonth()]!.slice(0, 3)} ${d.getDate()} at ${at}`;
  }
  const bits = r.days & EVERY_DAY;
  const days =
    bits === EVERY_DAY ? 'Every day' : bits === WEEKDAYS ? 'Weekdays' : bits === WEEKENDS ? 'Weekends' : DAY_LABELS.filter((_, i) => bits & (1 << i)).join(', ');
  return `${days} at ${at}`;
}

/** The next moment strictly after `now` at which the reminder fires (local time), or undefined when it never will. */
export function nextReminder(r: Reminder, now: number): number | undefined {
  const h = Math.floor(r.minuteOfDay / 60);
  const mi = r.minuteOfDay % 60;
  if (r.days === 0) {
    const d = r.date ? parseDate(r.date) : undefined;
    if (!d) return undefined;
    const at = new Date(d.getFullYear(), d.getMonth(), d.getDate(), h, mi).getTime();
    return at > now ? at : undefined;
  }
  if ((r.days & EVERY_DAY) === 0) return undefined;
  const today = new Date(now);
  for (let i = 0; i <= 7; i++) {
    const day = new Date(today.getFullYear(), today.getMonth(), today.getDate() + i);
    if (!(r.days & dayBit(day.getDay()))) continue;
    const at = new Date(day.getFullYear(), day.getMonth(), day.getDate(), h, mi).getTime();
    if (at > now) return at;
  }
  return undefined;
}

/** True when an enabled reminder fires on today's date (whether or not its time has passed). */
export function dueToday(r: Reminder, now: number): boolean {
  if (!r.enabled) return false;
  const d = new Date(now);
  if (r.days === 0) {
    const t = r.date ? parseDate(r.date) : undefined;
    return !!t && startOfLocalDay(t.getTime()) === startOfLocalDay(now);
  }
  return (r.days & dayBit(d.getDay())) !== 0;
}

// ---- passages ----------------------------------------------------------------------------------------------------------

/** Parses "Phil 4:6-7" / "Psalm 23" / "Genesis 1-9" into a stored range (chapters anchor at verse 0, as on Android). */
export function parsePassage(input: string): Passage | undefined {
  const ref = parseReference(input.trim());
  if (!ref) return undefined;
  if (ref.verseStart === undefined) {
    const start = chapterAnchor(ref.book, ref.chapter);
    const last = ref.endChapter && ref.endChapter > ref.chapter ? ref.endChapter : undefined;
    return { start, end: last ? verseId(ref.book, last, END_OF_CHAPTER) : start };
  }
  const start = verseId(ref.book, ref.chapter, ref.verseStart);
  const lastChapter = ref.endChapter ?? ref.chapter;
  const end = ref.verseEnd !== undefined ? verseId(ref.book, lastChapter, ref.verseEnd) : start;
  return { start, end };
}

export const passageLabel = (p: Passage) => RefText.label(p.start, p.end);

/** Whole-chapter passages show their opening verses; the range to fetch for a card. */
export function passageFetchRange(p: Passage): { start: number; end: number } {
  const first = p.start % 1000 === 0 ? p.start + 1 : p.start;
  const sameChapter = Math.floor(p.end / 1000) === Math.floor(first / 1000) && p.end % 1000 !== END_OF_CHAPTER && p.end % 1000 !== 0;
  return { start: first, end: sameChapter ? p.end : Math.floor(first / 1000) * 1000 + END_OF_CHAPTER };
}

export const bookOf = (id: number) => books.name(Math.floor(id / 1_000_000));
