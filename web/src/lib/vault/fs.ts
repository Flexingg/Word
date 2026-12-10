/** Minimal file operations the sync needs (Android `VaultFs`). Paths are relative to the `Word/` folder inside the vault. */
import { isIgnoredDir, isNoteFile, MAX_FILE_BYTES } from './ignore';

/** A file found by `listNotes`; `path` is relative to the `Word/` folder. */
export interface VaultEntry {
  path: string;
  size: number;
  modified: number;
}

export interface VaultFs {
  exists(path: string): Promise<boolean>;
  /** First `maxBytes` of a file as text, or null if it does not exist. */
  readHead(path: string, maxBytes?: number): Promise<string | null>;
  /** Whole file as UTF-8 text, or null if it does not exist or is over `MAX_FILE_BYTES`. */
  readText(path: string): Promise<string | null>;
  /** Size and modification time of a file, or null if it does not exist. */
  stat(path: string): Promise<VaultEntry | null>;
  /**
   * Every note candidate under `dir` (recursive): `.md` files that are not temp or conflict files, not over
   * `MAX_FILE_BYTES`, outside dot folders. Empty if `dir` does not exist.
   */
  listNotes(dir: string): Promise<VaultEntry[]>;
  /** Creates parent folders and writes the file (atomically where the platform allows). */
  write(path: string, content: string): Promise<void>;
  move(from: string, to: string): Promise<void>;
  /** Returns false if the file did not exist. */
  delete(path: string): Promise<boolean>;
}

/** The name of the folder Word writes into, inside the folder the user picked (Android `NoteExporter.ROOT`). */
export const ROOT_NAME = 'Word';

const dirOf = (path: string) => (path.includes('/') ? path.slice(0, path.lastIndexOf('/')) : '');
const nameOf = (path: string) => path.slice(path.lastIndexOf('/') + 1);

/** `VaultFs` over a File System Access directory handle (a picked folder, or an OPFS directory in tests). */
export class HandleVaultFs implements VaultFs {
  /** Directory handles by full path below the picked folder (`Word/Notes/2026`); create one instance per sync run. */
  private readonly dirCache = new Map<string, FileSystemDirectoryHandle>();

  constructor(
    private readonly tree: FileSystemDirectoryHandle,
    private readonly rootName: string = ROOT_NAME,
  ) {}

  private async dir(path: string, create: boolean): Promise<FileSystemDirectoryHandle | null> {
    let cur: FileSystemDirectoryHandle = this.tree;
    let acc = '';
    for (const part of [this.rootName, ...(path ? path.split('/') : [])]) {
      acc = acc ? `${acc}/${part}` : part;
      const cached = this.dirCache.get(acc);
      if (cached) {
        cur = cached;
        continue;
      }
      try {
        cur = await cur.getDirectoryHandle(part, { create });
      } catch (e) {
        const name = (e as DOMException).name;
        if (name === 'NotFoundError') return null;
        if (name === 'TypeMismatchError') throw new Error(`'${part}' exists but is not a folder`);
        throw e;
      }
      this.dirCache.set(acc, cur);
    }
    return cur;
  }

  private async file(path: string): Promise<File | null> {
    const parent = await this.dir(dirOf(path), false);
    if (!parent) return null;
    try {
      return await (await parent.getFileHandle(nameOf(path))).getFile();
    } catch (e) {
      const name = (e as DOMException).name;
      if (name === 'NotFoundError' || name === 'TypeMismatchError') return null;
      throw e;
    }
  }

  async exists(path: string): Promise<boolean> {
    return (await this.file(path)) !== null;
  }

  async readHead(path: string, maxBytes = 512): Promise<string | null> {
    const f = await this.file(path);
    return f ? await f.slice(0, maxBytes).text() : null;
  }

  async readText(path: string): Promise<string | null> {
    const f = await this.file(path);
    if (!f || f.size > MAX_FILE_BYTES) return null;
    return await f.text();
  }

  async stat(path: string): Promise<VaultEntry | null> {
    const f = await this.file(path);
    return f ? { path, size: f.size, modified: f.lastModified } : null;
  }

