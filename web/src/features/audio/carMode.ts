/** Pure helpers for car mode. */

export const CAR_MAX_PX = 96;
export const CAR_MIN_PX = 22;

/** The next font size to try when the text still overflows (Android shrinks by 10% down to a floor). */
export const shrinkFont = (px: number): number => Math.max(CAR_MIN_PX, Math.floor(px * 0.9));

/** Largest size from `CAR_MAX_PX` down at which `fits(px)` holds (Android `FitText`). */
export function fitFont(fits: (px: number) => boolean): number {
  let px = CAR_MAX_PX;
  while (px > CAR_MIN_PX && !fits(px)) px = shrinkFont(px);
  return px;
}

export const HOLD_TO_FLAG_MS = 600;

export type CarLabel = { title: string; body: string };

/** What the screen shows: the reference line and the verse being read. */
export function carText(chapterTitle: string | null, verse: number | null, verseText: string | null): CarLabel {
  if (!chapterTitle) return { title: 'Nothing playing', body: '' };
  return { title: verse ? `${chapterTitle} · ${verse}` : chapterTitle, body: verse && verseText ? verseText : '' };
}
