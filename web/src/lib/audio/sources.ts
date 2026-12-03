/** Choosing which audio URL to try first (Opus first, MP3 when the browser cannot play Opus). */

/** MIME type (with codecs) to ask `canPlayType` about, from a URL's extension. */
export function mimeOf(url: string): string {
  const ext = /\.([a-z0-9]+)(?:[?#].*)?$/i.exec(url)?.[1]?.toLowerCase();
  switch (ext) {
    case 'opus':
    case 'ogg':
      return 'audio/ogg; codecs="opus"';
    case 'webm':
      return 'audio/webm; codecs="opus"';
    case 'mp3':
      return 'audio/mpeg';
    case 'm4a':
    case 'aac':
      return 'audio/mp4; codecs="mp4a.40.2"';
    default:
      return '';
  }
}

/**
 * Order the candidate URLs: keeps the manifest's preference but moves formats `canPlayType` rejects to the end (so they
 * still serve as a last resort). `canPlay` returns the raw `canPlayType` answer.
 */
export function orderSources(urls: readonly string[], canPlay: (mime: string) => string): string[] {
  const ok: string[] = [];
  const maybeNot: string[] = [];
  for (const u of urls) {
    const mime = mimeOf(u);
    (mime === '' || canPlay(mime) !== '' ? ok : maybeNot).push(u);
  }
  return [...ok, ...maybeNot];
}
