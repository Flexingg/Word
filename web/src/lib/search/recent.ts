/** Recent searches: per device (localStorage), newest first, no duplicates (case-insensitive). */
const KEY = 'word.search.recent';
export const MAX_RECENT = 12;

/** Pure: the list after recording `q`. */
export function recordRecent(list: readonly string[], q: string, max = MAX_RECENT): string[] {
  const t = q.trim().replace(/\s+/g, ' ');
  if (!t) return [...list];
  return [t, ...list.filter((x) => x.toLowerCase() !== t.toLowerCase())].slice(0, max);
}

export function loadRecent(): string[] {
  try {
    const v: unknown = JSON.parse(localStorage.getItem(KEY) ?? '[]');
    return Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string').slice(0, MAX_RECENT) : [];
  } catch {
    return [];
  }
}

export function saveRecent(list: readonly string[]): void {
  try {
    localStorage.setItem(KEY, JSON.stringify(list));
  } catch {
    /* private mode / quota */
  }
}
