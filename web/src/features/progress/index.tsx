import { ComingSoon } from '../../ui';

/** Progress: streaks, heatmap, coverage map, milestones. Owned by the progress feature agent. */
export default function ProgressPage() {
  return (
    <ComingSoon
      title="Progress"
      subtitle="Streaks, coverage and milestones"
      icon="progress"
      items={[
        { icon: 'flame', title: 'Streaks with grace', text: 'A gentle streak that forgives a missed day.' },
        { icon: 'grid', title: 'Bible coverage map', text: 'Every chapter, coloured read, listened or both.' },
        { icon: 'star', title: 'Milestones', text: 'First book, a whole testament, the whole Bible.' },
      ]}
    />
  );
}
