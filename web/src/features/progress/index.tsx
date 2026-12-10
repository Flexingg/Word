import { Route, Routes } from 'react-router';
import { Button, EmptyState, PageHeader, Spinner } from '../../ui';
import { useMilestoneEngine, useHabit } from '../../lib/habit/hooks';
import { usePlanAutoComplete, usePlans } from '../../lib/plans/hooks';
import { CoverageMap } from './CoverageMap';
import { Heatmap } from './Heatmap';
import { MilestonesSection } from './MilestonesSection';
import { StatsSection } from './StatsSection';
import { YearInReview } from './YearInReview';
import s from './progress.module.css';

function ProgressHome() {
  const plans = usePlans();
  const model = useHabit(plans, { heatmapWeeks: 53 });
  useMilestoneEngine(model);
  usePlanAutoComplete(plans);
  const { stats } = model;

  return (
    <div className={`${s.page} ${s.home}`}>
      <PageHeader title="Progress" subtitle="Every minute in the Word counts." actions={<Button to="/progress/year" variant="tonal" size="sm" icon="star">Year in Review</Button>} />
      {model.loading ? (
        <div className={s.loading}>
          <Spinner />
        </div>
      ) : (
        <>
          <StatsSection stats={stats} />
          <Heatmap heatmap={stats.heatmap} />
          <CoverageMap coverage={stats.coverage} />
          <MilestonesSection />
        </>
      )}
    </div>
  );
}

export default function ProgressPage() {
  return (
    <Routes>
      <Route index element={<ProgressHome />} />
      <Route path="year" element={<YearInReview />} />
      <Route path="*" element={<EmptyState icon="progress" title="Nothing here" action={<Button to="/progress">Back to Progress</Button>} />} />
    </Routes>
  );
}
