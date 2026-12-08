/** Invite links and tokens for Circles (see docs/circles-schema.md, "Invites"). Pure: no Firebase imports. */

export const INVITE_ORIGIN = 'https://word.cor925.com';
export const TOKEN_LENGTH = 32;
/** 64 URL-safe characters, so a 6-bit mask maps random bytes onto it with no bias. */
const ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';

/** A 32-character URL-safe random token (the invite doc id). `random` is injectable for tests. */
export function generateToken(random: (n: number) => Uint8Array = (n) => crypto.getRandomValues(new Uint8Array(n))): string {
  const bytes = random(TOKEN_LENGTH);
  let out = '';
  for (let i = 0; i < TOKEN_LENGTH; i++) out += ALPHABET[(bytes[i] ?? 0) & 63];
  return out;
}

export const isValidToken = (t: string): boolean => /^[A-Za-z0-9_-]{32}$/.test(t);
/** Firestore auto-ids are 20 characters; accept a little slack so emulator and hand-made ids work. */
export const isValidCircleId = (c: string): boolean => /^[A-Za-z0-9_-]{6,40}$/.test(c);

export const buildInviteLink = (cid: string, token: string, origin: string = INVITE_ORIGIN): string => `${origin}/j/${cid}/${token}`;

export interface InviteRef {
  cid: string;
  token: string;
}

/**
 * Reads an invite from a pasted link, a `/j/{cid}/{token}` path or just `{cid}/{token}`. Returns null when it is not a
 * well-formed invite. Query strings, hashes and trailing slashes are ignored.
 */
export function parseInviteLink(input: string): InviteRef | null {
  let path = input.trim();
  if (!path) return null;
  const m = /^[a-z][a-z0-9+.-]*:\/\/[^/]*(\/.*)?$/i.exec(path);
  if (m) path = m[1] ?? '';
  path = path.split(/[?#]/)[0] ?? '';
  const parts = path.split('/').filter(Boolean);
  if (parts[0] === 'j') parts.shift();
  if (parts.length !== 2) return null;
  const [cid, token] = parts as [string, string];
  return isValidCircleId(cid) && isValidToken(token) ? { cid, token } : null;
}

export const DEFAULT_INVITE_DAYS = 7;
export const MAX_INVITE_DAYS = 30;
const DAY_MS = 86_400_000;

/** Expiry (epoch ms) for a new invite: `days` ahead, clamped to the contract's 30-day maximum (minus a safety margin). */
export const inviteExpiry = (now: number, days = DEFAULT_INVITE_DAYS): number =>
  now + Math.min(Math.max(days, 1), MAX_INVITE_DAYS - 1) * DAY_MS;

export const inviteUsable = (expiresMs: number | null | undefined, now = Date.now()): boolean => expiresMs != null && expiresMs > now;
