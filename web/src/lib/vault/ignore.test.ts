import { describe, expect, it } from 'vitest';
import { conflictPath, isNotePath } from './ignore';

describe('VaultIgnore (Android VaultIgnoreTest)', () => {
  it('accepts note files', () => {
    expect(isNotePath('Notes/2026/a.md')).toBe(true);
    expect(isNotePath('Notes/Café ☕/Note.MD')).toBe(true);
  });
  it('skips hidden, temp, partial and conflict files and dot folders', () => {
    for (const bad of [
      'Notes/.obsidian/workspace.md', 'Notes/.git/x.md', 'Notes/.stfolder/x.md', 'Notes/.trash/x.md', 'Notes/a.md~', 'Notes/a.md.tmp',
      'Notes/.a.md.swp', 'Notes/.syncthing.a.md.tmp', 'Notes/~$a.md', 'Notes/a.txt', 'Notes/.hidden.md',
      'Notes/a (conflict 2026-12-05 1432).md', 'Notes/a.sync-conflict-20260101-101010-ABC.md',
    ]) expect(isNotePath(bad), bad).toBe(false);
  });
  it('names the conflict copy', () => {
    expect(conflictPath('Notes/2026/a.md', '2026-12-05 1432')).toBe('Notes/2026/a (conflict 2026-12-05 1432).md');
  });
});
