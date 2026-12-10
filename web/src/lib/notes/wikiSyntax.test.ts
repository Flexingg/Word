/** Port of Android `WikiSyntaxTest` (the live-markdown cases are not ported: the web editor is Write/Preview). */
import { describe, expect, it } from 'vitest';
import * as RefText from './refText';
import * as W from './wikiSyntax';
import { appParser as parser } from './wikiSyntax';

const links = (s: string) => W.links(s, parser);
const tags = (s: string) => W.tags(s).map((t) => t.name);

describe('links', () => {
  it('plain note link', () => {
    const l = links('See [[Grace]] today')[0]!;
    expect(links('See [[Grace]] today')).toHaveLength(1);
    expect(l.page).toBe('Grace');
    expect(l.heading).toBeUndefined();
    expect(l.alias).toBeUndefined();
    expect(l.ref).toBeUndefined();
    expect(l.start).toBe(4);
    expect(l.end).toBe(13);
    expect(W.isVerse(l)).toBe(false);
  });

  it('alias and heading', () => {
    const a = links('[[Grace|amazing]]')[0]!;
    expect([a.page, a.alias, W.linkLabel(a)]).toEqual(['Grace', 'amazing', 'amazing']);
    const h = links('[[Grace#Definition]]')[0]!;
    expect([h.page, h.heading, h.target]).toEqual(['Grace', 'Definition', 'Grace#Definition']);
    const both = links('[[Grace#Definition|what it is]]')[0]!;
    expect([both.page, both.heading, both.alias]).toEqual(['Grace', 'Definition', 'what it is']);
  });

  it('whitespace is trimmed', () => {
    expect(links('[[  Grace  ]]')[0]!.page).toBe('Grace');
  });

  it('verse links in every written form', () => {
    for (const t of ['John 3:16', 'Romans 8:28-30', 'John 11#35', 'John 3', 'Jn 3:16', 'Psalm 23', 'John 3:16|the gospel in a verse']) {
      const ls = links(`[[${t}]]`);
      expect(ls, t).toHaveLength(1);
      expect(W.isVerse(ls[0]!), `${t} should be a verse link`).toBe(true);
    }
    const r = links('[[Romans 8:28-30]]')[0]!.ref!;
    expect([r.book, r.chapter, r.verseStart, r.verseEnd]).toEqual([45, 8, 28, 30]);
    expect(links('[[John 11#35]]')[0]!.ref!.verseStart).toBe(35);
  });

  it('what RefText writes is a verse link', () => {
    const found = links(RefText.wikilink(43011035, 43011037));
    expect(found).toHaveLength(2);
    expect(found.every(W.isVerse)).toBe(true);
    expect(found[0]!.ref!.verseStart).toBe(35);
    expect(found[1]!.ref!.verseStart).toBe(37);
    expect(W.isVerse(links(RefText.single(43011000))[0]!)).toBe(true);
  });

  it('a value that merely starts like a book is a topic', () => {
    expect(W.isVerse(links('[[John]]')[0]!)).toBe(false); // no chapter: not a verse
    expect(W.isVerse(links('[[Grace 3]]')[0]!)).toBe(false);
    expect(W.isVerse(links('[[John 3:16 commentary]]')[0]!)).toBe(false);
    expect(W.isVerse(links('[[Week 12]]')[0]!)).toBe(false);
  });

  it('without a parser everything is a note link', () => {
    expect(W.isVerse(W.links('[[John 3:16]]', null)[0]!)).toBe(false);
  });

  it('links inside code are ignored', () => {
    expect(links('use `[[Not a link]]` here')).toEqual([]);
    expect(links('```\n[[Not a link]]\n```')).toEqual([]);
    expect(links('`code` and [[Real]]')[0]!.page).toBe('Real');
  });

  it('links in headings and lists count', () => {
    expect(links('## About [[Topic]]')[0]!.page).toBe('Topic');
    expect(links('- [ ] do [[Topic]]')[0]!.page).toBe('Topic');
  });

  it('self heading link is not a page', () => {
    expect(links('[[#Intro]]')).toEqual([]);
  });

  it('offsets are absolute across lines', () => {
    const text = 'one\ntwo [[B]]\n```\n[[x]]\n```\n[[C]]';
    const ls = links(text);
    expect(ls.map((l) => l.page)).toEqual(['B', 'C']);
    for (const l of ls) expect(text.slice(l.start, l.end)).toBe(`[[${l.page}]]`);
  });

  it('book targets', () => {
    const l = links('[[book:b1/2:3-5|chapter]]')[0]!;
    expect(l.bookRef).toEqual({ bookId: 'b1', section: 2, start: 3, end: 5 });
    expect(W.formatBookTarget('b1', 2, 3, 5)).toBe('book:b1/2:3-5');
    expect(W.formatBookTarget('b1', 0)).toBe('book:b1/0');
    expect(W.parseBookTarget('book:x/01')).toBeUndefined();
  });
});

