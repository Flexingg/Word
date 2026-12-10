/** Port of Android `WikiIndexTest`. */
import { describe, expect, it } from 'vitest';
import { WikiIndex, type WikiNote } from './wikiIndex';
import { appParser as parser } from './wikiSyntax';

const note = (id: string, title: string, body: string, o: { tags?: string[]; updated?: number } = {}): WikiNote => ({
  id,
  title,
  body,
  tags: o.tags ?? [],
  updated: o.updated ?? 0,
});
const index = (...notes: WikiNote[]) => WikiIndex.build(notes, parser);

const grace = note('g', 'Grace', 'Unmerited favour. See [[Faith]] and [[John 3:16]]. #theme/grace', { updated: 1 });
const faith = note('f', 'Faith', 'Needs [[grace]] and [[Hope]].\n- also [[Hope|hoping]]', { tags: ['virtue'], updated: 2 });
const diary = note('d', '', 'Today I read [[Grace#Definition|grace]]. #virtue #Prayer', { updated: 3 });

describe('WikiIndex', () => {
  it('note links resolve by title case-insensitively', () => {
    const i = index(grace, faith, diary);
    expect(i.resolve('GRACE')!.id).toBe('g');
    expect(i.resolve('  grace ')!.id).toBe('g');
    expect(i.resolve('Hope')).toBeUndefined();
    const out = i.outgoing('f');
    expect(out[0]!.target).toEqual({ k: 'note', id: 'g' });
    expect(out[1]!.target).toEqual({ k: 'topic', key: 'hope' });
  });

  it('backlinks list every source with snippets', () => {
    const i = index(grace, faith, diary);
    const back = i.backlinks('g');
    expect(new Set(back.map((m) => m.noteId))).toEqual(new Set(['f', 'd']));
    expect(back.find((m) => m.noteId === 'f')!.snippet).toBe('Needs grace and Hope.');
    expect(back.find((m) => m.noteId === 'd')!.snippet).toBe('Today I read grace. #virtue #Prayer');
    expect(i.backlinks('f').map((m) => m.noteId)).toEqual(['g']);
  });

  it('heading and alias still resolve', () => {
    expect(index(grace, diary).outgoing('d')[0]!.target).toEqual({ k: 'note', id: 'g' });
  });

  it('unresolved targets become topics with mentions', () => {
    const i = index(grace, faith, diary);
    expect(i.topics).toHaveLength(1);
    const t = i.topics[0]!;
    expect([t.key, t.name, t.mentions.length, t.noteCount]).toEqual(['hope', 'Hope', 2, 1]);
    expect(i.topic('HOPE')).toBe(t);
  });

  it('creating the note turns the topic into a link', () => {
    const i = index(grace, faith, note('h', 'Hope', 'x'));
    expect(i.topics).toEqual([]);
    expect(new Set(i.backlinks('h').map((m) => m.noteId)).size).toBe(1);
  });

  it('topics sort by number of notes then name', () => {
    const i = index(note('1', 'A', '[[zeta]] [[beta]]'), note('2', 'B', '[[zeta]]'), note('3', 'C', '[[alpha]]'));
    expect(i.topics.map((t) => t.key)).toEqual(['zeta', 'alpha', 'beta']);
  });

  it('self links are ignored', () => {
    const i = index(note('a', 'Loop', '[[Loop]] again'));
    expect(i.backlinks('a')).toEqual([]);
    expect(i.outgoing('a')).toEqual([]);
    expect(i.topics).toEqual([]);
  });

  it('duplicate titles resolve to the most recent', () => {
    const i = index(note('old', 'Same', 'a', { updated: 1 }), note('new', 'Same', 'b', { updated: 5 }), note('x', 'X', '[[same]]'));
    expect(i.resolve('same')!.id).toBe('new');
    expect(i.backlinks('new').map((m) => m.noteId)).toEqual(['x']);
    expect(i.backlinks('old')).toEqual([]);
  });

  it('blank titles are never targets', () => {
    const i = index(note('a', '  ', 'x'), note('b', 'B', '[[ ]] [[x]]'));
    expect(i.resolve('')).toBeUndefined();
    expect(i.topics.map((t) => t.key)).toEqual(['x']);
  });

  it('tags merge stored and inline case-insensitively', () => {
    const i = index(grace, faith, diary);
    expect(new Set(i.tags.map((t) => t.name))).toEqual(new Set(['virtue', 'theme/grace', 'Prayer']));
    const virtue = i.tags.find((t) => t.key === 'virtue')!;
    expect(new Set(virtue.noteIds)).toEqual(new Set(['f', 'd']));
    expect(virtue.count).toBe(2);
    expect(i.tagsOf('d')).toEqual(['virtue', 'Prayer']);
    expect(i.tags[0]!.key).toBe('virtue'); // most used first
  });

  it('stored and inline duplicates count once', () => {
    const i = index(note('a', 'A', '#Faith here', { tags: ['faith'] }));
    expect(i.tags).toHaveLength(1);
    expect(i.tags[0]!.count).toBe(1);
    expect(i.tagsOf('a')).toEqual(['faith']);
  });

  it('nested tags are found under their parent', () => {
    const i = index(grace, note('x', 'X', '#theme/hope'), note('y', 'Y', '#themes'));
    expect(new Set(i.notesWithTag('theme').map((n) => n.id))).toEqual(new Set(['g', 'x']));
    expect(i.notesWithTag('#theme/grace').map((n) => n.id)).toEqual(['g']);
    expect(i.notesWithTag('themes').map((n) => n.id)).toEqual(['y']);
    expect(i.childTags('theme').map((t) => t.key).sort()).toEqual(['theme/grace', 'theme/hope']);
  });

  it('verse links are indexed by verse', () => {
    const i = index(grace, note('r', 'Rom', '[[John 3:16]] and [[John 3:17]] and [[Romans 8:28-30]] and [[John 3#16]]'));
    expect(new Set(i.notesForVerse({ book: 43, chapter: 3, verseStart: 16 }).map((n) => n.id))).toEqual(new Set(['g', 'r']));
    expect(i.notesForVerse({ book: 43, chapter: 3, verseStart: 17 }).map((n) => n.id)).toEqual(['r']);
    expect(i.notesForVerse({ book: 45, chapter: 8, verseStart: 28 }).map((n) => n.id)).toEqual(['r']);
    expect(new Set(i.notesForBook(43).map((n) => n.id))).toEqual(new Set(['g', 'r']));
    expect(i.booksOf('r')).toEqual([43, 45]);
    expect(i.notesForVerse({ book: 1, chapter: 1, verseStart: 1 })).toEqual([]);
  });

  it('verse links are neither topics nor backlinks', () => {
    const i = index(grace);
    expect(i.topics.map((t) => t.key)).toEqual(['faith']); // [[John 3:16]] is not among them
    expect(i.backlinks('g')).toEqual([]);
  });

  it('links in code and fences are not indexed', () => {
    const i = index(note('a', 'A', '`[[x]]`\n```\n[[y]] #z\n```'));
    expect(i.topics).toEqual([]);
    expect(i.tags).toEqual([]);
  });

  it('suggestions list titles and topics, prefix first', () => {
    const i = index(grace, faith, diary, note('p', 'Gracious hosts', 'x'));
    const s = i.suggest('gra');
    expect(s.map((x) => x.text)).toEqual(['Grace', 'Gracious hosts']);
    expect(s.every((x) => x.kind === 'note')).toBe(true);
    expect(i.suggest('hop')).toEqual([{ kind: 'topic', text: 'Hope' }]);
    expect(i.suggest('hosts').map((x) => x.text)).toEqual(['Gracious hosts']);
    expect(i.suggest('').length).toBeLessThanOrEqual(8);
    expect(i.suggest('zzz')).toEqual([]);
  });

  it('tag suggestions, most used first', () => {
    const i = index(grace, faith, diary);
    expect(i.suggestTags('')[0]).toBe('virtue');
    expect(i.suggestTags('grace')).toEqual(['theme/grace']);
    expect(i.suggestTags('#pra')).toEqual(['Prayer']);
  });

  it('unlinked mentions find plain titles only', () => {
    const i = index(
      grace,
      note('m', 'Mention', 'We spoke about grace at length.', { updated: 4 }),
      note('l', 'Linked', '[[Grace]] is here and grace again.', { updated: 5 }),
      note('c', 'Code', '`grace` only', { updated: 6 }),
    );
    const found = i.unlinkedMentions('g');
    expect(found.map((f) => f.note.id)).toEqual(['m']);
    const f = found[0]!;
    expect(f.note.body.slice(f.mention.start, f.mention.end)).toBe('grace');
  });

  it('short titles have no unlinked mentions', () => {
    expect(index(note('a', 'Go', 'x'), note('b', 'B', 'go go')).unlinkedMentions('a')).toEqual([]);
  });

  it('notes linking to a title, for rename', () => {
    const i = index(grace, faith, diary);
    expect(new Set(i.notesLinkingTo('grace', 'g').map((n) => n.id))).toEqual(new Set(['f', 'd']));
    expect(i.notesLinkingTo('Hope').map((n) => n.id)).toEqual(['f']);
    expect(i.notesLinkingTo('')).toEqual([]);
  });

  it('recently linked needs note or topic links', () => {
    const i = index(grace, faith, diary, note('v', 'V', '[[John 3:16]]', { updated: 9 }), note('z', 'Z', 'plain', { updated: 10 }));
    expect(i.recentlyLinked().map((n) => n.id)).toEqual(['d', 'f', 'g']);
  });

  it('empty index', () => {
    expect(WikiIndex.EMPTY.notes).toEqual([]);
    expect(WikiIndex.EMPTY.topics).toEqual([]);
    expect(WikiIndex.EMPTY.suggest('a')).toEqual([]);
  });

  it('builds hundreds of notes quickly', () => {
    const notes = Array.from({ length: 600 }, (_, k) =>
      note(`n${k}`, `Note ${k}`, `links [[Note ${(k + 1) % 600}]] [[topic ${k % 40}]] #tag${k % 15} and [[John 3:16]]`, { updated: k }),
    );
    const t = performance.now();
    const i = WikiIndex.build(notes, parser);
    expect(i.topics).toHaveLength(40);
    expect(i.tags).toHaveLength(15);
    expect(performance.now() - t).toBeLessThan(5000);
  });

  it('builds 2,000 notes in well under a second or two', () => {
    const notes = Array.from({ length: 2000 }, (_, k) =>
      note(`n${k}`, `Note ${k}`, `# Heading\nlinks [[Note ${(k * 7 + 1) % 2000}]] [[topic ${k % 80}]] #tag${k % 25}/sub and [[John 3:16]] more words here for body`, { updated: k }),
    );
    const t = performance.now();
    const i = WikiIndex.build(notes, parser);
    expect(i.notes).toHaveLength(2000);
    expect(performance.now() - t).toBeLessThan(4000);
  });
});
