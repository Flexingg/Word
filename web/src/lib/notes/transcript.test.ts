import { describe, expect, it } from 'vitest';
import { asMarkdownQuote, classifySpeechError, cleanOcrText, joinSentences, noteSnippet, speechErrorMessage } from './transcript';

describe('transcript text helpers', () => {
  it('quotes every line, bare > for blanks (Android parity)', () => {
    expect(asMarkdownQuote('Grace alone\n\nFaith alone')).toBe('> Grace alone\n>\n> Faith alone');
    expect(asMarkdownQuote('one')).toBe('> one');
    expect(asMarkdownQuote('a\r\nb')).toBe('> a\n> b');
  });
  it('snippets end with a newline, joins use a space', () => {
    expect(noteSnippet('  Hello  ')).toBe('Hello\n');
    expect(joinSentences(['a', 'b'])).toBe('a b');
    expect(joinSentences([])).toBe('');
  });
  it('cleans OCR output', () => {
    expect(cleanOcrText('\n\nTitle  \r\n|\n\n\n\nPoint one\n_\n  \n')).toBe('Title\n\nPoint one');
    expect(cleanOcrText('')).toBe('');
    expect(cleanOcrText('2 Tim 3:16')).toBe('2 Tim 3:16');
    expect(cleanOcrText('--- ---')).toBe('--- ---');
  });
  it('classifies speech errors', () => {
    expect(classifySpeechError('no-speech')).toBe('transient');
    expect(classifySpeechError('not-allowed')).toBe('permission');
    expect(classifySpeechError('audio-capture')).toBe('no-mic');
    expect(classifySpeechError('network')).toBe('network');
    expect(classifySpeechError('weird')).toBe('other');
    expect(speechErrorMessage('permission')).toMatch(/Microphone access is blocked/);
  });
});
