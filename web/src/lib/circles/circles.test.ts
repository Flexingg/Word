import { describe, expect, it } from 'vitest';
import { buildInviteLink, generateToken, inviteExpiry, inviteUsable, isValidToken, parseInviteLink } from './links';
import {
  activityCutoff,
  buildProgress,
  clip,
  defaultShares,
  ellipsize,
  localDay,
  prayedSummary,
  prayedToday,
  progressLine,
  reactionCounts,
  readCircle,
  readPrayer,
  readShares,
  sharedPrayerText,
  summaries,
  timeAgo,
  activePrayers,
  answeredPrayers,
} from './model';

const CID = 'AbCdEfGhIjKlMnOpQrSt';

describe('invite tokens and links', () => {
  it('generates 32 URL-safe characters, different each time', () => {
    const a = generateToken();
    const b = generateToken();
    expect(a).toMatch(/^[A-Za-z0-9_-]{32}$/);
    expect(isValidToken(a)).toBe(true);
    expect(a).not.toBe(b);
  });
  it('maps every byte value onto the alphabet', () => {
    const t = generateToken((n) => Uint8Array.from({ length: n }, (_, i) => i * 8 + 255));
    expect(isValidToken(t)).toBe(true);
  });
  it('builds and parses the canonical link', () => {
    const token = generateToken();
    const link = buildInviteLink(CID, token);
    expect(link).toBe(`https://word.cor925.com/j/${CID}/${token}`);
    expect(parseInviteLink(link)).toEqual({ cid: CID, token });
  });
  it('parses paths, trailing slashes, queries and surrounding space', () => {
    const token = 'a'.repeat(32);
    expect(parseInviteLink(`/j/${CID}/${token}`)).toEqual({ cid: CID, token });
    expect(parseInviteLink(`  http://localhost:5174/j/${CID}/${token}/?x=1#h `)).toEqual({ cid: CID, token });
    expect(parseInviteLink(`${CID}/${token}`)).toEqual({ cid: CID, token });
  });
  it('rejects malformed links', () => {
    expect(parseInviteLink('')).toBeNull();
    expect(parseInviteLink('https://word.cor925.com/j/' + CID)).toBeNull();
    expect(parseInviteLink(`/j/${CID}/short`)).toBeNull();
    expect(parseInviteLink(`/j/${CID}/${'a'.repeat(33)}`)).toBeNull();
    expect(parseInviteLink(`/x/${CID}/${'a'.repeat(32)}/extra`)).toBeNull();
    expect(parseInviteLink(`/j/${CID}/${'a'.repeat(31)}!`)).toBeNull();
  });
  it('expires in 7 days by default and never beyond 30', () => {
    const now = 1_000_000;
    expect(inviteExpiry(now)).toBe(now + 7 * 86_400_000);
    expect(inviteExpiry(now, 90)).toBeLessThan(now + 30 * 86_400_000);
    expect(inviteUsable(now + 1, now)).toBe(true);
    expect(inviteUsable(now, now)).toBe(false);
    expect(inviteUsable(null, now)).toBe(false);
  });
});

describe('shares and circle mapping', () => {
  it('uses the contract defaults and the couple preset', () => {
    expect(defaultShares()).toEqual({ progress: true, highlights: false, memory: false });
    expect(defaultShares(true)).toEqual({ progress: true, highlights: true, memory: true });
    expect(readShares(undefined)).toEqual({ progress: false, highlights: false, memory: false });
  });
  it('maps a circle doc defensively', () => {
    expect(readCircle('c1', { name: 'Us', kind: 'couple', owners: ['a'], members: ['a', 'b', 3] })).toEqual({
      id: 'c1',
      name: 'Us',
      kind: 'couple',
      owners: ['a'],
      members: ['a', 'b'],
      verseOfWeek: null,
      catechismOfWeek: null,
    });
    expect(readCircle('c2', {}).kind).toBe('group');
  });
  it('clips text without splitting surrogate pairs', () => {
    expect(clip('  hello  ', 10)).toBe('hello');
    expect(clip('abcdef', 3)).toBe('abc');
    expect(clip('ab😀', 3)).toBe('ab');
    expect(ellipsize('a  b\nc', 20)).toBe('a b c');
    expect(ellipsize('x'.repeat(50), 10)).toHaveLength(10);
  });
});

