/** Actions behind the reading-together screens: join an invite, save a check-in, remove a partner. */
import { useMemo } from 'react';
import { useUid, useWriter } from '../../data';
import type { LocalDate } from '../habit/dates';
import { encodePlan } from './json';
import { totalDays } from './model';
import { checkInRow, putIfNewer, removeRow, updatePartners, withInviter } from './partners';
import type { PlansModel } from './hooks';
import { usePlanActions } from './hooks';
import { parseShippedPlan } from './sharing';
import type * as PlanShare from './share';

export function useShareActions(model: PlansModel) {
  const uid = useUid();
  const actions = usePlanActions();
  const custom = useWriter('customPlans');
  return useMemo(() => {
    const following = (planId: string) => model.subs.some((s) => s.plan.id === planId);
    const follow = (planId: string, start: LocalDate) => {
      // Subscribing again would reset progress, so an existing subscription is left alone.
      if (!following(planId)) actions.subscribe(planId, start);
    };
    return {
      /** Follows the invited plan from [start] and adds the sender as a partner. False when the plan cannot be found. */
      join(invite: PlanShare.Invite, start: LocalDate): boolean {
        let plan = model.catalog.find((p) => p.id === invite.planId);
        if (!plan) {
          const shipped = invite.customPlanJson ? parseShippedPlan(invite.customPlanJson, invite.planId) : null;
          if (!shipped) return false;
          custom.put({ name: shipped.name, description: shipped.description, icon: shipped.icon, json: encodePlan(shipped) }, invite.planId);
          plan = shipped;
        }
        follow(invite.planId, start);
        const days = totalDays(plan);
        updatePartners(uid, (rows) => ({ rows: withInviter(rows, invite, days, Date.now()), result: null }));
        return true;
      },
      /** Stores the check-in (an older one never replaces a newer one) and optionally follows the plan from [followFrom]. Returns whether it was stored. */
      saveCheckIn(checkIn: PlanShare.CheckIn, followFrom?: LocalDate): boolean {
        if (followFrom) follow(checkIn.planId, followFrom);
        return updatePartners(uid, (rows) => {
          const r = putIfNewer(rows, checkInRow(checkIn, Date.now()));
          return { rows: r.rows, result: r.stored };
        });
      },
      remove(partnerId: string, planId: string) {
        updatePartners(uid, (rows) => ({ rows: removeRow(rows, partnerId, planId), result: null }));
      },
    };
  }, [uid, actions, custom, model.subs, model.catalog]);
}
