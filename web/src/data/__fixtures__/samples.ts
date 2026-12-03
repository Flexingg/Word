import type { CollectionMap, CollectionName } from '../schema';

/** One representative, fully populated value per collection. */
export const samples: { [N in CollectionName]: CollectionMap[N] } = {
  notes: { kind: 'plan', title: 'T', bodyMd: '# b', tags: ['a', 'b'], anchorStart: 43003016, anchorEnd: 43003018, day: '2026-12-03', planId: 'bible-in-a-year', planDay: 4 },
  highlights: { verseStart: 43003016, verseEnd: 43003018, color: 'blue' },
  bookmarks: { label: 'favourite' },
  sessions: { start: 1_700_000_000_000, end: 1_700_000_300_000, kind: 'listen', verseStart: 43003001, verseEnd: 43003036, seconds: 300 },
  chapterProgress: { readAt: 1_700_000_000_000, listenedAt: 1_700_000_100_000, readCount: 2, listenCount: 1 },
  plans: { startDate: '2026-01-01', mode: 'subscription', progress: { '1': { completedAt: 5, via: 'read' }, '2': { completedAt: 9, via: 'listen' } }, override: '{"days":[]}' },
  customPlans: { name: 'Gospels', description: 'd', icon: 'menu_book', json: '{}' },
  milestones: { achievedAt: 123, seen: true },
  verseFlags: { positionMs: 4500 },
  prayers: {
    title: 'Peace',
    details: 'for a friend',
    personId: 'p1',
    groupId: 'g1',
    status: 'answered',
    answeredAt: 99,
    answerNote: 'yes',
    prayedCount: 3,
    lastPrayed: 98,
    verses: [{ start: 19023001, end: 19023006 }],
    reminders: [{ minuteOfDay: 450, days: 31, enabled: true }, { minuteOfDay: 600, days: 0, date: '2026-12-25', enabled: false }],
  },
  prayerPeople: { name: 'Sam', note: 'n', groupIds: ['g1', 'g2'] },
  prayerGroups: { name: 'Family', sort: 2 },
};

