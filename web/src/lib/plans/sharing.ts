/** Reading together: builds invites and check-ins to send, and works out what a received code would do (Android `PlanSharingRepository`). */
import { formatDate, type LocalDate } from '../habit/dates';
import { parsePlanText } from './catalog';
import { encodePlan } from './json';
import { totalDays, type Plan } from './model';
import { checkInRow } from './partners';
import * as PlanShare from './share';
import { completedDaysOf, type SubscribedPlan } from './subscribed';

export type ShareResult = { kind: 'ready'; text: string; code: string; link: string } | { kind: 'too-large' };

/** An invite to follow [sp] with the same day 1 as the user's own. [origin] is the app's origin, for a tappable web link. */
export function buildInvite(sp: SubscribedPlan, sender: PlanShare.Sender, origin: string): ShareResult {
  const invite: PlanShare.Invite = {
    type: 'invite',
    from: sender,
    planId: sp.plan.id,
    planName: sp.plan.name,
    startDate: sp.startDate,
    ...(sp.plan.custom ? { customPlanJson: encodePlan(sp.plan) } : {}),
  };
  const code = PlanShare.encode(invite);
  if (!code) return { kind: 'too-large' };
  const link = PlanShare.webLink(origin, code);
  return { kind: 'ready', code, link, text: PlanShare.inviteText(invite, code, formatDate(sp.startDate), link) };
}

/** A check-in with the user's finished days on [sp]. */
export function buildCheckIn(sp: SubscribedPlan, sender: PlanShare.Sender, nowMs: number, origin: string): ShareResult {
  const checkIn: PlanShare.CheckIn = {
    type: 'checkin',
    from: sender,
    planId: sp.plan.id,
    planName: sp.plan.name,
    startDate: sp.startDate,
    totalDays: totalDays(sp.plan),
    completed: completedDaysOf(sp),
    sentAt: nowMs,
  };
  const code = PlanShare.encode(checkIn);
  if (!code) return { kind: 'too-large' };
  const link = PlanShare.webLink(origin, code);
  const standing = PlanShare.standing(sp.startDate, checkIn.totalDays, checkIn.completed, sp.today);
  return { kind: 'ready', code, link, text: PlanShare.checkInText(checkIn, code, PlanShare.summary(standing), link) };
}

/** What a pasted or tapped code means for this user, for the screen that confirms it (Android `SharePreview`). */
export type SharePreview =
  | { kind: 'invalid' }
  | { kind: 'invite'; invite: PlanShare.Invite; planKnown: boolean; following: boolean; myStart?: LocalDate }
  | { kind: 'checkin'; checkIn: PlanShare.CheckIn; standing: PlanShare.Standing; following: boolean; planKnown: boolean; known: boolean };

export interface PreviewContext {
  catalog: readonly Plan[];
  subs: readonly SubscribedPlan[];
  partners: readonly { partnerId: string; planId: string }[];
  today: LocalDate;
}

/** A custom plan that came with an invite, as a plan (null when it does not parse). */
export function parseShippedPlan(json: string, planId: string): Plan | null {
  try {
    return { ...parsePlanText(json, true), id: planId, custom: true };
  } catch {
    return null;
  }
}

export function preview(text: string, ctx: PreviewContext): SharePreview {
  const message = PlanShare.decode(text);
  if (!message) return { kind: 'invalid' };
  const mine = ctx.subs.find((s) => s.plan.id === message.planId);
  const inCatalog = ctx.catalog.some((p) => p.id === message.planId);
  if (message.type === 'invite') {
    const known = mine != null || inCatalog || (message.customPlanJson != null && parseShippedPlan(message.customPlanJson, message.planId) != null);
    return { kind: 'invite', invite: message, planKnown: known, following: mine != null, myStart: mine?.startDate };
  }
  return {
    kind: 'checkin',
    checkIn: message,
    standing: PlanShare.standing(message.startDate, message.totalDays, message.completed, ctx.today),
    following: mine != null,
    planKnown: mine != null || inCatalog,
    known: ctx.partners.some((r) => r.partnerId === message.from.id && r.planId === message.planId),
  };
}