describe('tags', () => {
  it('simple and nested', () => {
    expect(tags('Thinking about #grace today')).toEqual(['grace']);
    expect(tags('#theme/grace at start')).toEqual(['theme/grace']);
    expect(tags('#a #b_c #d-e')).toEqual(['a', 'b_c', 'd-e']);
  });

  it('offsets cover the hash', () => {
    const t = W.tags('x #grace.')[0]!;
    expect('x #grace.'.slice(t.start, t.end)).toBe('#grace');
  });

  it('trailing punctuation is not part of the tag', () => {
    expect(tags('#grace, then #faith.')).toEqual(['grace', 'faith']);
    expect(tags('(#grace)')).toEqual(['grace']);
    expect(tags('#grace-')).toEqual(['grace']);
  });

  it('headings are not tags', () => {
    expect(tags('# Title')).toEqual([]);
    expect(tags('## Title with #word')).toEqual([]);
    expect(tags('###### Deep')).toEqual([]);
  });

  it('hash without space at line start is a tag', () => {
    expect(tags('#grace')).toEqual(['grace']);
  });

  it('not inside code', () => {
    expect(tags('run `echo #nope` now')).toEqual([]);
    expect(tags('```\n#nope\n```')).toEqual([]);
    expect(tags('`x` #yes')).toEqual(['yes']);
  });

  it('not inside urls or words', () => {
    expect(tags('see https://example.com/page#section ok')).toEqual([]);
    expect(tags('[link](https://example.com/#frag)')).toEqual([]);
    expect(tags('www.example.com/#frag')).toEqual([]);
    expect(tags('a#b')).toEqual([]);
    expect(tags('John 3#16')).toEqual([]);
    expect(tags('&#39;')).toEqual([]);
  });

  it('not inside wikilinks', () => {
    expect(tags('[[Note#Heading]]')).toEqual([]);
    expect(tags('[[Note#Heading]] #t')).toEqual(['t']);
  });

  it('numbers alone are not tags', () => {
    expect(tags('issue #123 and #2024')).toEqual([]);
    expect(tags('#1st')).toEqual(['1st']);
  });

  it('degenerate nested tags are rejected', () => {
    for (const t of ['#/a', '#a//b', '# ', '#']) expect(tags(t), t).toEqual([]);
  });

  it('unicode tags', () => {
    expect(tags('#gracia #éthique')).toEqual(['gracia', 'éthique']);
  });

  it('tagNames deduplicate case-insensitively', () => {
    expect(W.tagNames('#Grace #grace #GRACE')).toEqual(['Grace']);
  });

  it('tag ranges in a rendered run', () => {
    expect(W.tagRanges('pray #grace now').map((t) => t.name)).toEqual(['grace']);
    expect(W.tagRanges('see https://a.b/#c')).toEqual([]);
  });
});

