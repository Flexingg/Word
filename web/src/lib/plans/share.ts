/**
 * Reading together without a server: port of Android `core/model/.../plans/PlanShare.kt`. Codes are byte-compatible:
 * `WORD1.` + URL-safe base64 (no padding) of gzip(JSON), with the same field order and the same strict decoding.
 * Codes made on Android decode here and the other way round (gzip bytes differ between encoders; both decode anywhere).
 */
import { Gunzip, gzipSync } from 'fflate';
import { dayNumber, BEHIND_THRESHOLD } from './schedule';
import { isValidDate, type LocalDate } from '../habit/dates';

export const PREFIX = 'WORD1.';
/** The Android deep link; web links use `/plans/join?code=` (see `webLink`), and both are accepted when importing. */
export const LINK_BASE = 'word://join?code=';
/** Invites carrying a custom plan can get large; anything over this is refused rather than sent half-readable. */
export const MAX_CODE_CHARS = 24_000;

const MAX_DECODED_BYTES = 512 * 1024;
const MAX_DAYS = 3_650;
const MAX_NAME = 40;
const MAX_PLAN_NAME = 80;
const MAX_ID = 64;
const VERSION = 1;

export interface Sender {
  id: string;
  name: string;
}
interface Base {
  from: Sender;
  planId: string;
  planName: string;
  startDate: LocalDate;
}
export interface Invite extends Base {
  type: 'invite';
  /** The plan itself (WordWideWeb plan JSON) when the sender built it. */
  customPlanJson?: string;
}
export interface CheckIn extends Base {
  type: 'checkin';
  totalDays: number;
  /** 1-based plan days that are done. */
  completed: Set<number>;
  sentAt: number;
}
export type Message = Invite | CheckIn;

// ----- encode ---------------------------------------------------------------------------------------------------------

/** The shareable code for [message], or null when it would be too large to send (a very long custom plan). */
export function encode(message: Message): string | null {
  const json: Record<string, unknown> = {
    v: VERSION,
    id: message.from.id.slice(0, MAX_ID),
    n: message.from.name.trim().slice(0, MAX_NAME),
    p: message.planId.slice(0, MAX_ID),
    pn: message.planName.trim().slice(0, MAX_PLAN_NAME),
    s: message.startDate,
  };
  if (message.type === 'invite') {
    json.t = 'invite';
    if (message.customPlanJson != null) json.plan = message.customPlanJson;
  } else {
    json.t = 'checkin';
    json.d = message.totalDays;
    json.x = daysToRanges(message.completed);
    json.at = message.sentAt;
  }
  const code = PREFIX + toBase64Url(gzipSync(new TextEncoder().encode(JSON.stringify(json))));
  return code.length <= MAX_CODE_CHARS ? code : null;
}

/** A link that opens the web app's join screen. */
export const webLink = (origin: string, code: string): string => `${origin}/plans/join?code=${code}`;
/** `word://join?code=<code>`, the Android deep link. */
export const link = (code: string): string => LINK_BASE + code;

// ----- decode ---------------------------------------------------------------------------------------------------------

const CODE = /WORD1\.[A-Za-z0-9_-]+/;
const PLAN_ID = /^[A-Za-z0-9._-]{1,64}$/;
const RANGE = /^(\d{1,4})(?:-(\d{1,4}))?$/;

/** The `WORD1.` code inside [text] (a code, a link or a whole chat message), or null when there is none. */
export const extractCode = (text: string): string | null => CODE.exec(text)?.[0] ?? null;

/** Reads a message out of [text]. Returns null for anything that is not a valid, supported message. */
export function decode(text: string): Message | null {
  const code = extractCode(text);
  if (!code) return null;
  try {
    return read(code.slice(PREFIX.length));
  } catch {
    return null;
  }
}

function read(payload: string): Message | null {
  const bytes = gunzip(fromBase64Url(payload));
  if (!bytes) return null;
  const parsed: unknown = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes));
  if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) return null;
  const obj = parsed as Record<string, unknown>;
  if (int(obj, 'v') !== VERSION) return null;
  const id = str(obj, 'id');
  if (id == null || id.trim() === '' || id.length > MAX_ID) return null;
  const name = str(obj, 'n')?.trim().slice(0, MAX_NAME) || 'A friend';
  const planId = str(obj, 'p');
  if (planId == null || !PLAN_ID.test(planId)) return null;
  const planName = str(obj, 'pn')?.trim().slice(0, MAX_PLAN_NAME);
  if (!planName) return null;
  const start = str(obj, 's');
  if (start == null || !/^\d{4}-\d{2}-\d{2}$/.test(start) || !isValidDate(start)) return null;
  const base = { from: { id, name }, planId, planName, startDate: start };
  switch (str(obj, 't')) {
    case 'invite': {
      const plan = str(obj, 'plan');
      return { type: 'invite', ...base, ...(plan && plan.trim() !== '' ? { customPlanJson: plan } : {}) };
    }
    case 'checkin': {
      const total = int(obj, 'd');
      if (total == null || total < 1 || total > MAX_DAYS) return null;
      const days = rangesToDays(str(obj, 'x') ?? '', total);
      const at = int(obj, 'at');
      if (!days || at == null) return null;
      return { type: 'checkin', ...base, totalDays: total, completed: days, sentAt: at };
    }
    default:
      return null;
  }
}

// ----- day sets -------------------------------------------------------------------------------------------------------

