/** The plan catalog: bundled plans (WordWideWeb export + Android extras) and the user's custom plans. */
import { books } from '../bible';
import { getAudioManifest, getPlan, getPlanIndex, type AudioManifest } from '../content';
import { encodePlan, parsePlan } from './json';
import { makePlan, type ChapterRef, type Plan } from './model';
import { averageMsPerVerse, DEFAULT_MS_PER_VERSE, minutesWeight } from './splitter';

export const bookIdOf = (name: string): number | undefined => books.find(name)?.id;
export const bookNameOf = (id: number): string => books.name(id);
export const maxChapterOf = (id: number): number => books.chapterCount(id);

/** Parses plan text the way the app does (book aliases from the shared table). */
export const parsePlanText = (text: string | unknown, custom = false): Plan => parsePlan(text, bookIdOf, maxChapterOf, custom);

/** Display order of the bundled plans (Android `PlanRepository.ORDER`). */
export const PLAN_ORDER = ['bible-in-a-year', 'chronological', 'new-testament-90', 'gospels-30', 'psalms-proverbs-31', 'nt-5x5x5'];

/** Plans Android ships in assets/plans that the web content export does not include yet: bundled lazily with the feature. */
const EXTRA = {
  chronological: () => import('./bundled/chronological.json'),
  'gospels-30': () => import('./bundled/gospels-30.json'),
  'psalms-proverbs-31': () => import('./bundled/psalms-proverbs-31.json'),
  'nt-5x5x5': () => import('./bundled/nt-5x5x5.json'),
} as const;

let bundledPromise: Promise<Plan[]> | null = null;

/** Bundled plans, content export first, then the extras (their ids win, as on Android). Cached; failures are not cached. */
export function loadBundledPlans(): Promise<Plan[]> {
  if (!bundledPromise) {
    bundledPromise = (async () => {
      const out = new Map<string, Plan>();
      try {
        const index = await getPlanIndex();
        const loaded = await Promise.all(index.map((s) => getPlan(s.id).catch(() => null)));
        for (const raw of loaded) {
          if (!raw) continue;
          try {
            const p = parsePlanText(raw);
            out.set(p.id, p);
          } catch {
            /* skip an unreadable plan */
          }
        }
      } catch {
        /* offline without cache: extras still work */
      }
      for (const load of Object.values(EXTRA)) {
        try {
          const mod = await load();
          const p = parsePlanText((mod as { default: unknown }).default);
          out.set(p.id, p);
        } catch {
          /* skip */
        }
      }
      return [...out.values()].sort((a, b) => rank(a.id) - rank(b.id));
    })().catch((e) => {
      bundledPromise = null;
      throw e;
    });
  }
  return bundledPromise;
}
const rank = (id: string): number => {
  const i = PLAN_ORDER.indexOf(id);
  return i < 0 ? 99 : i;
};

/** A custom plan doc's JSON text as a plan (null when it does not parse). Its id is the doc id, as Android keys custom plans. */
export function parseCustomPlan(docId: string, json: string, fallback: { name: string; description: string; icon: string }): Plan | null {
  try {
    const p = parsePlanText(json, true);
    return { ...p, id: p.id || docId };
  } catch {
    return null;
  }
}

export const encodeForStorage = encodePlan;

// ---- weights ------------------------------------------------------------------------------------------------------

export interface Weights {
  verses(c: ChapterRef): number;
  minutes(c: ChapterRef): number;
  durationMs(c: ChapterRef): number | undefined;
}

/** Verse-count and audio-minute weights for the splitter (Android `PlanRepository.weights`). */
export function makeWeights(manifest: Pick<AudioManifest, 'chapters'> | null): Weights {
  const verses = (c: ChapterRef) => books.verseCount(c.book, c.chapter) || 1;
  const duration = (c: ChapterRef): number | undefined => {
    const d = manifest?.chapters[String(c.book * 1000 + c.chapter)]?.d;
    return d && d > 0 ? Math.round(d * 1000) : undefined;
  };
  const samples: [number, number][] = [];
  for (const b of books.books) {
    for (let ch = 1; ch <= b.chapters; ch++) {
      const ms = duration({ book: b.id, chapter: ch });
      if (ms !== undefined) samples.push([verses({ book: b.id, chapter: ch }), ms]);
    }
  }
  const msPerVerse = samples.length ? averageMsPerVerse(samples) : DEFAULT_MS_PER_VERSE;
  return {
    verses,
    durationMs: duration,
    minutes: (c) => minutesWeight(verses(c), duration(c), msPerVerse),
  };
}

let weightsPromise: Promise<Weights> | null = null;
/** Weights using the audio manifest when it can be fetched, verse-based estimates otherwise. */
export function loadWeights(): Promise<Weights> {
  if (!weightsPromise) {
    weightsPromise = getAudioManifest()
      .then((m) => makeWeights(m))
      .catch(() => {
        weightsPromise = null;
        return makeWeights(null);
      });
  }
  return weightsPromise;
}

/** Every chapter of the given books, in Bible order. */
export function chaptersOfBooks(bookIds: Iterable<number>): ChapterRef[] {
  const set = new Set(bookIds);
  return books.books
    .filter((b) => set.has(b.id))
    .sort((a, b) => a.id - b.id)
    .flatMap((b) => Array.from({ length: b.chapters }, (_, i) => ({ book: b.id, chapter: i + 1 })));
}

/** Chapters from `book:chapter` through `book:chapter` inclusive. */
export function chaptersInRange(startBook: number, startChapter: number, endBook: number, endChapter: number): ChapterRef[] {
  const out: ChapterRef[] = [];
  for (const b of books.books) {
    if (b.id < startBook || b.id > endBook) continue;
    const from = b.id === startBook ? startChapter : 1;
    const to = b.id === endBook ? Math.min(endChapter, b.chapters) : b.chapters;
    for (let c = from; c <= to; c++) out.push({ book: b.id, chapter: c });
  }
  return out;
}

/** Short description of a custom plan's content (Android `PlanRepository.describe`). */
export function describeChapterList(chapters: readonly ChapterRef[]): string {
  const ids = [...new Set(chapters.map((c) => c.book))];
  const label = ids.length <= 3 ? ids.map(bookNameOf).join(', ') : `${ids.length} books`;
  return `${label}: ${chapters.length} chapters`;
}

export { makePlan };
