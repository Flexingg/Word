import { useHabit, useMilestoneEngine } from '../lib/habit/hooks';
import { useCircleHighlightsWriter } from '../features/circles/layerWriter';
import { useCircleProgressWriter } from '../features/circles/progressWriter';
import { usePlanAutoComplete, usePlans } from '../lib/plans/hooks';

/**
 * App-wide habit engines (Android `HabitEngine`): completes plan days and records milestones while the user reads or
 * listens anywhere in the app, not only while Today/Plans/Progress are open. Both hooks are idempotent.
 */
export default function HabitEngines() {
  const plans = usePlans();
  const habit = useHabit(plans, { heatmapWeeks: 1 });
  usePlanAutoComplete(plans);
  useMilestoneEngine(habit);
  useCircleProgressWriter(plans, habit);
  useCircleHighlightsWriter();
  return null;
}
