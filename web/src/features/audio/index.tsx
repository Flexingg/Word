import { ComingSoon } from '../../ui';

/** Listen: chapter browser, full player, queue, sleep timer. Owned by the audio feature agent. */
export default function AudioPage() {
  return (
    <ComingSoon
      title="Listen"
      subtitle="Hear the Bible read aloud"
      icon="listen"
      items={[
        { icon: 'play', title: 'Follow along', text: 'Verses highlight as they are read; tap a verse to jump to it.' },
        { icon: 'list', title: 'Queue', text: 'Play through a book or a plan day.' },
        { icon: 'clock', title: 'Sleep timer', text: 'Drift off to the Word.' },
      ]}
    />
  );
}
