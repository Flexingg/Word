/** Pure mapping and formatting for Circles. Field names follow docs/circles-schema.md exactly. */
import { readCatechismOfWeek, type CatechismOfWeek } from '../catechism/model';

export type CircleKind = 'couple' | 'group';
export interface Shares {
  progress: boolean;
  highlights: boolean;
  memory: boolean;
}

export const LIMITS = {
  circleName: 60,
  displayName: 60,
  prayerText: 2000,
  forWhom: 80,
  praise: 1000,
  update: 1000,
  summary: 200,
  todayLabel: 80,
  planName: 80,
} as const;

/** Trims, collapses nothing else, and cuts to `max` characters (never in the middle of a surrogate pair). */
export function clip(text: string, max: number): string {
  const t = text.trim();
  if (t.length <= max) return t;
  const cut = t.slice(0, max);
  const last = cut.charCodeAt(max - 1);
  return last >= 0xd800 && last <= 0xdbff ? cut.slice(0, -1) : cut;
}

/** Cuts for a one-line summary, adding an ellipsis; the result never exceeds `max`. */
export function ellipsize(text: string, max: number): string {
  const t = text.replace(/\s+/g, ' ').trim();
  return t.length <= max ? t : `${clip(t, max - 1)}…`;
}

/** Defaults: progress on, the rest off; the couple "Share everything" preset turns all on. */
export function defaultShares(everything = false): Shares {
  return everything ? { progress: true, highlights: true, memory: true } : { progress: true, highlights: false, memory: false };
}

export const allShared = (s: Shares): boolean => s.progress && s.highlights && s.memory;

export function readShares(raw: unknown): Shares {
  const r = (raw ?? {}) as Partial<Record<keyof Shares, unknown>>;
  return { progress: r.progress === true, highlights: r.highlights === true, memory: r.memory === true };
}

export interface Circle {
  id: string;
  name: string;
  kind: CircleKind;
  owners: string[];
  members: string[];
  verseOfWeek: { start: number; end: number; setBy: string; atMs: number | null } | null;
  /** docs/catechism.md: a snapshot of the question of the week. */
  catechismOfWeek: CatechismOfWeek | null;
}

