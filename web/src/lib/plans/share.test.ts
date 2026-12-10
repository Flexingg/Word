/** Ported from Android PlanShareTest.kt, plus golden codes produced by the JVM (java.util.zip + Base64 url encoder, same JSON field order as PlanShare.encode). */
import { gzipSync } from 'fflate';
import { describe, expect, it } from 'vitest';
import * as PlanShare from './share';
import type { CheckIn, Invite } from './share';

const anna = { id: 'dev-1234', name: 'Anna' };
const start = '2026-11-01';
const invite = (custom?: string): Invite => ({ type: 'invite', from: anna, planId: 'bible-in-a-year', planName: 'Bible in a Year', startDate: start, ...(custom != null ? { customPlanJson: custom } : {}) });
const checkIn = (done: number[] = [1, 2, 3, 5]): CheckIn => ({
  type: 'checkin', from: anna, planId: 'bible-in-a-year', planName: 'Bible in a Year', startDate: start, totalDays: 365, completed: new Set(done), sentAt: 1_791_799_200_000,
});
const b64url = (b: Uint8Array) => Buffer.from(b).toString('base64url');
/** A code whose payload is [json], to feed the decoder things the encoder would never produce. */
const forge = (json: string) => PlanShare.PREFIX + b64url(gzipSync(new TextEncoder().encode(json)));
const gunzipJson = (code: string) => JSON.parse(new TextDecoder().decode(require('node:zlib').gunzipSync(Buffer.from(code.slice(6), 'base64url'))));

// Produced on the JVM (OpenJDK 21) by building the same JSON as PlanShare.encode and gzip+base64url-ing it.
const GOLD = {
  invite:
    'WORD1.H4sIAAAAAAAA_yXKMQqAMAyF4auUzA00VRy66S0cK80QkCBaCiLe3RS3_328Bxok8iAFEhRuSHEYwYPanFWz5WG5ybYzimLGm_PZtT-Wzk7UZbf-fJnGECckwkAG1UC0SWV4PzRsWMttAAAA',
  checkin:
    'WORD1.H4sIAAAAAAAA_yXNQQrCQAwF0KsMWU9gMmMr7U5v0WXaDhiUICpFkd7dPxiy-P8RyJc2GiWSrTTSWjeWXA4UyVFP7op4R5xtvlU2Z-VP1UfTdnFuHMyDhunPT2hOuWcRTgJ4AZZLXa7maPhS-i7SGypcYgdTnMhxwA45tdl_vWNtQJUAAAA',
  custom:
    'WORD1.H4sIAAAAAAAA_zWOQQqDMBBFr1L-WsHY0oW7bgueoNNFaqZtII5FJVDEu3cSK7N58zL_kwURjSngHRo4jqWpjycUEF0vIlbxo9h74YRJtxtPinVVn0tjysqomFV4iX7Ol8Gm24W0mdBQbiAUBLE9Z9PuZmTrvLwmtTcNOPul9CfCxN3sB9kfgn1wyNF_7MkjS7e1XYe3HAxhvetg_QH1TN062AAAAA',
  unicode:
    'WORD1.H4sIAAAAAAAA_yXNUQrCMAzG8auUPDeQtDrZHr2FvnVbwaBU0TEU8SYeQPAY3sST-BVDXv4_ArnTTJ16spE6GvPMGuKCPBXk9vh5u-_zhTwhe-sPma1w4ltO56r1al3ZWXHJbf58gQYJDauyKGACDLs87K2g8Ck2S09XqHIUgSWc6KrFtkHqPH5upiGbmQAAAA',
};
const CUSTOM_PLAN = '{"id":"mine","name":"Mine","readings":[{"day":1,"sections":[{"label":"","reference":"John 1"}]}]}';

describe('Android golden codes', () => {
  it('decodes an invite made on Android', () => {
    expect(PlanShare.decode(GOLD.invite)).toEqual(invite());
  });
  it('decodes a check-in made on Android', () => {
    expect(PlanShare.decode(GOLD.checkin)).toEqual({ ...checkIn(), completed: new Set([1, 2, 3, 5]) });
  });
  it('decodes an invite with a custom plan, and non-ASCII names', () => {
    const got = PlanShare.decode(GOLD.custom) as Invite;
    expect(got.planId).toBe('mine');
    expect(got.customPlanJson).toBe(CUSTOM_PLAN);
    const u = PlanShare.decode(GOLD.unicode) as CheckIn;
    expect(u.from.name).toBe('Zoë ✨');
    expect(u.completed.size).toBe(300);
  });
  it('encodes the same JSON (field order and values) the Android encoder writes', () => {
    expect(gunzipJson(PlanShare.encode(invite())!)).toEqual(gunzipJson(GOLD.invite));
    expect(JSON.stringify(gunzipJson(PlanShare.encode(checkIn())!))).toBe(JSON.stringify(gunzipJson(GOLD.checkin)));
    expect(JSON.stringify(gunzipJson(PlanShare.encode({ ...invite(CUSTOM_PLAN), planId: 'mine', planName: 'Mine' })!))).toBe(JSON.stringify(gunzipJson(GOLD.custom)));
  });
  it('produces the same base64url+gzip framing (1f8b header, URL-safe, no padding)', () => {
    const code = PlanShare.encode(invite())!;
    expect(code.startsWith('WORD1.H4sI')).toBe(true);
    expect(code).not.toMatch(/[+/=]/);
  });
});

