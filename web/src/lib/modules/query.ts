/**
 * "What do my modules say about this verse": the read side of the library (Android `ModuleRepository.commentaryFor`,
 * `commentaryForChapter`, `compare`).
 */
import { installedModules } from './client';
import { covering, textFor } from './store';
import type { ModuleEntry, ModuleInfo } from './types';

/** One installed module's text for a verse. */
export interface ModuleHit {
  module: ModuleInfo;
  entry: ModuleEntry;
}

/** Every installed commentary's entries for `verse`. */
export async function commentaryFor(verse: number): Promise<ModuleHit[]> {
  const out: ModuleHit[] = [];
  for (const m of (await installedModules()).filter((x) => x.type === 'COMMENTARY')) {
    for (const entry of await covering(m, verse)) out.push({ module: m, entry });
  }
  return out;
}

/**
 * Commentary for a whole chapter: each commentary's chapter introduction (when it has one) followed by its
 * entries for the chapter's first verse.
 */
export async function commentaryForChapter(book: number, chapter: number): Promise<ModuleHit[]> {
  const intro = book * 1_000_000 + chapter * 1_000;
  const first = intro + 1;
  const out: ModuleHit[] = [];
  for (const m of (await installedModules()).filter((x) => x.type === 'COMMENTARY')) {
    const seen = new Set<string>();
    for (const entry of [...(await covering(m, intro)), ...(await covering(m, first))]) {
      const key = `${entry.start}:${entry.end}`;
      if (seen.has(key)) continue;
      seen.add(key);
      out.push({ module: m, entry });
    }
  }
  return out;
}

/** `verse` in every installed Bible, in module order. */
export async function compare(verse: number): Promise<{ module: ModuleInfo; text: string }[]> {
  const out: { module: ModuleInfo; text: string }[] = [];
  for (const m of (await installedModules()).filter((x) => x.type === 'BIBLE')) {
    const text = await textFor(m, verse);
    if (text !== undefined) out.push({ module: m, text });
  }
  return out;
}
