import { describe, expect, it } from 'vitest';
import { parse, preview, referencesIn, safeUrl, spans, toggleTask } from './markdown';

describe('markdown parse', () => {
  it('parses block types', () => {
    const b = parse('# Title\n\nHello **bold** world\n\n- a\n- [ ] todo\n- [x] done\n1. one\n> quoted\n---\n```\ncode\n```');
    expect(b.map((x) => x.t)).toEqual(['heading', 'p', 'bullet', 'task', 'task', 'num', 'quote', 'rule', 'code']);
    const task = b[3];
    expect(task && task.t === 'task' && task.line).toBe(5);
  });

  it('auto-links typed references, ranges and wikilinks', () => {
    const sp = spans('See John 3:16 and Jn 3:16-18, also [[John 11#3]] and [[Romans 8|the chapter]].');
    const refs = sp.filter((s) => s.t === 'ref');
    expect(refs.map((r) => r.t === 'ref' && r.text)).toEqual(['John 3:16', 'Jn 3:16-18']);
    const wikis = sp.filter((s) => s.t === 'wiki');
    expect(wikis).toHaveLength(2);
    const w0 = wikis[0];
    expect(w0 && w0.t === 'wiki' && w0.ref).toMatchObject({ book: 43, chapter: 11, verseStart: 3 });
    const w1 = wikis[1];
    expect(w1 && w1.t === 'wiki' && w1.label).toBe('the chapter');
  });

  it('keeps bold/italic through references and leaves non-scripture wikilinks unresolved', () => {
    const sp = spans('**John 3:16** and [[Some Page]]');
    expect(sp[0]).toMatchObject({ t: 'ref', bold: true });
    expect(sp.find((s) => s.t === 'wiki')).toMatchObject({ t: 'wiki', target: 'Some Page' });
    expect(sp.find((s) => s.t === 'wiki' && s.ref)).toBeUndefined();
  });

  it('does not produce html: markup is plain text', () => {
    const sp = spans('<img src=x onerror=alert(1)> [x](javascript:alert(1))');
    expect(sp.some((s) => s.t === 'text' && s.text.includes('<img'))).toBe(true);
    expect(safeUrl('javascript:alert(1)')).toBeUndefined();
    expect(safeUrl('data:text/html,x')).toBeUndefined();
    expect(safeUrl('//evil.com')).toBeUndefined();
    expect(safeUrl('https://a.b/c')).toBe('https://a.b/c');
    expect(safeUrl('/read/john/3')).toBe('/read/john/3');
  });

  it('toggles a checklist line', () => {
    expect(toggleTask('a\n- [ ] x\n- [x] y', 1)).toBe('a\n- [x] x\n- [x] y');
    expect(toggleTask('a\n- [ ] x\n- [x] y', 2)).toBe('a\n- [ ] x\n- [ ] y');
    expect(toggleTask('plain', 0)).toBe('plain');
  });

  it('previews prose', () => {
    expect(preview('# Hi\n\n- one\n- [ ] two')).toBe('Hi  • one  ☐ two');
    expect(preview('x'.repeat(300), 10)).toBe('xxxxxxxxxx…');
  });

  it('finds references in a body', () => {
    const refs = referencesIn('See John 3:16 and [[Romans 8#28]].');
    expect(refs.map((r) => `${r.book}:${r.chapter}`).sort()).toEqual(['43:3', '45:8']);
  });
});
