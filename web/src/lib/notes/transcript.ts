/** Pure text helpers for sermon transcription and slide OCR in the note editor (ports of Android `SlideOcr` / transcript drawer). */

/** `> ` before every line, a bare `>` for blank ones (Android `SlideOcr.asMarkdownQuote`). */
export function asMarkdownQuote(text: string): string {
  return text
    .split(/\r?\n/)
    .map((line) => (line.trim() === '' ? '>' : `> ${line}`))
    .join('\n');
}

/** What gets written into the note for a sentence, a whole transcript or OCR text: the text plus a newline (as on Android). */
export function noteSnippet(text: string): string {
  return `${text.trim()}\n`;
}

/** "Insert all" joins the sentences with a space (Android `sentences.joinToString(" ")`). */
export function joinSentences(sentences: readonly string[]): string {
  return sentences.join(' ').trim();
}

/**
 * Tidies raw OCR output: normalises line endings, strips trailing blanks, drops lines that are only stray marks
 * (OCR noise such as `|` or `_` from slide borders) and collapses runs of blank lines.
 */
export function cleanOcrText(raw: string): string {
  const lines = raw
    .replace(/\r\n?/g, '\n')
    .split('\n')
    .map((l) => l.replace(/[ \t]+$/g, '').replace(/^[ \t]{4,}/, '  '))
    .filter((l) => l.trim() === '' || /[\p{L}\p{N}]/u.test(l) || l.trim().length > 2);
  const out: string[] = [];
  for (const l of lines) {
    if (l.trim() === '' && (out.length === 0 || out[out.length - 1] === '')) continue;
    out.push(l.trim() === '' ? '' : l);
  }
  while (out.length && out[out.length - 1] === '') out.pop();
  return out.join('\n');
}

export type SpeechErrorKind = 'permission' | 'no-mic' | 'network' | 'unsupported-language' | 'transient' | 'other';

/** Maps a Web Speech `error` code to a kind: `transient` ones silently restart, the others stop with a message. */
export function classifySpeechError(code: string): SpeechErrorKind {
  switch (code) {
    case 'no-speech':
    case 'aborted':
      return 'transient';
    case 'not-allowed':
    case 'service-not-allowed':
      return 'permission';
    case 'audio-capture':
      return 'no-mic';
    case 'network':
      return 'network';
    case 'language-not-supported':
      return 'unsupported-language';
    default:
      return 'other';
  }
}

export function speechErrorMessage(kind: SpeechErrorKind): string {
  switch (kind) {
    case 'permission':
      return 'Microphone access is blocked. Allow the microphone for this site in your browser settings, then resume.';
    case 'no-mic':
      return 'No microphone was found.';
    case 'network':
      return 'Speech recognition needs an internet connection. Reconnect and resume.';
    case 'unsupported-language':
      return 'Your browser does not support speech recognition in this language.';
    default:
      return 'Speech recognition stopped unexpectedly. Resume to try again.';
  }
}
