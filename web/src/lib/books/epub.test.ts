import { strToU8, zipSync } from 'fflate';
import { describe, expect, it } from 'vitest';
import { parseEpubBook } from './epub';
import { parseBlocks } from './markup';
import { scanSectionRefs } from './refs';

function buildMinimalEpub(extraEntries: Record<string, Uint8Array> = {}): Uint8Array {
  const container = `<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>`;

  const opf = `<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="2.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Confessions Sample</dc:title>
    <dc:creator>Augustine</dc:creator>
    <dc:language>en</dc:language>
    <dc:description>A short classic.</dc:description>
  </metadata>
  <manifest>
    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
    <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine toc="ncx">
    <itemref idref="c1"/>
  </spine>
</package>`;

  const ncx = `<?xml version="1.0"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/">
  <navMap>
    <navPoint id="p1" playOrder="1">
      <navLabel><text>Book One</text></navLabel>
      <content src="ch1.xhtml"/>
    </navPoint>
  </navMap>
</ncx>`;

  const ch1 = `<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml">
  <head><title>Ch 1</title><style>p { color: red; }</style></head>
  <body>
    <h1>Book One</h1>
    <p>Our hearts are <em>restless</em> until they rest in <strong>Thee</strong> (see Psalm 23:1).</p>
    <blockquote>Great art Thou, O Lord.</blockquote>
  </body>
</html>`;

  return zipSync({
    'META-INF/container.xml': strToU8(container),
    'OEBPS/content.opf': strToU8(opf),
    'OEBPS/toc.ncx': strToU8(ncx),
    'OEBPS/ch1.xhtml': strToU8(ch1),
    ...extraEntries,
  });
}

describe('books/epub', () => {
  it('extracts metadata, spine chapters, inline styles, and Bible refs', async () => {
    const bytes = buildMinimalEpub();
    const book = await parseEpubBook(bytes, 'confessions.epub');
    expect(book.id).toBe('confessions_sample');
    expect(book.title).toBe('Confessions Sample');
    expect(book.author).toBe('Augustine');
    expect(book.language).toBe('en');
    expect(book.chapters).toHaveLength(1);
    expect(book.chapters[0]?.title).toBe('Book One');

    const blocks = parseBlocks(book.chapters[0]!.text);
    expect(blocks[0]).toEqual({ kind: 'heading', text: 'Book One', spans: [] });
    expect(blocks[1]?.text).toBe('Our hearts are restless until they rest in Thee (see Psalm 23:1).');
    expect(blocks[1]?.spans.map((s) => s.style)).toEqual(['italic', 'bold']);
    expect(blocks[2]?.kind).toBe('poetry');

    const refs = scanSectionRefs(book.id, 0, book.chapters[0]!.text);
    expect(refs).toHaveLength(1);
    expect(refs[0]?.verseStart).toBe(19_023_001);
  });

  it('rejects DRM-encrypted EPUBs', async () => {
    const encXml = `<?xml version="1.0"?>
<encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container" xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
  <enc:EncryptedData>
    <enc:CipherData><enc:CipherReference URI="OEBPS/ch1.xhtml"/></enc:CipherData>
  </enc:EncryptedData>
</encryption>`;
    const bytes = buildMinimalEpub({ 'META-INF/encryption.xml': strToU8(encXml) });
    await expect(parseEpubBook(bytes, 'drm.epub')).rejects.toThrow(/DRM/i);
  });
});