describe('editor helpers', () => {
  it('open link', () => {
    const text = 'see [[Gra';
    const o = W.openLinkAt(text, text.length)!;
    expect([o.start, o.query, o.end]).toEqual([4, 'Gra', text.length]);
    expect(W.openLinkAt('[[', 2)!.query).toBe('');
  });

  it('open link swallows closing brackets', () => {
    const text = 'a [[Gra]] b';
    const o = W.openLinkAt(text, 7)!;
    expect(o.query).toBe('Gra');
    expect(o.end).toBe(9);
    const r = W.replace(text, o.start, o.end, '[[Grace]]');
    expect(r.text).toBe('a [[Grace]] b');
    expect(r.end).toBe(11);
  });

  it('open link not when closed, aliased or on another line', () => {
    expect(W.openLinkAt('[[Done]] after', 14)).toBeUndefined();
    expect(W.openLinkAt('[[Grace|al', 10)).toBeUndefined();
    expect(W.openLinkAt('[[Grace\nnext', 12)).toBeUndefined();
    expect(W.openLinkAt('no brackets', 5)).toBeUndefined();
  });

  it('open tag', () => {
    const text = 'word #gr';
    const o = W.openTagAt(text, text.length)!;
    expect([o.start, o.query]).toEqual([5, 'gr']);
    expect(W.openTagAt('word #', 6)!.query).toBe('');
    expect(W.openTagAt('#a', 2)!.query).toBe('a');
  });

  it('open tag not in headings, code, urls or words', () => {
    expect(W.openTagAt('# ', 2)).toBeUndefined();
    expect(W.openTagAt('#', 1)).toBeUndefined();
    expect(W.openTagAt('## Head #ta', 11)).toBeUndefined();
    expect(W.openTagAt('`code #ta', 9)).toBeUndefined();
    expect(W.openTagAt('a#b', 3)).toBeUndefined();
    expect(W.openTagAt('[[Note#Hea', 10)).toBeUndefined();
    expect(W.openTagAt('#done and', 9)).toBeUndefined();
  });
});

describe('snippets, rewriting, plain mentions', () => {
  it('snippet strips brackets and markers', () => {
    const text = 'intro\n- met with [[Grace|her]] at church\nend';
    const l = links(text)[0]!;
    expect(W.snippet(text, l.start, l.end)).toBe('met with her at church');
  });

  it('snippet is cut around long lines', () => {
    const text = `${'a'.repeat(200)} [[Grace]] ${'b'.repeat(200)}`;
    const l = links(text)[0]!;
    const s = W.snippet(text, l.start, l.end);
    expect(s.startsWith('…') && s.endsWith('…') && s.includes('Grace') && !s.includes('[')).toBe(true);
    expect(s.length).toBeLessThan(200);
  });

  it('rename keeps aliases and headings', () => {
    const text = '[[Old]] and [[old|shown]] and [[Old#Part]] and [[Other]] and [[Old#Part|x]] and `[[Old]]`';
    const r = W.renameLinks(text, 'Old', 'New Title', parser);
    expect(r.count).toBe(4);
    expect(r.text).toBe('[[New Title]] and [[New Title|shown]] and [[New Title#Part]] and [[Other]] and [[New Title#Part|x]] and `[[Old]]`');
  });

  it('rename leaves verse links and no matches alone', () => {
    expect(W.renameLinks('[[John 3:16]]', 'John 3:16', 'x', parser).count).toBe(0);
    const none = W.renameLinks('[[Other]]', 'Old', 'New', parser);
    expect([none.count, none.text]).toEqual([0, '[[Other]]']);
  });

  it('plain mention is whole word, case-insensitive', () => {
    const text = 'We talked about grace yesterday.';
    const m = W.findPlainMention(text, 'Grace', parser)!;
    expect(text.slice(m.start, m.end)).toBe('grace');
    expect(W.linkMention(text, m, 'Grace')).toBe('We talked about [[Grace|grace]] yesterday.');
  });

  it('exact-case mention links without alias', () => {
    const text = 'About Grace.';
    const m = W.findPlainMention(text, 'Grace')!;
    expect(W.linkMention(text, m, 'Grace')).toBe('About [[Grace]].');
  });

  it('plain mention ignores word parts, links, code, urls and tags', () => {
    for (const t of ['graceful', 'disgrace', '[[Grace]]', '`Grace`', 'https://x.com/Grace', '#Grace', '[x](http://a/Grace)', '[[Grace|Grace]]']) {
      expect(W.findPlainMention(t, 'Grace'), `${t} should not count`).toBeUndefined();
    }
    expect(W.findPlainMention('```\nGrace\n```', 'Grace')).toBeUndefined();
    expect(W.findPlainMention('an of it', 'of')).toBeUndefined();
    expect(W.findPlainMention('[[Other]] and Grace', 'Grace')).toBeDefined();
  });
});

describe('headings (web addition)', () => {
  it('lists headings outside code and slugs them like the renderer', () => {
    expect(W.headingsOf('# One\ntext\n```\n# no\n```\n## Two words ##')).toEqual(['One', 'Two words']);
    expect(W.headingSlug('Two  Words!')).toBe('two-words');
  });
});