const strings = (v: unknown): string[] => (Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string') : []);

export function readCircle(id: string, d: Record<string, unknown>): Circle {
  return {
    id,
    name: typeof d.name === 'string' ? d.name : '',
    kind: d.kind === 'couple' ? 'couple' : 'group',
    owners: strings(d.owners),
    members: strings(d.members),
    verseOfWeek: readVow(d.verseOfWeek),
    catechismOfWeek: readCatechismOfWeek(d.catechismOfWeek),
  };
}

function readVow(v: unknown): Circle['verseOfWeek'] {
  const r = v as { start?: unknown; end?: unknown; setBy?: unknown; at?: unknown } | null | undefined;
  if (!r || typeof r.start !== 'number' || typeof r.end !== 'number') return null;
  return { start: r.start, end: r.end, setBy: typeof r.setBy === 'string' ? r.setBy : '', atMs: toMs(r.at) };
}

export interface Member {
  uid: string;
  displayName: string;
  photoUrl: string | null;
  shares: Shares;
  joinedMs: number | null;
}

export function readMember(uid: string, d: Record<string, unknown>): Member {
  return {
    uid,
    displayName: typeof d.displayName === 'string' && d.displayName ? d.displayName : 'Member',
    photoUrl: typeof d.photoUrl === 'string' && d.photoUrl ? d.photoUrl : null,
    shares: readShares(d.shares),
    joinedMs: toMs(d.joined),
  };
}

/** Firestore Timestamp (or anything with toMillis) to epoch ms; null while a server timestamp is still pending. */
export function toMs(v: unknown): number | null {
  if (v && typeof v === 'object' && 'toMillis' in v && typeof (v as { toMillis: unknown }).toMillis === 'function') return (v as { toMillis(): number }).toMillis();
  return typeof v === 'number' ? v : null;
}

export interface MemberProgress {
  streak: number;
  todayDone: boolean;
  todayLabel: string;
  planName: string | null;
  planDay: number | null;
  /** Circle catechism id -> memorized count (only while the member shares memory). */
  catechisms?: Record<string, number>;
  updatedMs: number | null;
}

function readCounts(v: unknown): Record<string, number> {
  const out: Record<string, number> = {};
  if (v && typeof v === 'object' && !Array.isArray(v)) for (const [k, n] of Object.entries(v)) if (typeof n === 'number' && Number.isFinite(n)) out[k] = Math.max(0, Math.trunc(n));
  return out;
}

export function readProgress(d: Record<string, unknown>): MemberProgress {
  return {
    streak: typeof d.streak === 'number' ? d.streak : 0,
    todayDone: d.todayDone === true,
    todayLabel: typeof d.todayLabel === 'string' ? d.todayLabel : '',
    planName: typeof d.planName === 'string' ? d.planName : null,
    planDay: typeof d.planDay === 'number' ? d.planDay : null,
    catechisms: readCounts(d.catechisms),
    updatedMs: toMs(d.updated),
  };
}

/** Input for the progress doc, from the app's habit and plan data. */
export interface ProgressInput {
  streak: number;
  todayDone: boolean;
  /** Passages finished today, in order (for example ["John 3", "Psalm 23"]). */
  todayPassages: readonly string[];
  planName?: string | null;
  planDay?: number | null;
}

export interface ProgressPayload {
  streak: number;
  todayDone: boolean;
  todayLabel: string;
  planName: string | null;
  planDay: number | null;
  /** Only present while the member shares memory: circle catechism id -> memorized count. */
  catechisms?: Record<string, number>;
}

/** The contract's `circles/{cid}/progress/{uid}` fields (everything but `updated`). */
export function buildProgress(i: ProgressInput): ProgressPayload {
  const label =
    i.todayPassages.length === 0
      ? ''
      : i.todayPassages.length <= 2
        ? i.todayPassages.join(', ')
        : `${i.todayPassages[0]} and ${i.todayPassages.length - 1} more`;
  const hasPlan = i.planName != null && i.planDay != null && i.planDay > 0;
  return {
    streak: Math.max(0, Math.trunc(i.streak)),
    todayDone: i.todayDone,
    todayLabel: clip(label, LIMITS.todayLabel),
    planName: hasPlan ? clip(i.planName ?? '', LIMITS.planName) : null,
    planDay: hasPlan ? Math.trunc(i.planDay ?? 0) : null,
  };
}

export const sameCounts = (a: Record<string, number> | undefined, b: Record<string, number> | undefined): boolean => {
  if (!a || !b) return !a && !b;
  const ka = Object.keys(a);
  return ka.length === Object.keys(b).length && ka.every((k) => a[k] === b[k]);
};

export const sameProgress = (a: ProgressPayload, b: ProgressPayload): boolean =>
  a.streak === b.streak &&
  a.todayDone === b.todayDone &&
  a.todayLabel === b.todayLabel &&
  a.planName === b.planName &&
  a.planDay === b.planDay &&
  sameCounts(a.catechisms, b.catechisms);

/** One-line status for a member row. */
export function progressLine(p: MemberProgress | undefined, shared: boolean): string {
  if (!shared || !p) return 'Progress not shared';
  if (p.todayDone) return p.todayLabel ? `Read today: ${p.todayLabel}` : 'Read today';
  return p.planDay != null && p.planName ? `${p.planName}, day ${p.planDay}` : 'Not yet today';
}

// ---- prayer -----------------------------------------------------------------------------------------------------------

export interface CirclePrayer {
  id: string;
  text: string;
  forWhom: string | null;
  author: string;
  authorName: string;
  private: boolean;
  answeredMs: number | null;
  praise: string | null;
  prayedBy: Record<string, string>;
  prayedCount: number;
  sourceId: string | null;
  createdMs: number | null;
  updatedMs: number | null;
}

export function readPrayer(id: string, d: Record<string, unknown>): CirclePrayer {
  const pb: Record<string, string> = {};
  if (d.prayedBy && typeof d.prayedBy === 'object') {
    for (const [k, v] of Object.entries(d.prayedBy)) if (typeof v === 'string') pb[k] = v;
  }
  return {
    id,
    text: typeof d.text === 'string' ? d.text : '',
    forWhom: typeof d.forWhom === 'string' && d.forWhom ? d.forWhom : null,
    author: typeof d.author === 'string' ? d.author : '',
    authorName: typeof d.authorName === 'string' ? d.authorName : '',
    private: d.private === true,
    answeredMs: toMs(d.answered),
    praise: typeof d.praise === 'string' && d.praise ? d.praise : null,
    prayedBy: pb,
    prayedCount: typeof d.prayedCount === 'number' ? d.prayedCount : 0,
    sourceId: typeof d.sourceId === 'string' ? d.sourceId : null,
    createdMs: toMs(d.created),
    updatedMs: toMs(d.updated),
  };
}

/** Local calendar day as "YYYY-MM-DD" (the format of `prayedBy` values). */
export function localDay(d = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

export const prayedToday = (p: Pick<CirclePrayer, 'prayedBy'>, uid: string, today = localDay()): boolean => p.prayedBy[uid] === today;

/** "Prayed by Sarah, Mom · 12 total", or "" when nobody prayed today. `names` maps uid to a display name. */
export function prayedSummary(p: Pick<CirclePrayer, 'prayedBy' | 'prayedCount'>, names: ReadonlyMap<string, string>, today = localDay()): string {
  // Keys of people who are no longer members are ignored (`names` holds the current members only).
  const who = Object.entries(p.prayedBy)
    .filter(([uid, day]) => day === today && names.has(uid))
    .map(([uid]) => names.get(uid)!)
    .sort((a, b) => a.localeCompare(b));
  if (who.length === 0) return p.prayedCount > 0 ? `Prayed ${p.prayedCount} ${p.prayedCount === 1 ? 'time' : 'times'}` : '';
  return `Prayed today by ${who.join(', ')} · ${p.prayedCount} total`;
}

export const activePrayers = (list: readonly CirclePrayer[]): CirclePrayer[] =>
  list.filter((p) => p.answeredMs == null).sort((a, b) => (b.createdMs ?? Infinity) - (a.createdMs ?? Infinity));
export const answeredPrayers = (list: readonly CirclePrayer[]): CirclePrayer[] =>
  list.filter((p) => p.answeredMs != null).sort((a, b) => (b.answeredMs ?? 0) - (a.answeredMs ?? 0));

export interface PrayerUpdate {
  id: string;
  text: string;
  author: string;
  authorName: string;
  createdMs: number | null;
}

export const readUpdate = (id: string, d: Record<string, unknown>): PrayerUpdate => ({
  id,
  text: typeof d.text === 'string' ? d.text : '',
  author: typeof d.author === 'string' ? d.author : '',
  authorName: typeof d.authorName === 'string' ? d.authorName : '',
  createdMs: toMs(d.created),
});

/** Text of a circle prayer copied from a personal prayer (title, then details). */
export function sharedPrayerText(title: string, details: string): string {
  const t = title.trim();
  const d = details.trim();
  return clip(d ? `${t}\n\n${d}` : t, LIMITS.prayerText);
}

// ---- activity ---------------------------------------------------------------------------------------------------------

export const REACTIONS = ['🙏', '❤️', '🙌', 'amen'] as const;
export type Reaction = (typeof REACTIONS)[number];
export const ACTIVITY_TYPES = ['joined', 'prayer', 'prayerUpdate', 'answered', 'note', 'study', 'follow', 'verse', 'plan', 'reading', 'verseOfWeek', 'catechism', 'catechismOfWeek'] as const;
export type ActivityType = (typeof ACTIVITY_TYPES)[number];

export interface Activity {
  id: string;
  type: string;
  uid: string;
  name: string;
  ref: string | null;
  summary: string;
  reactions: Record<string, string>;
  verse: { start: number; end: number; comment: string } | null;
  atMs: number | null;
}

export function readActivity(id: string, d: Record<string, unknown>): Activity {
  const reactions: Record<string, string> = {};
  if (d.reactions && typeof d.reactions === 'object') {
    for (const [k, v] of Object.entries(d.reactions)) if (typeof v === 'string') reactions[k] = v;
  }
  return {
    id,
    type: typeof d.type === 'string' ? d.type : '',
    uid: typeof d.uid === 'string' ? d.uid : '',
    name: typeof d.name === 'string' ? d.name : '',
    ref: typeof d.ref === 'string' ? d.ref : null,
    summary: typeof d.summary === 'string' ? d.summary : '',
    reactions,
    verse: readVerseShare(d.verse),
    atMs: toMs(d.at),
  };
}

function readVerseShare(v: unknown): Activity['verse'] {
  const r = v as { start?: unknown; end?: unknown; comment?: unknown } | null | undefined;
  if (!r || typeof r.start !== 'number' || typeof r.end !== 'number') return null;
  return { start: r.start, end: r.end, comment: typeof r.comment === 'string' ? r.comment : '' };
}

/** Counts per emoji, in the order of REACTIONS, omitting zeros. */
export function reactionCounts(reactions: Readonly<Record<string, string>>, members?: ReadonlySet<string>): { emoji: string; count: number }[] {
  const counts = new Map<string, number>();
  for (const [uid, e] of Object.entries(reactions)) if (!members || members.has(uid)) counts.set(e, (counts.get(e) ?? 0) + 1);
  const known: string[] = [...REACTIONS];
  return [...counts.entries()]
    .map(([emoji, count]) => ({ emoji, count }))
    .sort((a, b) => (known.indexOf(a.emoji) + 1 || 99) - (known.indexOf(b.emoji) + 1 || 99));
}

/** The summaries written to `activity` docs. */
export const summaries = {
  joined: (name: string, circle: string) => ellipsize(`${name} joined ${circle}`, LIMITS.summary),
  prayer: (name: string, text: string, forWhom?: string | null) =>
    ellipsize(`${name} asked for prayer${forWhom ? ` for ${forWhom}` : ''}: ${text}`, LIMITS.summary),
  prayerUpdate: (name: string, text: string) => ellipsize(`${name} posted a prayer update: ${text}`, LIMITS.summary),
  answered: (name: string, text: string) => ellipsize(`${name} marked a prayer answered: ${text}`, LIMITS.summary),
};

export const ACTIVITY_LIMIT = 50;
export const ACTIVITY_MAX_AGE_DAYS = 60;
export const CLEANUP_BATCH = 50;
export const activityCutoff = (now: number): number => now - ACTIVITY_MAX_AGE_DAYS * 86_400_000;

/** "just now", "5 min ago", "3 h ago", "2 d ago", else a short date. */
export function timeAgo(ms: number | null, now = Date.now()): string {
  if (ms == null) return 'just now';
  const s = Math.max(0, Math.round((now - ms) / 1000));
  if (s < 60) return 'just now';
  if (s < 3600) return `${Math.floor(s / 60)} min ago`;
  if (s < 86_400) return `${Math.floor(s / 3600)} h ago`;
  if (s < 7 * 86_400) return `${Math.floor(s / 86_400)} d ago`;
  return new Date(ms).toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
}