  async listNotes(dir: string): Promise<VaultEntry[]> {
    const root = await this.dir(dir, false);
    if (!root) return [];
    const out: VaultEntry[] = [];
    const walk = async (h: FileSystemDirectoryHandle, path: string): Promise<void> => {
      for await (const [name, entry] of (h as unknown as { entries(): AsyncIterable<[string, FileSystemHandle]> }).entries()) {
        const childPath = `${path}/${name}`;
        if (entry.kind === 'directory') {
          if (!isIgnoredDir(name)) await walk(entry as FileSystemDirectoryHandle, childPath);
        } else if (isNoteFile(name)) {
          const f = await (entry as FileSystemFileHandle).getFile();
          if (f.size <= MAX_FILE_BYTES) out.push({ path: childPath, size: f.size, modified: f.lastModified });
        }
      }
    };
    await walk(root, dir);
    return out;
  }

  async write(path: string, content: string): Promise<void> {
    const parent = (await this.dir(dirOf(path), true))!;
    const fh = await parent.getFileHandle(nameOf(path), { create: true });
    // createWritable writes to a swap file and replaces the target on close(), so a crash never leaves half a note.
    const w = await fh.createWritable();
    try {
      await w.write(content);
    } catch (e) {
      await w.abort().catch(() => undefined);
      throw e;
    }
    await w.close();
  }

  async move(from: string, to: string): Promise<void> {
    const text = await this.readBytesText(from);
    if (text === null) throw new Error(`'${from}' is missing`);
    await this.write(to, text);
    await this.delete(from);
  }

  private async readBytesText(path: string): Promise<string | null> {
    const f = await this.file(path);
    return f ? await f.text() : null;
  }

  async delete(path: string): Promise<boolean> {
    const parent = await this.dir(dirOf(path), false);
    if (!parent) return false;
    try {
      await parent.removeEntry(nameOf(path));
      return true;
    } catch (e) {
      if ((e as DOMException).name === 'NotFoundError') return false;
      throw e;
    }
  }
}

/** In-memory `VaultFs` (unit tests, and the fake folder of the zip / folder import). Modification times tick on every write. */
export class MemoryVaultFs implements VaultFs {
  readonly files = new Map<string, { content: string; modified: number }>();
  private clock = 1_000;

  constructor(initial: Record<string, string> = {}) {
    for (const [p, c] of Object.entries(initial)) this.files.set(p, { content: c, modified: this.clock++ });
  }

  /** Test helper: change a file the way an editor would (new modification time). */
  put(path: string, content: string): void {
    this.files.set(path, { content, modified: this.clock++ });
  }

  text(path: string): string | undefined {
    return this.files.get(path)?.content;
  }

  private size = (s: string) => new TextEncoder().encode(s).length;

  async exists(path: string) {
    return this.files.has(path);
  }
  async readHead(path: string, maxBytes = 512) {
    const f = this.files.get(path);
    return f ? new TextDecoder().decode(new TextEncoder().encode(f.content).slice(0, maxBytes)) : null;
  }
  async readText(path: string) {
    const f = this.files.get(path);
    return !f || this.size(f.content) > MAX_FILE_BYTES ? null : f.content;
  }
  async stat(path: string) {
    const f = this.files.get(path);
    return f ? { path, size: this.size(f.content), modified: f.modified } : null;
  }
  async listNotes(dir: string) {
    const out: VaultEntry[] = [];
    for (const [path, f] of this.files) {
      if (!path.startsWith(`${dir}/`)) continue;
      const parts = path.split('/');
      if (parts.slice(0, -1).some(isIgnoredDir) || !isNoteFile(parts[parts.length - 1]!)) continue;
      const size = this.size(f.content);
      if (size <= MAX_FILE_BYTES) out.push({ path, size, modified: f.modified });
    }
    return out;
  }
  async write(path: string, content: string) {
    this.put(path, content);
  }
  async move(from: string, to: string) {
    const f = this.files.get(from);
    if (!f) throw new Error(`'${from}' is missing`);
    this.files.delete(from);
    this.put(to, f.content);
  }
  async delete(path: string) {
    return this.files.delete(path);
  }
}
