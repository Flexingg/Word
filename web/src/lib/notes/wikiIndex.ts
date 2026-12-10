/**
 * Everything the wiki knows about a set of notes (port of Android `WikiIndex`), computed in memory from their bodies
 * (nothing is stored): outgoing links, backlinks, topics (link targets that match no note), tags and verse links.
 *
 * A note link resolves by title, case-insensitively and ignoring any `#heading` or `|alias`; when two notes share a title
 * the most recently updated wins. Notes without a title can be linked to by nobody and never become topics.
 */
import type { BibleRef } from '../bible';
import * as W from './wikiSyntax';
import { key, type BookWikiRef, type Link, type PlainMention, type RefParser } from './wikiSyntax';

/** A note as the wiki sees it. `tags` are the stored tags; inline `#tags` are found in `body`. `updated` is epoch ms. */
export interface WikiNote {
  id: string;
  title: string;
  body: string;
  tags: string[];
  updated: number;
}

/** Where a link points. */
export type Target =
  | { k: 'note'; id: string }
  | { k: 'topic'; key: string }
  | { k: 'verse'; ref: BibleRef }
  | { k: 'book'; ref: BookWikiRef };

export interface Outgoing {
  link: Link;
  target: Target;
}

/** A link to a note or topic, found in `noteId` at raw offsets [start, end), with its context `snippet`. */
export interface Mention {
  noteId: string;
  start: number;
  end: number;
  snippet: string;
}

/** A link target that matches no note. `name` keeps the first spelling seen. */
export interface Topic {
  key: string;
  name: string;
  mentions: Mention[];
  noteCount: number;
}

/** A tag with the notes carrying it exactly (nested children are folded in by `notesWithTag`). */
export interface TagInfo {
  key: string;
  name: string;
  noteIds: string[];
  count: number;
}

export interface Suggestion {
  kind: 'note' | 'topic';
  text: string;
}

const cmp = (a: string, b: string) => (a < b ? -1 : a > b ? 1 : 0);
const byRecent = (a: WikiNote, b: WikiNote) => b.updated - a.updated || cmp(a.id, b.id);