describe('progress payload', () => {
  it('builds the contract fields', () => {
    expect(buildProgress({ streak: 12.7, todayDone: true, todayPassages: ['John 3'], planName: 'Gospels', planDay: 4 })).toEqual({
      streak: 12,
      todayDone: true,
      todayLabel: 'John 3',
      planName: 'Gospels',
      planDay: 4,
    });
  });
  it('summarises many passages and drops a missing plan', () => {
    const p = buildProgress({ streak: 0, todayDone: true, todayPassages: ['John 3', 'John 4', 'John 5'], planName: 'X', planDay: 0 });
    expect(p.todayLabel).toBe('John 3 and 2 more');
    expect(p.planName).toBeNull();
    expect(p.planDay).toBeNull();
    expect(buildProgress({ streak: 1, todayDone: false, todayPassages: [] }).todayLabel).toBe('');
  });
  it('describes a member', () => {
    expect(progressLine(undefined, true)).toBe('Progress not shared');
    const base = { streak: 3, todayDone: false, todayLabel: '', planName: 'Gospels', planDay: 4, updatedMs: 1 };
    expect(progressLine(base, false)).toBe('Progress not shared');
    expect(progressLine(base, true)).toBe('Gospels, day 4');
    expect(progressLine({ ...base, todayDone: true, todayLabel: 'John 3' }, true)).toBe('Read today: John 3');
  });
});

describe('prayer helpers', () => {
  const p = readPrayer('p1', {
    text: 'Healing',
    forWhom: 'Mom',
    author: 'u1',
    authorName: 'Sarah',
    prayedBy: { u1: '2026-12-08', u2: '2026-12-07', bad: 5 },
    prayedCount: 3,
  });
  it('maps and ignores bad entries', () => {
    expect(p.prayedBy).toEqual({ u1: '2026-12-08', u2: '2026-12-07' });
    expect(p.answeredMs).toBeNull();
  });
  it('knows who prayed today', () => {
    expect(prayedToday(p, 'u1', '2026-12-08')).toBe(true);
    expect(prayedToday(p, 'u2', '2026-12-08')).toBe(false);
    const names = new Map([['u1', 'Sarah'], ['u2', 'Mom']]);
    expect(prayedSummary(p, names, '2026-12-08')).toBe('Prayed today by Sarah · 3 total');
    expect(prayedSummary(p, names, '2026-12-01')).toBe('Prayed 3 times');
    expect(prayedSummary({ prayedBy: {}, prayedCount: 0 }, names)).toBe('');
  });
  it('formats the local day', () => {
    expect(localDay(new Date(2026, 0, 5))).toBe('2026-01-05');
  });
  it('splits active and answered', () => {
    const a = readPrayer('a', { created: 5 });
    const b = readPrayer('b', { created: 9 });
    const c = readPrayer('c', { answered: 7 });
    const d = readPrayer('d', { answered: 8 });
    expect(activePrayers([a, b, c, d]).map((x) => x.id)).toEqual(['b', 'a']);
    expect(answeredPrayers([a, b, c, d]).map((x) => x.id)).toEqual(['d', 'c']);
  });
  it('builds the text of a shared personal prayer', () => {
    expect(sharedPrayerText(' Mom ', '')).toBe('Mom');
    expect(sharedPrayerText('Mom', 'Surgery on Friday')).toBe('Mom\n\nSurgery on Friday');
    expect(sharedPrayerText('x', 'y'.repeat(3000))).toHaveLength(2000);
  });
});

describe('activity helpers', () => {
  it('counts reactions in display order', () => {
    expect(reactionCounts({ a: 'amen', b: '🙏', c: '🙏', d: '🙌' })).toEqual([
      { emoji: '🙏', count: 2 },
      { emoji: '🙌', count: 1 },
      { emoji: 'amen', count: 1 },
    ]);
  });
  it('keeps summaries within the 200 character cap', () => {
    expect(summaries.prayer('Sarah', 'x'.repeat(500), 'Mom').length).toBeLessThanOrEqual(200);
    expect(summaries.joined('Sam', 'Us')).toBe('Sam joined Us');
  });
  it('cuts off at 60 days', () => {
    expect(activityCutoff(61 * 86_400_000)).toBe(86_400_000);
  });
  it('ignores reactions and prayed keys of people who left', () => {
    expect(reactionCounts({ a: '🙏', gone: '🙏' }, new Set(['a']))).toEqual([{ emoji: '🙏', count: 1 }]);
    const names = new Map([['u1', 'Sarah']]);
    expect(prayedSummary({ prayedBy: { u1: '2026-12-08', gone: '2026-12-08' }, prayedCount: 2 }, names, '2026-12-08')).toBe('Prayed today by Sarah · 2 total');
  });
  it('words relative times', () => {
    const now = 10_000_000_000;
    expect(timeAgo(null, now)).toBe('just now');
    expect(timeAgo(now - 5 * 60_000, now)).toBe('5 min ago');
    expect(timeAgo(now - 3 * 3_600_000, now)).toBe('3 h ago');
    expect(timeAgo(now - 2 * 86_400_000, now)).toBe('2 d ago');
  });
});