/** `{1,2,3,5,8,9}` as `"1-3,5,8-9"`. */
export function daysToRanges(days: Iterable<number>): string {
  const sorted = [...new Set(days)].filter((d) => d >= 1).sort((a, b) => a - b);
  if (sorted.length === 0) return '';
  const parts: string[] = [];
  let start = sorted[0]!;
  let prev = start;
  const flush = () => parts.push(start === prev ? `${start}` : `${start}-${prev}`);
  for (const d of sorted.slice(1)) {
    if (d === prev + 1) prev = d;
    else {
      flush();
      start = d;
      prev = d;
    }
  }
  flush();
  return parts.join(',');
}

/** The inverse of [daysToRanges]; null when the text is malformed or names a day outside `1..total`. */
export function rangesToDays(text: string, total: number): Set<number> | null {
  if (text.trim() === '') return new Set();
  const out = new Set<number>();
  for (const part of text.split(',')) {
    const m = RANGE.exec(part.trim());
    if (!m) return null;
    const a = Number(m[1]);
    const b = m[2] != null ? Number(m[2]) : a;
    if (a < 1 || b < a || b > total) return null;
    for (let d = a; d <= b; d++) out.add(d);
  }
  return out;
}

// ----- how a partner is doing -----------------------------------------------------------------------------------------

export interface Standing {
  done: number;
  total: number;
  /** Days before today that are not done. */
  missed: number;
  todayDay: number;
  started: boolean;
  finished: boolean;
  progress: number;
  behind: boolean;
}

/**
 * Where someone stands on [today], from their check-in. This is as of the check-in: if they have read since, they are
 * further along than it shows, so the wording around it should say when it was sent.
 */
export function standing(startDate: LocalDate, totalDays: number, completed: ReadonlySet<number>, today: LocalDate): Standing {
  const todayDay = dayNumber(startDate, today);
  const total = Math.max(totalDays, 0);
  const upTo = Math.min(Math.max(todayDay - 1, 0), total);
  let missed = 0;
  for (let d = 1; d <= upTo; d++) if (!completed.has(d)) missed++;
  let done = 0;
  for (const d of completed) if (d >= 1 && d <= total) done++;
  return {
    done,
    total,
    missed,
    todayDay,
    started: todayDay >= 1,
    finished: total > 0 && done >= total,
    progress: total === 0 ? 0 : done / total,
    behind: missed >= BEHIND_THRESHOLD,
  };
}

// ----- message text ---------------------------------------------------------------------------------------------------

/** "12 of 365 days done, 2 days behind". */
export function summary(s: Standing): string {
  let out = `${s.done} of ${s.total} days done`;
  if (s.finished) out += ' - finished!';
  else if (!s.started) out += ' - not started yet';
  else if (s.missed === 1) out += ', 1 day behind';
  else if (s.missed > 1) out += `, ${s.missed} days behind`;
  else out += ', on track';
  return out;
}

/** The text shared with an invite: a plain sentence, the tappable link and the code to paste if the link is not tappable. */
export function inviteText(invite: Invite, code: string, startLabel: string, linkUrl: string = link(code)): string {
  return (
    `Read ${invite.planName} with me in the Word app, starting ${startLabel}.\n\n` +
    `Tap to join: ${linkUrl}\n\n` +
    `If the link does not open, copy this code and paste it in Word under Plans > Join with a code:\n${code}`
  );
}

/** The text shared with a check-in. */
export function checkInText(checkIn: CheckIn, code: string, summaryText: string, linkUrl: string = link(code)): string {
  const trimmed = checkIn.from.name.trim();
  const who = trimmed ? `${trimmed}'s` : 'My';
  return (
    `${who} ${checkIn.planName} check-in: ${summaryText}\n\n` +
    `Tap to see it in Word: ${linkUrl}\n\n` +
    `If the link does not open, copy this code and paste it in Word under Plans > Join with a code:\n${code}`
  );
}

/** A friendly nudge for a partner; it carries no code, since it is just a message. */
export const nudgeText = (name: string, planName: string): string =>
  `Hi ${name}, how is ${planName} going? I'd love to hear. Whenever you get a moment, send me a check-in from the plan in Word.`;

// ----- helpers --------------------------------------------------------------------------------------------------------

function toBase64Url(bytes: Uint8Array): string {
  let bin = '';
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function fromBase64Url(text: string): Uint8Array {
  if (text.length % 4 === 1) throw new Error('bad base64');
  const bin = atob(text.replace(/-/g, '+').replace(/_/g, '/'));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

/** Decompresses with a size cap, so a tiny hostile code cannot expand into memory. Throws on malformed gzip. */
function gunzip(bytes: Uint8Array): Uint8Array | null {
  const chunks: Uint8Array[] = [];
  let size = 0;
  let tooBig = false;
  const g = new Gunzip((chunk) => {
    size += chunk.length;
    if (size > MAX_DECODED_BYTES) {
      tooBig = true;
      throw new Error('too big');
    }
    chunks.push(chunk);
  });
  try {
    g.push(bytes, true);
  } catch (e) {
    if (tooBig) return null;
    throw e;
  }
  const out = new Uint8Array(size);
  let at = 0;
  for (const c of chunks) {
    out.set(c, at);
    at += c.length;
  }
  return out;
}

const str = (o: Record<string, unknown>, key: string): string | undefined => (typeof o[key] === 'string' ? (o[key] as string) : undefined);
/** Like kotlinx `intOrNull`: an integer number or a numeric string; anything else is "missing". */
function int(o: Record<string, unknown>, key: string): number | undefined {
  const v = o[key];
  if (typeof v === 'number') return Number.isSafeInteger(v) ? v : undefined;
  if (typeof v === 'string' && /^-?\d+$/.test(v)) {
    const n = Number(v);
    return Number.isSafeInteger(n) ? n : undefined;
  }
  return undefined;
}
