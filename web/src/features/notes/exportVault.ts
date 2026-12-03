import { buildVault, defaultContext, MAX_QUOTE_VERSES, type ExportBookmark, type ExportHighlight, type ExportNote } from '../../lib/notes/export';
import { versesInRange } from '../../lib/notes/verses';
import { zipFiles } from '../../lib/notes/zip';
import { decodeVerseId } from '../../lib/bible';
import type { Doc } from '../../data';

/** Builds the Markdown vault (notes, Highlights/{Book}.md, Bookmarks.md) and returns it as a zip. Returns the file count too. */
export async function buildExportZip(
  notes: Doc<'notes'>[],
  highlights: Doc<'highlights'>[],
  bookmarks: Doc<'bookmarks'>[],
): Promise<{ zip: Uint8Array; files: number }> {
  const exportNotes: ExportNote[] = notes.map((n) => ({
    id: n.id,
    kind: n.kind,
    title: n.title,
    body: n.bodyMd,
    ...(n.anchorStart !== undefined ? { anchorStart: n.anchorStart } : {}),
    ...(n.anchorEnd !== undefined ? { anchorEnd: n.anchorEnd } : {}),
    tags: n.tags,
    created: n.created.getTime(),
    updated: n.updated.getTime(),
    ...(n.day ? { day: n.day } : {}),
    ...(n.planId ? { planId: n.planId } : {}),
    ...(n.planDay !== undefined ? { planDay: n.planDay } : {}),
  }));
  const hl: ExportHighlight[] = highlights.map((h) => ({ start: h.verseStart, end: h.verseEnd, colorId: h.color }));
  const bm: ExportBookmark[] = bookmarks.map((b) => ({ verseId: Number(b.id), label: b.label }));

  // The exporter is synchronous, so load every verse range it will ask for first.
  const wanted = new Map<string, [number, number, number]>();
  const want = (start: number, end: number, limit: number) => wanted.set(`${start}-${end}-${limit}`, [start, end, limit]);
  for (const n of exportNotes) if (n.kind !== 'free' && n.anchorStart !== undefined && decodeVerseId(n.anchorStart).verse !== 0) want(n.anchorStart, n.anchorEnd ?? n.anchorStart, MAX_QUOTE_VERSES + 1);
  for (const h of hl) want(h.start, h.end, MAX_QUOTE_VERSES + 1);
  for (const b of bm) want(b.verseId, b.verseId, 1);
  const cache = new Map<string, [number, string][]>();
  const entries = [...wanted];
  for (let i = 0; i < entries.length; i += 8) {
    await Promise.all(
      entries.slice(i, i + 8).map(async ([key, [a, b, l]]) => {
        cache.set(key, await versesInRange(a, b, l));
      }),
    );
  }
  const ctx = defaultContext((start, end, limit) => cache.get(`${start}-${end}-${limit}`) ?? []);
  const files = buildVault(exportNotes, hl, bm, ctx);
  return { zip: zipFiles(files), files: files.size };
}

export function downloadBlob(bytes: Uint8Array, name: string, type = 'application/zip'): void {
  const url = URL.createObjectURL(new Blob([bytes as BlobPart], { type }));
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}