describe('round trips', () => {
  it('invite', () => {
    const code = PlanShare.encode(invite())!;
    expect(code.startsWith('WORD1.')).toBe(true);
    expect(PlanShare.decode(code)).toEqual(invite());
  });
  it('check-in', () => expect(PlanShare.decode(PlanShare.encode(checkIn())!)).toEqual(checkIn()));
  it('custom plan travels inside the invite', () => {
    const got = PlanShare.decode(PlanShare.encode(invite(CUSTOM_PLAN))!) as Invite;
    expect(got.customPlanJson).toBe(CUSTOM_PLAN);
  });
  it('a code is small', () => {
    expect(PlanShare.encode(invite())!.length).toBeLessThan(300);
    expect(PlanShare.encode(checkIn(Array.from({ length: 300 }, (_, i) => i + 1)))!.length).toBeLessThan(300);
  });
});

describe('finding the code in what people paste', () => {
  it('decodes a link and a whole chat message', () => {
    const code = PlanShare.encode(invite())!;
    expect(PlanShare.decode(PlanShare.link(code))).toEqual(invite());
    expect(PlanShare.decode(PlanShare.webLink('https://x.test', code))).toEqual(invite());
    expect(PlanShare.decode(PlanShare.inviteText(invite(), code, 'Nov 1'))).toEqual(invite());
    expect(PlanShare.decode(`  hey!! \n${code}\nthanks `)).toEqual(invite());
    expect(PlanShare.extractCode('x ' + code + ' y')).toBe(code);
  });
  it('check-in text mentions who and what', () => {
    const text = PlanShare.checkInText(checkIn(), PlanShare.encode(checkIn())!, '12 of 365 days');
    expect(text.startsWith("Anna's Bible in a Year check-in: 12 of 365 days")).toBe(true);
    expect(PlanShare.decode(text)).toEqual(checkIn());
    const nameless = PlanShare.checkInText({ ...checkIn(), from: { id: 'x', name: ' ' } }, 'WORD1.x', 'ok');
    expect(nameless.startsWith('My Bible in a Year check-in: ok')).toBe(true);
  });
  it('invite text matches Android wording', () => {
    expect(PlanShare.inviteText(invite(), 'WORD1.x', 'Nov 1, 2026')).toBe(
      'Read Bible in a Year with me in the Word app, starting Nov 1, 2026.\n\nTap to join: word://join?code=WORD1.x\n\nIf the link does not open, copy this code and paste it in Word under Plans > Join with a code:\nWORD1.x',
    );
  });
});

