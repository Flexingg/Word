import { ComingSoon } from '../../ui';

/** Plans: browse, subscribe, daily readings, catch-up, custom plans. Owned by the plans feature agent. */
export default function PlansPage() {
  return (
    <ComingSoon
      title="Plans"
      subtitle="Reading plans that fit your life"
      icon="plans"
      items={[
        { icon: 'plans', title: 'Bible in a Year, NT in 90 Days', text: 'Follow a plan one calm day at a time.' },
        { icon: 'refresh', title: 'Catch up gently', text: 'Spread missed days over the rest, or move the end date.' },
        { icon: 'listen', title: 'Read or listen', text: 'A day counts however you spend it in the Word.' },
      ]}
    />
  );
}
