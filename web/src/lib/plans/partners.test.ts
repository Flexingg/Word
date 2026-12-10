import { describe, expect, it } from 'vitest';
import { checkInRow, putIfNewer, removeRow, toPartner, partnerStanding, withInviter } from './partners';
import type { CheckIn, Invite } from './share';

const anna = { id: 'a1', name: 'Anna' };
const ci = (sentAt: number, days: number[]): CheckIn => ({ type: 'checkin', from: anna, planId: 'p', planName: 'P', startDate: '2026-11-01', totalDays: 30, completed: new Set(days), sentAt });
const inv: Invite = { type: 'invite', from: anna, planId: 'p', planName: 'P', startDate: '2026-11-01' };

describe('partner list', () => {
  it('a newer check-in replaces an older one, an older one never replaces a newer one', () => {
    let rows = putIfNewer([], checkInRow(ci(100, [1, 2]), 1)).rows;
    expect(toPartner(rows[0]!).completed).toEqual(new Set([1, 2]));
    const newer = putIfNewer(rows, checkInRow(ci(200, [1, 2, 3]), 2));
    expect(newer.stored).toBe(true);
    rows = newer.rows;
    expect(rows).toHaveLength(1);
    expect(toPartner(rows[0]!).completed).toEqual(new Set([1, 2, 3]));
    const stale = putIfNewer(rows, checkInRow(ci(150, [1]), 3));
    expect(stale.stored).toBe(false);
    expect(toPartner(stale.rows[0]!).completed).toEqual(new Set([1, 2, 3]));
    // Same timestamp is accepted (Android: only strictly older is refused).
    expect(putIfNewer(rows, checkInRow(ci(200, [1, 2, 3, 4]), 4)).stored).toBe(true);
  });
  it('joining adds the inviter once, with no check-in, and never clobbers a real check-in', () => {
    const joined = withInviter([], inv, 30, 5);
    expect(joined).toHaveLength(1);
    expect(toPartner(joined[0]!).hasCheckIn).toBe(false);
    const withReal = putIfNewer(joined, checkInRow(ci(100, [1]), 6)).rows;
    expect(withInviter(withReal, inv, 30, 7)[0]!.asOf).toBe(100);
  });
  it('removes by partner and plan only', () => {
    const rows = [...withInviter([], inv, 30, 1), ...withInviter([], { ...inv, planId: 'q' }, 30, 1)];
    expect(removeRow(rows, 'a1', 'p').map((r) => r.planId)).toEqual(['q']);
  });
  it('standing from a stored partner', () => {
    const p = toPartner(checkInRow(ci(100, [1, 2, 4]), 1));
    const s = partnerStanding(p, '2026-11-05');
    expect(s.missed).toBe(1);
    expect(s.done).toBe(3);
    expect(s.behind).toBe(false);
    expect(partnerStanding(p, '2026-11-08').behind).toBe(true);
  });
});