describe('refusing what it should refuse', () => {
  it('garbage is not a message', () => {
    for (const t of ['', 'hello there', 'WORD1.', 'WORD1.not-gzip-at-all', 'WORD2.abc']) expect(PlanShare.decode(t)).toBeNull();
  });
  it('unknown version', () => {
    expect(PlanShare.decode(forge('{"v":2,"t":"invite","id":"a","p":"x","pn":"X","s":"2026-11-01"}'))).toBeNull();
    expect(PlanShare.decode(forge('{"t":"invite","id":"a","p":"x","pn":"X","s":"2026-11-01"}'))).toBeNull();
  });
  it('missing or bad fields', () => {
    const ok = '{"v":1,"t":"invite","id":"a","n":"Bo","p":"plan-1","pn":"Plan","s":"2026-11-01"}';
    expect(PlanShare.decode(forge(ok))).not.toBeNull();
    expect(PlanShare.decode(forge(ok.replace('"id":"a",', '')))).toBeNull();
    expect(PlanShare.decode(forge(ok.replace('2026-11-01', '2026-13-45')))).toBeNull();
    expect(PlanShare.decode(forge(ok.replace('plan-1', 'bad id/with spaces')))).toBeNull();
    expect(PlanShare.decode(forge(ok.replace('"pn":"Plan",', '')))).toBeNull();
    expect(PlanShare.decode(forge(ok.replace('invite', 'mystery')))).toBeNull();
  });
  it('check-in days must fit the plan', () => {
    const ci = (x: string, total = 30) => forge(`{"v":1,"t":"checkin","id":"a","n":"Bo","p":"p","pn":"P","s":"2026-11-01","d":${total},"x":"${x}","at":5}`);
    expect(PlanShare.decode(ci('1-3,5'))).not.toBeNull();
    expect(PlanShare.decode(ci(''))).not.toBeNull();
    expect(PlanShare.decode(ci('1-31'))).toBeNull();
    expect(PlanShare.decode(ci('0-3'))).toBeNull();
    expect(PlanShare.decode(ci('5-3'))).toBeNull();
    expect(PlanShare.decode(ci('a-b'))).toBeNull();
    expect(PlanShare.decode(ci('1', 100_000))).toBeNull();
    expect(PlanShare.decode(forge('{"v":1,"t":"checkin","id":"a","p":"p","pn":"P","s":"2026-11-01","x":"1","at":5}'))).toBeNull();
  });
  it('a tiny code cannot expand into memory', () => {
    const code = PlanShare.PREFIX + b64url(gzipSync(new Uint8Array(2 * 1024 * 1024)));
    expect(code.length).toBeLessThan(10_000);
    expect(PlanShare.decode(code)).toBeNull();
  });
  it('an oversized invite is not encoded', () => {
    let seed = 7;
    const rnd = () => {
      seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5;
      return seed >>> 0;
    };
    const huge = Array.from({ length: 60_000 }, () => String.fromCharCode(97 + (rnd() % 26))).join('');
    expect(PlanShare.encode(invite(huge))).toBeNull();
  });
  it('long names are trimmed', () => {
    const long = { ...invite(), from: { id: 'id', name: 'N'.repeat(200) }, planName: 'P'.repeat(300) };
    const got = PlanShare.decode(PlanShare.encode(long)!) as Invite;
    expect(got.from.name.length).toBe(40);
    expect(got.planName.length).toBe(80);
  });
  it('a missing name becomes a friend', () => {
    const got = PlanShare.decode(forge('{"v":1,"t":"invite","id":"a","p":"p","pn":"P","s":"2026-11-01"}')) as Invite;
    expect(got.from.name).toBe('A friend');
  });
});

describe('day sets', () => {
  it('ranges', () => {
    expect(PlanShare.daysToRanges([])).toBe('');
    expect(PlanShare.daysToRanges([9, 1, 2, 3, 5, 8])).toBe('1-3,5,8-9');
    expect(PlanShare.daysToRanges([4])).toBe('4');
    expect(PlanShare.daysToRanges([0, -3, 1, 2, 2])).toBe('1-2');
    expect(PlanShare.rangesToDays('1-3,5,8-9', 365)).toEqual(new Set([1, 2, 3, 5, 8, 9]));
    expect(PlanShare.rangesToDays('', 365)).toEqual(new Set());
    expect(PlanShare.rangesToDays(' 1-2 , 3 ', 365)).toEqual(new Set([1, 2, 3]));
    expect(PlanShare.rangesToDays('1-3,', 365)).toBeNull();
  });
});

describe('how someone is doing', () => {
  it('before the start date', () => {
    const s = PlanShare.standing(start, 365, new Set(), '2026-10-30');
    expect(s.started).toBe(false);
    expect(s.missed).toBe(0);
    expect(s.behind).toBe(false);
  });
  it('on track then behind', () => {
    const today = '2026-11-05';
    const onTrack = PlanShare.standing(start, 365, new Set([1, 2, 3, 4]), today);
    expect(onTrack.todayDay).toBe(5);
    expect(onTrack.missed).toBe(0);
    expect(onTrack.behind).toBe(false);
    const one = PlanShare.standing(start, 365, new Set([1, 2, 4]), today);
    expect(one.missed).toBe(1);
    expect(one.behind).toBe(false);
    const behind = PlanShare.standing(start, 365, new Set([1, 4]), today);
    expect(behind.missed).toBe(2);
    expect(behind.behind).toBe(true);
  });
  it('ignores days past the plan and counts finished', () => {
    const s = PlanShare.standing(start, 3, new Set([1, 2, 3]), '2027-06-01');
    expect(s.finished).toBe(true);
    expect(s.missed).toBe(0);
    expect(s.progress).toBeCloseTo(1, 4);
    const late = PlanShare.standing(start, 3, new Set([1]), '2027-06-01');
    expect(late.missed).toBe(2);
    expect(late.total).toBe(3);
  });
  it('summary words', () => {
    const today = '2026-11-05';
    const sum = (done: number[], t = today, total = 365) => PlanShare.summary(PlanShare.standing(start, total, new Set(done), t));
    expect(sum([1, 2, 3, 4])).toBe('4 of 365 days done, on track');
    expect(sum([1, 2, 4])).toBe('3 of 365 days done, 1 day behind');
    expect(sum([1, 4])).toBe('2 of 365 days done, 2 days behind');
    expect(sum([], '2026-10-01')).toBe('0 of 365 days done - not started yet');
    expect(sum([1, 2, 3], '2027-01-01', 3)).toBe('3 of 3 days done - finished!');
  });
});
