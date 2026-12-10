/// <reference lib="webworker" />
/** Module import/export off the main thread: parsing a 10 MB OSIS Bible or inflating SWORD blocks must not freeze the UI. */
import { exportLibraryZip, importFile, importLibraryZip } from './service';
import type { Reply, Request } from './protocol';

const post = (m: Reply, transfer: Transferable[] = []) => (self as unknown as Worker).postMessage(m, transfer);

self.onmessage = async (e: MessageEvent<{ id: number } & Request>) => {
  const { id } = e.data;
  const progress = (fraction: number) => post({ id, progress: fraction });
  try {
    const req = e.data;
    if (req.op === 'import') post({ id, ok: true, result: await importFile(req.name, new Uint8Array(req.data), progress) });
    else if (req.op === 'importLibrary') post({ id, ok: true, result: await importLibraryZip(new Uint8Array(req.data), progress) });
    else {
      const { bytes, count } = await exportLibraryZip();
      const buffer = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer;
      post({ id, ok: true, result: { data: buffer, count } }, [buffer]);
    }
  } catch (err) {
    post({ id, ok: false, error: err instanceof Error ? err.message : String(err) });
  }
};
