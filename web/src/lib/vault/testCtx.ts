/** Test fixtures shared by the vault tests (port of Android `TestCtx`). */
import { defaultContext, type ExportContext, type ExportNote } from '../notes/export';

const names: Record<number, string> = { 19: 'Psalms', 43: 'John', 44: 'Acts', 46: '1 Corinthians' };
const verses: Record<number, string> = {
  43011035: 'Jesus wept.',
  43011036: 'So the Jews said, “See how He loved him!”',
  43011037: 'But some of them asked, “Could not the One who opened the eyes of the blind man have kept this man from dying?”',
  43003016: 'For God so loved the world that He gave His one and only Son.',
  43003017: 'For God did not send His Son into the world to condemn the world.',
  43012001: 'Six days before the Passover, Jesus came to Bethany.',
};

export const TestCtx: ExportContext = {
  ...defaultContext((start, end, limit) =>
    Object.entries(verses)
      .map(([k, v]): [number, string] => [Number(k), v])
      .filter(([k]) => k >= start && k <= end)
      .sort((a, b) => a[0] - b[0])
      .slice(0, limit),
  ),
  bookName: (b) => names[b] ?? `Book${b}`,
};

/** 2026-10-12T10:00:00Z */
export const T0 = 1_791_799_200_000;
export const NOTE_ID = '1f0c2a9e-aaaa-bbbb-cccc-1234567890ab';

export function note(o: Partial<ExportNote> = {}): ExportNote {
  return {
    id: NOTE_ID,
    kind: 'verse',
    title: 'Jesus wept',
    body: 'Shortest verse, deepest grief.',
    anchorStart: 43011035,
    anchorEnd: 43011035,
    tags: ['grief', 'john'],
    created: T0,
    updated: T0 + 60_000,
    ...o,
  };
}
