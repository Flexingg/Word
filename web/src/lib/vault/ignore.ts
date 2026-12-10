/** Port of Android `VaultIgnore`: which files and folders of the vault the two-way sync never reads. */

/** Notes bigger than this are skipped; a vault folder may hold anything. */
export const MAX_FILE_BYTES = 1_000_000;

const TEMP_SUFFIXES = ['~', '.tmp', '.temp', '.swp', '.swo', '.swx', '.part', '.crdownload'];
const CONFLICT_COPY = / \(conflict \d{4}-\d{2}-\d{2} \d{4}\)\.md$/;

/** `.obsidian`, `.git`, `.stfolder`, `.trash` and every other dot folder. */
export const isIgnoredDir = (name: string): boolean => name.startsWith('.');

/** Name of the conflict copy of `path` written when both sides changed. */
export const conflictPath = (path: string, stamp: string): string => `${path.replace(/\.md$/, '')} (conflict ${stamp}).md`;

/** Whether a file name is something that could be a note: `.md`, not hidden, not a temp, partial or conflict file. */
export function isNoteFile(name: string): boolean {
  const lower = name.toLowerCase();
  if (!lower.endsWith('.md') || name.startsWith('.') || name.startsWith('~$')) return false;
  if (TEMP_SUFFIXES.some((s) => lower.endsWith(s)) || name.includes('.sync-conflict-')) return false;
  return !CONFLICT_COPY.test(name);
}

/** `isNoteFile` for a vault-relative path that must also not sit inside an ignored folder. */
export function isNotePath(path: string): boolean {
  const parts = path.split('/');
  return !parts.slice(0, -1).some(isIgnoredDir) && isNoteFile(parts[parts.length - 1]!);
}