/** What to call a note in lists: its title, else the start of its text. */
export function displayTitle(n: WikiNote): string {
  const t = n.title.trim();
  if (t) return t;
  for (const line of n.body.split('\n')) {
    const s = line.trim().replace(/^[# ]+/, '');
    if (s) return s.slice(0, 60);
  }
  return 'Untitled';
}

export class WikiIndex {
  /** All notes, most recently updated first. */
  readonly notes: WikiNote[];
  readonly topics: Topic[];
  readonly tags: TagInfo[];

  private constructor(
    source: WikiNote[],
    private readonly byId: Map<string, WikiNote>,
    private readonly titleToId: Map<string, string>,
    private readonly outgoingMap: Map<string, Outgoing[]>,
    private readonly backlinkMap: Map<string, Mention[]>,
    topics: Topic[],
    tags: TagInfo[],
    private readonly tagsByNote: Map<string, string[]>,
    private readonly verseNotes: Map<number, string[]>,
    private readonly verseRefsByNote: Map<string, BibleRef[]>,
    private readonly linksByNote: Map<string, Link[]>,
    private readonly parser: RefParser | null,
  ) {
    this.notes = [...source].sort(byRecent);
    this.topics = topics;
    this.tags = tags;
  }

  static readonly EMPTY: WikiIndex = WikiIndex.build([], null);

  note(id: string): WikiNote | undefined {
    return this.byId.get(id);
  }

  /** The note a link to `page` opens, or undefined when it is a topic. */
  resolve(page: string): WikiNote | undefined {
    const id = this.titleToId.get(key(page));
    return id === undefined ? undefined : this.byId.get(id);
  }

  outgoing(noteId: string): Outgoing[] {
    return this.outgoingMap.get(noteId) ?? [];
  }

  /** Notes linking to `noteId` (each link is one mention), most recently updated source first. */
  backlinks(noteId: string): Mention[] {
    return this.backlinkMap.get(noteId) ?? [];
  }

  topic(nameOrKey: string): Topic | undefined {
    const k = key(nameOrKey);
    return this.topics.find((t) => t.key === k);
  }

  /** Stored and inline tags of a note, deduplicated case-insensitively. */
  tagsOf(noteId: string): string[] {
    return this.tagsByNote.get(noteId) ?? [];
  }

  /** Notes carrying `tag` or a tag nested below it (`theme` also finds `theme/grace`), most recently updated first. */
  notesWithTag(tag: string): WikiNote[] {
    const k = key(tag).replace(/^#+/, '');
    const ids = new Set<string>();
    for (const t of this.tags) if (t.key === k || t.key.startsWith(`${k}/`)) for (const id of t.noteIds) ids.add(id);
    return this.notes.filter((n) => ids.has(n.id));
  }

  /** Tags nested directly or deeper below `tag`. */
  childTags(tag: string): TagInfo[] {
    const k = key(tag).replace(/^#+/, '');
    return this.tags.filter((t) => t.key.startsWith(`${k}/`));
  }

  /** Notes that link to the verse or chapter at `ref`'s start. */
  notesForVerse(ref: BibleRef): WikiNote[] {
    return (this.verseNotes.get(W.verseKey(ref)) ?? []).flatMap((id) => this.byId.get(id) ?? []);
  }

  /** Notes linking to any verse of `book`. */
  notesForBook(book: number): WikiNote[] {
    const out: WikiNote[] = [];
    for (const [id, refs] of this.verseRefsByNote) {
      const n = this.byId.get(id);
      if (n && refs.some((r) => r.book === book)) out.push(n);
    }
    return out.sort((a, b) => b.updated - a.updated);
  }

  /** The distinct books note `noteId` links verses in. */
  booksOf(noteId: string): number[] {
    return [...new Set((this.verseRefsByNote.get(noteId) ?? []).map((r) => r.book))];
  }

  /** Notes with at least one link to a note or topic (or a backlink), most recently updated first. */
  recentlyLinked(limit = 20): WikiNote[] {
    return this.notes
      .filter((n) => this.outgoing(n.id).some((o) => o.target.k === 'note' || o.target.k === 'topic') || this.backlinks(n.id).length > 0)
      .slice(0, limit);
  }

  /** Note titles and topics matching `query` for `[[` autocomplete: prefix matches first, then substrings. */
  suggest(query: string, limit = 8): Suggestion[] {
    const q = key(query);
    const everything: Suggestion[] = [
      ...this.notes.filter((n) => n.title.trim() !== '').map((n): Suggestion => ({ kind: 'note', text: n.title.trim() })),
      ...this.topics.map((t): Suggestion => ({ kind: 'topic', text: t.name })),
    ];
    if (q === '') return everything.slice(0, limit);
    return everything
      .filter((s) => key(s.text).includes(q))
      .sort((a, b) => (key(a.text).startsWith(q) ? 0 : 1) - (key(b.text).startsWith(q) ? 0 : 1))
      .slice(0, limit);
  }

  /** Tag names matching `query` for `#` autocomplete, most used first. */
  suggestTags(query: string, limit = 8): string[] {
    const q = key(query).replace(/^#+/, '');
    return this.tags
      .filter((t) => q === '' || t.key.includes(q))
      .sort((a, b) => (a.key.startsWith(q) ? 0 : 1) - (b.key.startsWith(q) ? 0 : 1) || b.count - a.count)
      .slice(0, limit)
      .map((t) => t.name);
  }

  /** Notes that mention `noteId`'s title as plain text without linking to it, with the first occurrence. */
  unlinkedMentions(noteId: string): { note: WikiNote; mention: PlainMention }[] {
    const title = this.byId.get(noteId)?.title.trim() ?? '';
    if (title.length < 3) return [];
    const linking = new Set(this.backlinks(noteId).map((m) => m.noteId));
    const out: { note: WikiNote; mention: PlainMention }[] = [];
    for (const n of this.notes) {
      if (n.id === noteId || linking.has(n.id)) continue;
      const mention = W.findPlainMention(n.body, title, this.parser);
      if (mention) out.push({ note: n, mention });
    }
    return out;
  }

  /** Notes (other than `exceptId`) with a note link to `title`, for the "Update N links" rename offer. */
  notesLinkingTo(title: string, exceptId?: string): WikiNote[] {
    const k = key(title);
    if (k === '') return [];
    return this.notes.filter(
      (n) => n.id !== exceptId && (this.linksByNote.get(n.id) ?? []).some((l) => !W.isVerse(l) && !W.isBook(l) && key(l.page) === k),
    );
  }

  static build(source: readonly WikiNote[], parser: RefParser | null): WikiIndex {
    const byId = new Map(source.map((n) => [n.id, n]));
    // The most recently updated note owns a title that several notes share.
    const titleToId = new Map<string, string>();
    for (const n of [...source].sort((a, b) => a.updated - b.updated || cmp(b.id, a.id))) {
      const k = key(n.title);
      if (k) titleToId.set(k, n.id);
    }
    const outgoing = new Map<string, Outgoing[]>();
    const backlinks = new Map<string, Mention[]>();
    const topicMentions = new Map<string, Mention[]>();
    const topicNames = new Map<string, string>();
    const tagNotes = new Map<string, string[]>();
    const tagNames = new Map<string, string>();
    const tagsByNote = new Map<string, string[]>();
    const verseNotes = new Map<number, string[]>();
    const verseRefs = new Map<string, BibleRef[]>();
    const linksByNote = new Map<string, Link[]>();
    const push = <K, V>(m: Map<K, V[]>, k: K, v: V) => {
      const l = m.get(k);
      if (l) l.push(v);
      else m.set(k, [v]);
    };

    for (const n of [...source].sort(byRecent)) {
      const sc = W.scan(n.body, parser);
      linksByNote.set(n.id, sc.links);
      const out: Outgoing[] = [];
      const refs: BibleRef[] = [];
      for (const l of sc.links) {
        if (l.bookRef) {
          out.push({ link: l, target: { k: 'book', ref: l.bookRef } });
          continue;
        }
        if (l.ref) {
          out.push({ link: l, target: { k: 'verse', ref: l.ref } });
          refs.push(l.ref);
          const list = verseNotes.get(W.verseKey(l.ref));
          if (!list) verseNotes.set(W.verseKey(l.ref), [n.id]);
          else if (!list.includes(n.id)) list.push(n.id);
          continue;
        }
        const k = key(l.page);
        const targetId = titleToId.get(k);
        if (targetId === n.id) continue; // a note linking to itself says nothing
        const mention: Mention = { noteId: n.id, start: l.start, end: l.end, snippet: W.snippet(n.body, l.start, l.end) };
        if (targetId !== undefined) {
          out.push({ link: l, target: { k: 'note', id: targetId } });
          push(backlinks, targetId, mention);
        } else {
          out.push({ link: l, target: { k: 'topic', key: k } });
          if (!topicNames.has(k)) topicNames.set(k, l.page.trim());
          push(topicMentions, k, mention);
        }
      }
      outgoing.set(n.id, out);
      verseRefs.set(n.id, refs);
      const names = W.distinctNames([...n.tags.map((t) => t.trim().replace(/^#+/, '')).filter((t) => t !== ''), ...sc.tags.map((t) => t.name)]);
      tagsByNote.set(n.id, names);
      for (const name of names) {
        const k = key(name);
        if (!tagNames.has(k)) tagNames.set(k, name);
        push(tagNotes, k, n.id);
      }
    }
    const topics: Topic[] = [...topicMentions].map(([k, mentions]) => ({
      key: k,
      name: topicNames.get(k)!,
      mentions,
      noteCount: new Set(mentions.map((m) => m.noteId)).size,
    }));
    topics.sort((a, b) => b.noteCount - a.noteCount || cmp(a.key, b.key));
    const tags: TagInfo[] = [...tagNotes].map(([k, noteIds]) => ({ key: k, name: tagNames.get(k)!, noteIds, count: noteIds.length }));
    tags.sort((a, b) => b.count - a.count || cmp(a.key, b.key));
    return new WikiIndex([...source], byId, titleToId, outgoing, backlinks, topics, tags, tagsByNote, verseNotes, verseRefs, linksByNote, parser);
  }
}
