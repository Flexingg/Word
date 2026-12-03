/** Messages between the search client (main thread) and `search.worker.ts`. */
import type { LexiconHit, Scope, VerseHit } from './types';

export type Request =
  | { op: 'init'; url: string; version: string }
  | { op: 'verses'; q: string; scope: Scope; limit: number; offset: number }
  | { op: 'texts'; ids: number[] }
  | { op: 'lexicon'; q: string; limit: number; code?: string };

export type Result = {
  init: { fromCache: boolean };
  verses: VerseHit[];
  texts: Record<number, string>;
  lexicon: LexiconHit[];
};

export type Envelope =
  | { id: number; ok: true; result: unknown }
  | { id: number; ok: false; error: string }
  | { progress: { phase: 'downloading' | 'loading'; loaded: number; total: number } };
