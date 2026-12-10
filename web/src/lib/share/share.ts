/**
 * "Share to Word" (Web Share Target): turns the title, text and url a browser or app shared into a note, and keeps a shared
 * item across the sign-in screen so a signed-out share is not lost. Pure helpers plus a tiny localStorage stash.
 */
import { BODY_MAX, TITLE_MAX } from '../../data/noteModel';

export interface SharedItem {
  title: string;
  text: string;
  url: string;
}

export interface SharedNote {
  title: string;
  bodyMd: string;
}

const URL_RE = /https?:\/\/[^\s<>"')\]]+/i;
const TITLE_FROM_TEXT = 80;

const clean = (v: string | null | undefined): string => (v ?? '').replace(/\r\n?/g, '\n').trim();

/** The shared fields of a `/share?title=&text=&url=` query. */
export function parseShareParams(search: string | URLSearchParams): SharedItem {
  const p = typeof search === 'string' ? new URLSearchParams(search) : search;
  return { title: clean(p.get('title')), text: clean(p.get('text')), url: clean(p.get('url')) };
}

export const isEmptyShare = (s: SharedItem): boolean => !s.title && !s.text && !s.url;

function hostOf(url: string): string {
  try {
    return new URL(url).hostname.replace(/^www\./, '');
  } catch {
    return '';
  }
}

/**
 * The note for a shared item: the title when there is one, else the first line of the text, else the site name. The body is
 * the text followed by the link (Android apps often put the link inside the text, so it is not added twice). Null when there
 * is nothing to keep.
 */
export function buildSharedNote(item: SharedItem): SharedNote | null {
  if (isEmptyShare(item)) return null;
  let { text, url } = item;
  if (!url) {
    const m = URL_RE.exec(text);
    if (m) url = m[0];
  }
  const textWithoutUrl = url ? text.replace(url, '').trim() : text;
  const firstLine = textWithoutUrl.split('\n').find((l) => l.trim())?.trim() ?? '';
  const shortLine = firstLine.length > TITLE_FROM_TEXT ? `${firstLine.slice(0, TITLE_FROM_TEXT - 1).trimEnd()}…` : firstLine;
  const title = (item.title || shortLine || hostOf(url) || 'Shared note').slice(0, TITLE_MAX);
  const parts: string[] = [];
  if (text) parts.push(text);
  if (url && !text.includes(url)) parts.push(url);
  return { title, bodyMd: parts.join('\n\n').slice(0, BODY_MAX) };
}

// ---- stash across sign-in ------------------------------------------------------------------------------------------

const KEY = 'word.share.pending.v1';
const KEEP_MS = 24 * 3_600_000;

/** Remembers a shared item (used when the share arrives before sign-in). */
export function stashShare(item: SharedItem, now = Date.now()): void {
  if (isEmptyShare(item)) return;
  try {
    localStorage.setItem(KEY, JSON.stringify({ ...item, at: now }));
  } catch {
    /* blocked storage: the share still works when the user is already signed in */
  }
}

export function peekShare(now = Date.now()): SharedItem | null {
  try {
    const raw = localStorage.getItem(KEY);
    if (!raw) return null;
    const v = JSON.parse(raw) as Partial<SharedItem> & { at?: number };
    if (typeof v.at !== 'number' || now - v.at > KEEP_MS) {
      localStorage.removeItem(KEY);
      return null;
    }
    const item = { title: clean(v.title), text: clean(v.text), url: clean(v.url) };
    return isEmptyShare(item) ? null : item;
  } catch {
    return null;
  }
}

export function clearShare(): void {
  try {
    localStorage.removeItem(KEY);
  } catch {
    /* nothing to do */
  }
}

/** On every page load: a `/share` URL with content is stashed, so signing in (even through a redirect) cannot lose it. */
export function stashShareFromLocation(loc: Pick<Location, 'pathname' | 'search'>): void {
  if (loc.pathname !== '/share') return;
  stashShare(parseShareParams(loc.search));
}
