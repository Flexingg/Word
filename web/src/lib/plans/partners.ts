/**
 * Reading partners, kept on this device only (Android's `plan_partners` table is not synced either, and the Firestore
 * rules have no collection for it). One list and one sharing profile per signed-in user, in localStorage.
 */
import { useEffect, useMemo, useSyncExternalStore } from 'react';
import { createStore } from '../stores/createStore';
import type { LocalDate } from '../habit/dates';
import * as PlanShare from './share';

/** A reading partner's latest check-in on one plan (Android `PartnerEntity`). `asOf` is 0 for a partner who joined but has not checked in. */
export interface PartnerRow {
  partnerId: string;
  planId: string;
  name: string;
  planName: string;
  startDate: LocalDate;
  totalDays: number;
  /** Day ranges, e.g. `1-3,5`. */
  completed: string;
  asOf: number;
  updated: number;
}

export interface Partner extends Omit<PartnerRow, 'completed'> {
  completed: Set<number>;
  hasCheckIn: boolean;
}

export function toPartner(r: PartnerRow): Partner {
  return { ...r, completed: PlanShare.rangesToDays(r.completed, r.totalDays) ?? new Set(), hasCheckIn: r.asOf > 0 };
}

export const partnerStanding = (p: Partner, today: LocalDate) => PlanShare.standing(p.startDate, p.totalDays, p.completed, today);

// ----- pure list operations (Android PartnerDao) ----------------------------------------------------------------------

const same = (a: PartnerRow, partnerId: string, planId: string) => a.partnerId === partnerId && a.planId === planId;

export const getPartner = (rows: readonly PartnerRow[], partnerId: string, planId: string) => rows.find((r) => same(r, partnerId, planId));

/** Replaces the row for that partner and plan (insert or replace). */
export function putRow(rows: readonly PartnerRow[], row: PartnerRow): PartnerRow[] {
  return [...rows.filter((r) => !same(r, row.partnerId, row.planId)), row];
}

/** An older check-in arriving late must not overwrite a newer one. Returns the new list and whether the row was stored. */
export function putIfNewer(rows: readonly PartnerRow[], row: PartnerRow): { rows: PartnerRow[]; stored: boolean } {
  const existing = getPartner(rows, row.partnerId, row.planId);
  if (existing && existing.asOf > row.asOf) return { rows: [...rows], stored: false };
  return { rows: putRow(rows, row), stored: true };
}

export const removeRow = (rows: readonly PartnerRow[], partnerId: string, planId: string): PartnerRow[] => rows.filter((r) => !same(r, partnerId, planId));

/** The sender of an invite becomes a partner on joining (no check-in yet); an existing partner is left alone. */
export function withInviter(rows: readonly PartnerRow[], invite: PlanShare.Invite, totalDays: number, now: number): PartnerRow[] {
  if (getPartner(rows, invite.from.id, invite.planId)) return [...rows];
  return putRow(rows, {
    partnerId: invite.from.id,
    planId: invite.planId,
    name: invite.from.name,
    planName: invite.planName,
    startDate: invite.startDate,
    totalDays,
    completed: '',
    asOf: 0,
    updated: now,
  });
}

export function checkInRow(c: PlanShare.CheckIn, now: number): PartnerRow {
  return {
    partnerId: c.from.id,
    planId: c.planId,
    name: c.from.name,
    planName: c.planName,
    startDate: c.startDate,
    totalDays: c.totalDays,
    completed: PlanShare.daysToRanges(c.completed),
    asOf: c.sentAt,
    updated: now,
  };
}

function sanitize(raw: unknown): PartnerRow[] {
  if (!Array.isArray(raw)) return [];
  return raw.flatMap((r): PartnerRow[] => {
    if (!r || typeof r !== 'object') return [];
    const o = r as Record<string, unknown>;
    if (typeof o.partnerId !== 'string' || typeof o.planId !== 'string' || typeof o.name !== 'string' || typeof o.planName !== 'string') return [];
    if (typeof o.startDate !== 'string' || typeof o.totalDays !== 'number' || typeof o.completed !== 'string') return [];
    return [{ partnerId: o.partnerId, planId: o.planId, name: o.name, planName: o.planName, startDate: o.startDate, totalDays: o.totalDays, completed: o.completed, asOf: Number(o.asOf) || 0, updated: Number(o.updated) || 0 }];
  });
}

// ----- per-device persistence -----------------------------------------------------------------------------------------

const key = (uid: string) => `word.plans.partners.v1.${uid}`;
const profileKey = (uid: string) => `word.plans.sharing.v1.${uid}`;

function readJson(k: string): unknown {
  try {
    const t = localStorage.getItem(k);
    return t ? JSON.parse(t) : undefined;
  } catch {
    return undefined;
  }
}
function writeJson(k: string, v: unknown) {
  try {
    localStorage.setItem(k, JSON.stringify(v));
  } catch {
    /* private mode or full: the in-memory copy still works for this session */
  }
}

/** Bumped on every change (also from other tabs) so hooks re-read. */
const rev = createStore({ n: 0 });
const memory = new Map<string, PartnerRow[]>();
const bump = () => rev.set((s) => ({ n: s.n + 1 }));

export function loadPartners(uid: string): PartnerRow[] {
  return memory.has(uid) ? memory.get(uid)! : sanitize(readJson(key(uid)));
}
function save(uid: string, rows: PartnerRow[]) {
  memory.set(uid, rows);
  writeJson(key(uid), rows);
  bump();
}

/** Runs [fn] on the stored list and saves the result. */
export function updatePartners<T>(uid: string, fn: (rows: PartnerRow[]) => { rows: PartnerRow[]; result: T }): T {
  const out = fn(loadPartners(uid));
  save(uid, out.rows);
  return out.result;
}

/** Who the user is when sharing: a name partners see, and a random id that stays the same on every message. */
export interface SharingProfile {
  id: string;
  name: string;
}
export function loadProfile(uid: string): SharingProfile {
  const raw = readJson(profileKey(uid)) as Partial<SharingProfile> | undefined;
  const id = typeof raw?.id === 'string' && raw.id ? raw.id : crypto.randomUUID();
  const profile = { id, name: typeof raw?.name === 'string' ? raw.name : '' };
  if (raw?.id !== id) writeJson(profileKey(uid), profile);
  return profile;
}
export function setProfileName(uid: string, name: string) {
  writeJson(profileKey(uid), { ...loadProfile(uid), name: name.trim().slice(0, 40) });
  bump();
}
export const senderOf = (uid: string): PlanShare.Sender => {
  const p = loadProfile(uid);
  return { id: p.id, name: p.name };
};

/** Every partner on this device (this user), newest check-in first. */
export function usePartners(uid: string): Partner[] {
  const n = useSyncExternalStore(rev.subscribe, () => rev.get().n);
  useEffect(() => {
    const onStorage = (e: StorageEvent) => {
      if (e.key === key(uid)) {
        memory.delete(uid);
        bump();
      }
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, [uid]);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  return useMemo(() => loadPartners(uid).map(toPartner).sort((a, b) => b.asOf - a.asOf || a.name.localeCompare(b.name)), [uid, n]);
}

export function useSharingName(uid: string): string {
  const n = useSyncExternalStore(rev.subscribe, () => rev.get().n);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  return useMemo(() => loadProfile(uid).name, [uid, n]);
}
