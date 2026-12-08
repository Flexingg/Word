/**
 * Markdown import and export of a catechism (docs/catechism.md):
 *
 *   # Title
 *   Optional description paragraph(s).
 *
 *   ## 1. What is the chief end of man?
 *   Answer in Markdown...
 *
 * `#` is the title and each `## <number>. <question>` starts an item whose body is the answer. The number is optional (items
 * are then numbered in order). Re-import into an existing catechism matches items by number.
 */
import type { CatechismItem } from './model';
import { CAT_LIMITS } from './model';

export interface ParsedItem {
  n: number;
  q: string;
  a: string;
}

export interface ParsedCatechism {
  title: string;
  description: string;
  items: ParsedItem[];
  /** Number of items found in the file. */
  found: number;
  /** Things the importer cut or fixed (too many items, a duplicate number...). */
  warnings: string[];
}

const ITEM = /^##\s+(?:(\d{1,5})\s*[.)]\s*)?(.*?)\s*#*\s*$/;
const TITLE = /^#\s+(.*?)\s*#*\s*$/;
const FENCE = /^\s*(```|~~~)/;

/** `\# ` at the start of a line is how the export protects answer lines that would look like a heading. */
const unescape = (line: string) => line.replace(/^\\(#{1,2}\s)/, '$1');
const escapeLine = (line: string) => line.replace(/^(#{1,2}\s)/, '\\$1');

export function parseCatechismMarkdown(text: string): ParsedCatechism {
  const warnings: string[] = [];
  const lines = text.replace(/^﻿/, '').replace(/\r\n?/g, '\n').split('\n');
  let title = '';
  const desc: string[] = [];
  const raw: { n: number | null; q: string; body: string[] }[] = [];
  let current: (typeof raw)[number] | null = null;
  let fence = false;
  let seenTitle = false;
  for (const line of lines) {
    if (FENCE.test(line)) fence = !fence;
    if (!fence && !FENCE.test(line)) {
      const it = ITEM.exec(line);
      if (it) {
        current = { n: it[1] !== undefined ? Number(it[1]) : null, q: it[2]!.trim(), body: [] };
        raw.push(current);
        continue;
      }
      const t = TITLE.exec(line);
      if (t && !current && !seenTitle) {
        title = t[1]!;
        seenTitle = true;
        continue;
      }
    }
    (current ? current.body : desc).push(unescape(line));
  }

  const items: ParsedItem[] = [];
  const taken = new Set<number>();
  let prev = 0;
  for (const r of raw) {
    if (!r.q) {
      warnings.push('Skipped a heading with no question.');
      continue;
    }
    let n = r.n ?? prev + 1;
    if (taken.has(n)) {
      const free = Math.max(prev, ...taken) + 1;
      warnings.push(`Number ${n} appears twice; the second one became ${free}.`);
      n = free;
    }
    taken.add(n);
    prev = n;
    items.push({ n, q: r.q.slice(0, CAT_LIMITS.question), a: r.body.join('\n').trim().slice(0, CAT_LIMITS.answer) });
  }
  if (items.length > CAT_LIMITS.items) {
    warnings.push(`Only the first ${CAT_LIMITS.items} of ${items.length} items were kept.`);
    items.length = CAT_LIMITS.items;
  }
  return { title: title.trim().slice(0, CAT_LIMITS.title), description: desc.join('\n').trim().slice(0, CAT_LIMITS.description), items, found: items.length, warnings };
}

/** The Markdown file for a catechism: items in reading order, `## <n>. <question>`. */
export function exportCatechismMarkdown(c: { title: string; description: string; items: readonly Pick<CatechismItem, 'n' | 'q' | 'a'>[] }): string {
  const out: string[] = [`# ${c.title.replace(/\s+/g, ' ').trim()}`];
  const desc = c.description.trim();
  if (desc) out.push(...desc.split('\n').map(escapeLine));
  for (const i of c.items) {
    out.push('', `## ${i.n}. ${i.q.replace(/\s+/g, ' ').trim()}`);
    const a = i.a.trim();
    if (a) out.push(...a.replace(/\r\n?/g, '\n').split('\n').map(escapeLine));
  }
  return `${out.join('\n')}\n`;
}

export interface MergeResult {
  items: CatechismItem[];
  added: number;
  updated: number;
  unchanged: number;
}

/**
 * Re-import into an existing catechism: items are matched by number. A changed item keeps its id (so its memory card keeps
 * its review history) and gets the new question and answer; an unknown number adds an item; items missing from the file stay.
 */
export function mergeImport(existing: readonly CatechismItem[], parsed: readonly ParsedItem[], newId: () => string): MergeResult {
  const byNumber = new Map(existing.map((i) => [i.n, i]));
  const replaced = new Map<string, CatechismItem>();
  const fresh: CatechismItem[] = [];
  let updated = 0;
  let unchanged = 0;
  for (const p of parsed) {
    const old = byNumber.get(p.n);
    if (!old) {
      fresh.push({ id: newId(), n: p.n, q: p.q, a: p.a });
    } else if (old.q === p.q && old.a === p.a) {
      unchanged++;
    } else {
      replaced.set(old.id, { id: old.id, n: old.n, q: p.q, a: p.a });
      updated++;
    }
  }
  const merged = [...existing.map((i) => replaced.get(i.id) ?? i), ...fresh];
  const items = merged.map((it, idx) => ({ it, idx })).sort((a, b) => a.it.n - b.it.n || a.idx - b.idx).map((x) => x.it);
  return { items: items.slice(0, CAT_LIMITS.items), added: fresh.length, updated, unchanged };
}

/** A safe file name for the export: "Westminster Shorter Catechism" -> "westminster-shorter-catechism.md". */
export function exportFileName(title: string): string {
  const slug = title.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '-').replace(/^-+|-+$/g, '').slice(0, 60);
  return `${slug || 'catechism'}.md`;
}
