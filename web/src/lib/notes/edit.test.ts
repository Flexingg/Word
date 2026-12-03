import { describe, expect, it } from 'vitest';
import { bold, bullet, checklist, heading, italic, link, numbered, quote, type EditState } from './edit';

const s = (text: string, start = 0, end = start): EditState => ({ text, start, end });

describe('edit', () => {
  it('wraps and unwraps bold / italic', () => {
    const a = bold(s('hello world', 6, 11));
    expect(a).toEqual({ text: 'hello **world**', start: 8, end: 13 });
    expect(bold(a)).toEqual({ text: 'hello world', start: 6, end: 11 });
    expect(italic(s('x', 1))).toEqual({ text: 'x**', start: 2, end: 2 });
    expect(italic(s('', 0))).toEqual({ text: '**', start: 1, end: 1 });
  });

  it('cycles headings', () => {
    const h1 = heading(s('Title', 0));
    expect(h1.text).toBe('## Title');
    expect(heading(h1).text).toBe('### Title');
    expect(heading(heading(h1)).text).toBe('Title');
  });

  it('toggles list prefixes over several lines', () => {
    expect(bullet(s('a\nb', 0, 3)).text).toBe('- a\n- b');
    expect(bullet(s('- a\n- b', 0, 7)).text).toBe('a\nb');
    expect(checklist(s('a', 0)).text).toBe('- [ ] a');
    expect(checklist(s('- a', 0)).text).toBe('- [ ] a');
    expect(numbered(s('a\nb', 0, 3)).text).toBe('1. a\n2. b');
    expect(quote(s('a', 0)).text).toBe('> a');
    expect(quote(s('> a', 0)).text).toBe('a');
  });

  it('inserts a link with the url selected', () => {
    const r = link(s('see this', 4, 8));
    expect(r.text).toBe('see [this](url)');
    expect(r.text.slice(r.start, r.end)).toBe('url');
  });
});
