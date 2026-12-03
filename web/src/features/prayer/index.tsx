import { ComingSoon } from '../../ui';

/** Prayer: people, groups, requests, answered prayers, reminders. Owned by the prayer feature agent. */
export default function PrayerPage() {
  return (
    <ComingSoon
      title="Prayer"
      subtitle="People, requests and answered prayers"
      icon="prayer"
      items={[
        { icon: 'user', title: 'People and groups', text: 'Keep family, friends and your church close in prayer.' },
        { icon: 'check', title: 'Answered prayers', text: 'Record how God answered, and look back with thanks.' },
        { icon: 'clock', title: 'Gentle reminders', text: 'Pray at the time that suits you.' },
      ]}
    />
  );
}
