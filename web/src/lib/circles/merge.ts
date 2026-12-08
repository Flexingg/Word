/**
 * Live shared notes: the contract's 3-way merge (docs/circles-schema.md, "Write algorithm").
 * `base` is the body at the last synced rev, `local` the editor text, `remote` the current server body.
 */
import DiffMatchPatch from 'diff-match-patch';

const dmp = new DiffMatchPatch();

/** Applies my edits (base -> local) onto the remote body. Concurrent edits in different places both survive. */
export function merge3(base: string, local: string, remote: string): string {
  if (local === base) return remote;
  if (remote === base || remote === local) return local;
  const patches = dmp.patch_make(base, local);
  const [merged, applied] = dmp.patch_apply(patches, remote);
  // A hunk that cannot be placed would silently drop my words: keep them by appending that text instead of losing it.
  if (applied.every(Boolean)) return merged;
  const lost = (patches as unknown as { diffs: [number, string][] }[]).filter((_, i) => !applied[i]).flatMap((p) => p.diffs.filter(([op]) => op === 1).map(([, t]) => t)).join('');
  return lost ? `${merged}${merged.endsWith('\n') || merged === '' ? '' : '\n'}${lost}` : merged;
}

/** What to write when saving: `{ body, rev }` given the server doc as read inside the transaction. */
export function resolveSave(sync: { baseRev: number; base: string; local: string }, server: { rev: number; body: string }): { body: string; rev: number } {
  const body = server.rev === sync.baseRev ? sync.local : merge3(sync.base, sync.local, server.body);
  return { body, rev: server.rev + 1 };
}

/** Maps a cursor offset in `before` to the matching offset in `after` (through their diff). */
export function mapCursor(before: string, after: string, cursor: number): number {
  if (before === after) return cursor;
  const diffs = dmp.diff_main(before, after);
  dmp.diff_cleanupSemantic(diffs);
  return Math.max(0, Math.min(after.length, dmp.diff_xIndex(diffs, cursor)));
}

export interface EditorState {
  base: string;
  baseRev: number;
  text: string;
  selStart: number;
  selEnd: number;
}

/**
 * A remote snapshot (rev, body) reaches an editor that may hold unsaved typing. Returns the new editor state, or
 * null when the snapshot is not newer. Cursor and selection are carried through the patch.
 */
export function applyRemote(state: EditorState, remote: { rev: number; body: string }): EditorState | null {
  if (remote.rev <= state.baseRev) return null;
  const text = merge3(state.base, state.text, remote.body);
  return {
    base: remote.body,
    baseRev: remote.rev,
    text,
    selStart: mapCursor(state.text, text, state.selStart),
    selEnd: mapCursor(state.text, text, state.selEnd),
  };
}

/** Presence: members whose doc is fresher than 60 s (excluding me) and who are editing. */
export const PRESENCE_TTL_MS = 60_000;
export const PRESENCE_BEAT_MS = 20_000;
export function editingNow(rows: readonly { uid: string; name: string; editing: boolean; atMs: number | null }[], me: string, now = Date.now()): string[] {
  return rows.filter((r) => r.uid !== me && r.editing && (r.atMs == null || now - r.atMs < PRESENCE_TTL_MS)).map((r) => r.name);
}
export function editingLabel(names: readonly string[]): string {
  if (names.length === 0) return '';
  if (names.length === 1) return `${names[0]} is editing`;
  if (names.length === 2) return `${names[0]} and ${names[1]} are editing`;
  return `${names[0]} and ${names.length - 1} others are editing`;
}
