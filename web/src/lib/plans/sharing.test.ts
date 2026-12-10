import { describe, expect, it } from 'vitest';
import { makePlan, type Plan } from './model';
import { decode, type CheckIn, type Invite } from './share';
import { buildCheckIn, buildInvite, preview } from './sharing';
import type { SubscribedPlan } from './subscribed';

const day = (n: number) => ({ day: n, sections: [{ label: '', reference: 'John 1', chapters: [{ book: 43, chapter: 1 }] }] });
const plan: Plan = makePlan({ id: 'p1', name: 'My Plan', days: [day(1), day(2), day(3), day(4), day(5)] });
const sp = (custom = false): SubscribedPlan => ({ plan: { ...plan, custom }, startDate: '2026-11-01', completed: new Map([[1, 'read'], [2, 'manual']]), today: '2026-11-04' });
const me = { id: 'me-1', name: 'Me' };

describe('sharing', () => {
  it('builds an invite that round-trips with a web link', () => {
    const r = buildInvite(sp(), me, 'https://word.example');
    if (r.kind !== 'ready') throw new Error('too large');
    expect(r.link).toBe(`https://word.example/plans/join?code=${r.code}`);
    const got = decode(r.text) as Invite;
    expect(got).toMatchObject({ type: 'invite', planId: 'p1', startDate: '2026-11-01', from: me });
    expect(got.customPlanJson).toBeUndefined();
  });
  it('a custom plan travels with its invite', () => {
    const r = buildInvite(sp(true), me, 'https://x');
    if (r.kind !== 'ready') throw new Error('too large');
    expect(JSON.parse((decode(r.code) as Invite).customPlanJson!).readings).toHaveLength(5);
  });
  it('builds a check-in with the finished days and a standing summary', () => {
    const r = buildCheckIn(sp(), me, 123, 'https://x');
    if (r.kind !== 'ready') throw new Error('too large');
    expect(r.text.startsWith("Me's My Plan check-in: 2 of 5 days done, 1 day behind")).toBe(true);
    const c = decode(r.text) as CheckIn;
    expect(c.completed).toEqual(new Set([1, 2])); expect(c.totalDays).toBe(5); expect(c.sentAt).toBe(123);
  });
  it('previews what a code would do', () => {
    const inv = buildInvite(sp(), { id: 'a', name: 'Anna' }, 'https://x');
    const ci = buildCheckIn(sp(), { id: 'a', name: 'Anna' }, 5, 'https://x');
    if (inv.kind !== 'ready' || ci.kind !== 'ready') throw new Error();
    const ctx = { catalog: [plan], subs: [] as SubscribedPlan[], partners: [{ partnerId: 'a', planId: 'p1' }], today: '2026-11-04' };
    expect(preview('nope', ctx).kind).toBe('invalid');
    expect(preview(inv.text, ctx)).toMatchObject({ kind: 'invite', planKnown: true, following: false });
    expect(preview(inv.text, { ...ctx, catalog: [] })).toMatchObject({ kind: 'invite', planKnown: false });
    expect(preview(inv.text, { ...ctx, subs: [sp()] })).toMatchObject({ kind: 'invite', following: true, myStart: '2026-11-01' });
    expect(preview(ci.text, ctx)).toMatchObject({ kind: 'checkin', known: true, planKnown: true, following: false });
    expect(preview(ci.text, { ...ctx, partners: [] })).toMatchObject({ known: false });
  });
});
