import { lazy, Suspense, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Navigate, useLocation, useNavigate, useParams } from 'react-router';
import { useCollection, useSettings, useWriter, type HighlightColorId } from '../../data';
import { books, decodeVerseId, formatReference, formatSelection, formatVerseId, readPath, resolveBookParam, verseId } from '../../lib/bible';
import { getChapter, plainText, prefetchChapters, type ChapterContent } from '../../lib/content';
import { wordCount } from '../../lib/reader/blocks';
import { HighlightIndex, applyHighlight, type HlRange } from '../../lib/reader/highlights';
import { toMarginNote } from '../../lib/reader/margin';
import { shareVerseImage } from '../../lib/reader/verseImage';
import { hideFromMargin, useHiddenMargin } from '../../lib/reader/marginHidden';
import { usePrefs } from '../../lib/reader/prefs';
import { extendTo, noteAnchor, runsOf, shareText, toggleVerse } from '../../lib/reader/selection';
import type { Visible } from '../../lib/reader/tracker';
import { KEEP, MAX_LOADED, nextOf, prevOf, sameChapter, type ChapterKey } from '../../lib/reader/window';
import { closeSheet, openSheet, player, setPosition, savePositionNow, sheetsStore, toast, usePlayer } from '../../lib/stores';
import { Button, EmptyState, Spinner } from '../../ui';
import { BookPicker, PICKER_SHEET_ID } from './BookPicker';
import { ChapterView, EMPTY_MARKS, type ChapterMarks, type MarginProps } from './ChapterView';
import { DISPLAY_SHEET_ID, DisplaySheet } from './DisplaySheet';
import { LEXICON_SHEET_ID, LexiconSheet } from './LexiconSheet';
import { MORE_SHEET_ID, MoreSheet, NOTES_SHEET_ID, NotesSheet } from './NotesSheets';
import { ReaderHeader } from './ReaderHeader';
import { SelectionToolbar } from './SelectionToolbar';
import { useMemorize } from '../memory/hooks';
import CircleReaderBar, { LayerPicker, useReaderLayer } from '../circles/ReaderBar';
import { useReadingTracker } from './useReadingTracker';
import { useWakeLock } from './useWakeLock';
import { XREF_SHEET_ID, XrefSheet } from './XrefSheet';
import { openLibrarySheet } from '../library/ReaderSheets';
import s from './reader.module.css';

const ShareToCircleSheet = lazy(() => import('../circles/ShareToCircle'));
const SHARE_SHEET_ID = 'share-to-circle';

interface Loaded extends ChapterKey {
  data: ChapterContent;
}

const LONG_PRESS_MS = 450;
const USER_SCROLL_PAUSE_MS = 4000;
const keyStr = (c: ChapterKey) => `${c.book}:${c.chapter}`;

/** /read/:book/:chapter route: validates the params and mounts the reader once. */
export default function ReaderScreen() {
  const params = useParams();
  const { search } = useLocation();
  const book = resolveBookParam(params.book);
  const chapter = Number(params.chapter);
  if (!book || !Number.isInteger(chapter) || chapter < 1 || chapter > book.chapters) {
    return <Navigate to={readPath({ book: 1, chapter: 1 })} replace />;
  }
  const v = Number(new URLSearchParams(search).get('v'));
  return <Reader target={{ book: book.id, chapter }} verse={Number.isInteger(v) && v > 0 ? v : undefined} />;
}

function copyText(text: string): Promise<void> {
  if (navigator.clipboard?.writeText) return navigator.clipboard.writeText(text);
  return new Promise((resolve, reject) => {
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.style.position = 'fixed';
    ta.style.opacity = '0';
    document.body.appendChild(ta);
    ta.select();
    try {
      document.execCommand('copy') ? resolve() : reject(new Error('copy failed'));
    } catch (e) {
      reject(e instanceof Error ? e : new Error('copy failed'));
    } finally {
      ta.remove();
    }
  });
}

function Reader({ target, verse }: { target: ChapterKey; verse?: number }) {
  const location = useLocation();
  const navigate = useNavigate();
  const { settings } = useSettings();
  const rs = settings.reader;
  const prefs = usePrefs();
  const paged = prefs.paged;

  const [chapters, setChaptersState] = useState<Loaded[]>([]);
  const [current, setCurrentState] = useState<ChapterKey>(target);
  const [failed, setFailed] = useState(false);
  const [selected, setSelected] = useState<number[]>([]);
  const [flash, setFlash] = useState<number | null>(null);
  const [footnote, setFootnote] = useState<{ marker: string; text: string; x: number; y: number } | null>(null);

  const chaptersRef = useRef<Loaded[]>([]);
  const currentRef = useRef<ChapterKey>(target);
  const selectedRef = useRef<number[]>([]);
  selectedRef.current = selected;
  const anchorVerse = useRef<number | undefined>(undefined);
  const headerRef = useRef<HTMLElement>(null);
  const readingRef = useRef<HTMLDivElement>(null);
  const scrollAnchor = useRef<{ key: string; top: number } | null>(null);
  const pendingScroll = useRef<{ key: string; verse?: number } | null>(null);
  const selfNav = useRef(new Set<string>());
  const extending = useRef(false);
  /** True while a navigation is loading, so scrolling the old content cannot navigate back. */
  const navigating = useRef(false);
  /** Bumped by every navigation; an extension that started under an older value is dropped when it resolves. */
  const navGen = useRef(0);
  const lastUserInput = useRef(0);
  const suppressClick = useRef(false);
  const flashTimer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const metas = useRef(new Map<string, { verseCount: number; wordCount: number }>());

  const commit = useCallback((list: Loaded[]) => {
    chaptersRef.current = list;
    for (const c of list) {
      if (!metas.current.has(keyStr(c))) metas.current.set(keyStr(c), { verseCount: c.data.verses.length, wordCount: wordCount(c.data) });
    }
    setChaptersState(list);
  }, []);
  const setCurrent = useCallback((c: ChapterKey) => {
    currentRef.current = c;
    setCurrentState(c);
  }, []);

  // ---- synced data ----------------------------------------------------------------------------------------------------
  const { docs: hlDocs } = useCollection('highlights');
  const { docs: bmDocs } = useCollection('bookmarks');
  const { docs: noteDocs } = useCollection('notes');
  const hlWriter = useWriter('highlights');
  const bmWriter = useWriter('bookmarks');
  const noteWriter = useWriter('notes');

  const hlRanges = useMemo<HlRange[]>(() => hlDocs.map((d) => ({ id: d.id, verseStart: d.verseStart, verseEnd: d.verseEnd, color: d.color })), [hlDocs]);
  const hlIndex = useMemo(() => new HighlightIndex(hlRanges), [hlRanges]);
  const layerOf = useReaderLayer();
  const bookmarkSet = useMemo(() => new Set(bmDocs.map((d) => Number(d.id))), [bmDocs]);
  const verseNotes = useMemo(
    () => noteDocs.filter((n) => n.kind === 'verse' && n.anchorStart !== undefined).map((n) => ({ id: n.id, start: n.anchorStart!, end: n.anchorEnd ?? n.anchorStart! })),
    [noteDocs],
  );

  // ---- player (follow along) ------------------------------------------------------------------------------------------
  const pChapter = usePlayer((p) => p.chapter);
  const pVerse = usePlayer((p) => p.verse);
  const pPlaying = usePlayer((p) => p.playing);
  const followActive = rs.followAlong && pPlaying && pVerse !== null && pChapter !== null;

  // ---- loading, navigation ----------------------------------------------------------------------------------------------
  useEffect(() => {
    const here = location.pathname + location.search;
    if (selfNav.current.delete(here)) return;
    const t = { book: target.book, chapter: target.chapter };
    navGen.current++;
    if (chaptersRef.current.some((c) => sameChapter(c, t))) {
      pendingScroll.current = { key: keyStr(t), verse };
      setCurrent(t);
      setPosition({ book: t.book, chapter: t.chapter, verse: verse ?? 1 });
      runPendingScroll();
      return;
    }
    let live = true;
    setFailed(false);
    navigating.current = true;
    // Show where we are going right away (header label, prev/next, arrow keys) instead of whatever the old window
    // still happens to have in view while the chapter loads.
    setCurrent(t);
    getChapter(t.book, t.chapter).then(
      (data) => {
        if (!live) return;
        navigating.current = false;
        pendingScroll.current = { key: keyStr(t), verse };
        setSelected([]);
        setCurrent(t);
        commit([{ ...t, data }]);
        setPosition({ book: t.book, chapter: t.chapter, verse: verse ?? 1 });
      },
      () => {
        if (!live) return;
        navigating.current = false;
        setFailed(true);
      },
    );
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [location.key]);

  // Switching between scroll and paged mode keeps the current chapter only.
  useEffect(() => {
    const list = chaptersRef.current;
    if (!list.length) return;
    const here = list.find((c) => sameChapter(c, currentRef.current));
    if (here && (paged ? list.length > 1 : false)) {
      scrollAnchor.current = null;
      pendingScroll.current = { key: keyStr(here) };
      commit([here]);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [paged]);

  const topOffset = () => (headerRef.current ? headerRef.current.getBoundingClientRect().bottom : 100) + 4;

  const scrollToVerse = (el: Element) => {
    const top = el.getBoundingClientRect().top + window.scrollY - topOffset() - 8;
    window.scrollTo({ top: Math.max(0, top) });
  };

  function runPendingScroll(retries = 0) {
    const p = pendingScroll.current;
    const root = readingRef.current;
    if (!p || !root) return;
    const sec = root.querySelector(`[data-chapter="${p.key}"]`);
    if (!sec) {
      // The chapter is in the window but React has not rendered it yet (slow device): try again next frame.
      if (retries < 30) requestAnimationFrame(() => pendingScroll.current === p && runPendingScroll(retries + 1));
      else pendingScroll.current = null;
      return;
    }
    pendingScroll.current = null;
    const [b, c] = p.key.split(':').map(Number) as [number, number];
    const el = p.verse ? sec.querySelector(`[data-vn="${verseId(b, c, p.verse)}"]`) : null;
    const started = Date.now();
    const align = () => {
      if (el) scrollToVerse(el);
      else scrollToVerse(sec);
    };
    align();
    const alignedY = window.scrollY;
    if (el && p.verse) {
      const id = verseId(b, c, p.verse);
      setFlash(id);
      clearTimeout(flashTimer.current);
      flashTimer.current = setTimeout(() => setFlash(null), 1800);
    }
    // Fonts and late layout can shift things a little: re-align once if the user has not scrolled since.
    setTimeout(() => {
      if (lastUserInput.current < started && Math.abs(window.scrollY - alignedY) < 2) align();
    }, 350);
  }

  useLayoutEffect(() => {
    if (pendingScroll.current) {
      scrollAnchor.current = null;
      runPendingScroll();
    } else if (scrollAnchor.current) {
      const a = scrollAnchor.current;
      scrollAnchor.current = null;
      const sec = readingRef.current?.querySelector(`[data-chapter="${a.key}"]`);
      if (sec) {
        const delta = sec.getBoundingClientRect().top - a.top;
        if (Math.abs(delta) > 0.5) window.scrollBy(0, delta);
      }
    }
    if (chapters.length) {
      const last = chapters[chapters.length - 1]!;
      const first = chapters[0]!;
      const ahead = [nextOf(last), prevOf(first)].filter((x): x is ChapterKey => !!x);
      const n2 = nextOf(last) && nextOf(nextOf(last)!);
      prefetchChapters(n2 ? [...ahead, n2] : ahead);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [chapters]);

  // The reader keeps the text in place itself when chapters are added above or trimmed (scrollAnchor below). Turn off the
  // browser's own scroll anchoring while it is mounted, or both corrections apply and the page jumps (Chrome), and so
  // every browser (Safari has no anchoring) behaves the same.
  useLayoutEffect(() => {
    const el = document.documentElement;
    const prev = el.style.overflowAnchor;
    el.style.overflowAnchor = 'none';
    return () => {
      el.style.overflowAnchor = prev;
    };
  }, []);

  // ---- scroll: current chapter, extension, visible verses ---------------------------------------------------------------
  const measure = useCallback((): { current: ChapterKey; visible: Visible[]; firstVerse: number } | null => {
    const root = readingRef.current;
    if (!root) return null;
    const secs = [...root.querySelectorAll<HTMLElement>('[data-chapter]')];
    if (!secs.length) return null;
    const top = topOffset();
    const bottom = window.innerHeight;
    let cur = secs[0]!;
    for (const sec of secs) if (sec.getBoundingClientRect().top <= top + 40) cur = sec;
    const visible: Visible[] = [];
    let firstVerse = 1;
    for (const sec of secs) {
      const r = sec.getBoundingClientRect();
      if (r.bottom < top || r.top > bottom) continue;
      const [b, c] = sec.dataset.chapter!.split(':').map(Number) as [number, number];
      const nums = [...sec.querySelectorAll<HTMLElement>('[data-vn]')];
      let first = 0;
      let last = 0;
      for (let i = 0; i < nums.length; i++) {
        const vTop = nums[i]!.getBoundingClientRect().top;
        const vBottom = i + 1 < nums.length ? nums[i + 1]!.getBoundingClientRect().top : r.bottom;
        if (vBottom > top && vTop < bottom) {
          const v = Number(nums[i]!.dataset.vn) % 1000;
          if (!first) first = v;
          last = v;
        }
      }
      if (first) {
        visible.push({ book: b, chapter: c, firstVerse: first, lastVerse: last });
        if (sec === cur) firstVerse = first;
      }
    }
    const [cb, cc] = cur.dataset.chapter!.split(':').map(Number) as [number, number];
    return { current: { book: cb, chapter: cc }, visible, firstVerse };
  }, []);

  const extend = useCallback(
    async (dir: 'fwd' | 'back') => {
      if (extending.current || navigating.current || pendingScroll.current) return;
      extending.current = true;
      const gen = navGen.current;
      try {
        const list = chaptersRef.current;
        const edge = dir === 'fwd' ? list[list.length - 1] : list[0];
        const n = edge && (dir === 'fwd' ? nextOf(edge) : prevOf(edge));
        if (!n) return;
        const data = await getChapter(n.book, n.chapter);
        const cur = chaptersRef.current;
        if (cur !== list || gen !== navGen.current || navigating.current) return; // the window changed while loading (navigation): drop it
        const added: Loaded = { ...n, data };
        let next = dir === 'fwd' ? [...cur, added] : [added, ...cur];
        if (next.length > MAX_LOADED) {
          const i = next.findIndex((c) => sameChapter(c, currentRef.current));
          if (i >= 0) next = next.slice(Math.max(0, i - KEEP), Math.min(next.length, i + KEEP + 1));
        }
        // Keep what is on screen where it is while chapters appear above or disappear.
        const root = readingRef.current;
        const top = topOffset();
        const sec = root && [...root.querySelectorAll<HTMLElement>('[data-chapter]')].find((e) => e.getBoundingClientRect().bottom > top);
        if (sec?.dataset.chapter) scrollAnchor.current = { key: sec.dataset.chapter, top: sec.getBoundingClientRect().top };
        commit(next);
      } catch {
        /* offline: try again on the next scroll */
      } finally {
        extending.current = false;
        requestAnimationFrame(() => window.dispatchEvent(new Event('scroll')));
      }
    },
    [commit],
  );

  useEffect(() => {
    let raf = 0;
    let lastPos = 0;
    const run = () => {
      raf = 0;
      if (!chaptersRef.current.length || navigating.current || pendingScroll.current) return;
      const m = measure();
      if (!m) return;
      if (!sameChapter(m.current, currentRef.current)) {
        setCurrent(m.current);
        const path = readPath(m.current);
        selfNav.current.add(path);
        navigate(path, { replace: true });
      }
      const now = Date.now();
      if (now - lastPos > 300) {
        lastPos = now;
        setPosition({ book: m.current.book, chapter: m.current.chapter, verse: m.firstVerse });
      }
      if (!prefs.paged) {
        const root = readingRef.current;
        const secs = root ? root.querySelectorAll<HTMLElement>('[data-chapter]') : [];
        const first = secs[0];
        const last = secs[secs.length - 1];
        if (last && last.getBoundingClientRect().bottom < window.innerHeight * 2.5) void extend('fwd');
        if (first && first.getBoundingClientRect().top > -window.innerHeight * 1.5) void extend('back');
      }
    };
    const onScroll = () => {
      if (!raf) raf = requestAnimationFrame(run);
    };
    window.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('resize', onScroll);
    onScroll();
    return () => {
      window.removeEventListener('scroll', onScroll);
      window.removeEventListener('resize', onScroll);
      if (raf) cancelAnimationFrame(raf);
    };
  }, [measure, extend, navigate, prefs.paged, setCurrent, chapters.length]);

  useEffect(() => {
    const mark = () => {
      lastUserInput.current = Date.now();
    };
    const opts = { passive: true, capture: true } as const;
    for (const e of ['wheel', 'touchmove', 'pointerdown', 'keydown'] as const) window.addEventListener(e, mark, opts);
    const flushPos = () => savePositionNow();
    window.addEventListener('pagehide', flushPos);
    return () => {
      for (const e of ['wheel', 'touchmove', 'pointerdown', 'keydown'] as const) window.removeEventListener(e, mark, { capture: true });
      window.removeEventListener('pagehide', flushPos);
      flushPos();
      clearTimeout(flashTimer.current);
    };
  }, []);

  // ---- tracking, wake lock ----------------------------------------------------------------------------------------------
  useReadingTracker({
    getVisible: () => measure()?.visible ?? [],
    meta: (b, c) => metas.current.get(`${b}:${c}`),
  });
  useWakeLock(prefs.keepAwake);

  // ---- follow along: scroll gently to the verse being read --------------------------------------------------------------
  useEffect(() => {
    if (!followActive || pVerse === null || !pChapter) return;
    // Retry instead of giving up: the user may have just scrolled (respect a short pause), or the verse may not be laid
    // out yet while neighbouring chapters load. Otherwise the reader would only catch up at the next verse change.
    let timer: ReturnType<typeof setTimeout> | undefined;
    let tries = 0;
    const attempt = () => {
      if (!sameChapter(pChapter, currentRef.current)) return;
      const idle = Date.now() - lastUserInput.current;
      if (idle < USER_SCROLL_PAUSE_MS) {
        timer = setTimeout(attempt, USER_SCROLL_PAUSE_MS - idle + 50);
        return;
      }
      const el = readingRef.current?.querySelector(`[data-vn="${verseId(pChapter.book, pChapter.chapter, pVerse)}"]`);
      if (!el) {
        if (++tries < 10) timer = setTimeout(attempt, 300);
        return;
      }
      const r = el.getBoundingClientRect();
      const top = topOffset();
      if (r.top > top + 24 && r.top < window.innerHeight * 0.6) return;
      const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches || document.documentElement.dataset.reduceMotion === 'true';
      window.scrollTo({ top: window.scrollY + r.top - window.innerHeight * 0.3, behavior: reduce ? 'auto' : 'smooth' });
    };
    attempt();
    return () => clearTimeout(timer);
  }, [followActive, pVerse, pChapter]);

  // ---- chapter navigation -----------------------------------------------------------------------------------------------
  const prev = prevOf(current);
  const next = nextOf(current);
  const goPrev = prev ? () => navigate(readPath(prev)) : undefined;
  const goNext = next ? () => navigate(readPath(next)) : undefined;
  const nav = useRef({ goPrev, goNext });
  nav.current = { goPrev, goNext };

  const clearSelection = useCallback(() => {
    setSelected([]);
    anchorVerse.current = undefined;
  }, []);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.defaultPrevented || e.metaKey || e.ctrlKey || e.altKey) return;
      const t = e.target as HTMLElement | null;
      if (t && (t.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName))) return;
      if (e.key === 'Escape') {
        if (selectedRef.current.length) clearSelection();
        setFootnote(null);
        return;
      }
      if ((e.key === 'ArrowLeft' || e.key === 'ArrowRight') && sheetsStore.get().sheets.length === 0) {
        const fn = e.key === 'ArrowLeft' ? nav.current.goPrev : nav.current.goNext;
        if (fn) {
          e.preventDefault();
          fn();
        }
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [clearSelection]);

  // Swipe between chapters in paged mode.
  const swipe = useRef<{ x: number; y: number } | null>(null);
  const onTouchStart = (e: React.TouchEvent) => {
    const t = e.touches[0];
    swipe.current = prefs.paged && t && e.touches.length === 1 ? { x: t.clientX, y: t.clientY } : null;
  };
  const onTouchEnd = (e: React.TouchEvent) => {
    const st = swipe.current;
    const t = e.changedTouches[0];
    swipe.current = null;
    if (!st || !t) return;
    const dx = t.clientX - st.x;
    const dy = t.clientY - st.y;
    if (Math.abs(dx) > 70 && Math.abs(dx) > Math.abs(dy) * 1.8 && !window.getSelection()?.toString()) {
      (dx < 0 ? goNext : goPrev)?.();
    }
  };

  // ---- text interaction -------------------------------------------------------------------------------------------------
  const orderIds = useCallback(() => chaptersRef.current.flatMap((c) => c.data.verses.map((v) => v.id)), []);

  const selectVerse = useCallback(
    (id: number, extend: boolean) => {
      const sel = selectedRef.current;
      const next = extend ? extendTo(sel, anchorVerse.current, id, orderIds()) : toggleVerse(sel, id);
      selectedRef.current = next;
      setSelected(next);
      anchorVerse.current = id;
    },
    [orderIds],
  );

  const openLexicon = (code: string) =>
    openSheet({ id: LEXICON_SHEET_ID, title: `Strong's ${code}`, size: 'auto', content: <LexiconSheet strongs={code} /> });

  const openNote = (id: string) => navigate(`/notes/${id}`);

  const activate = (target: Element, mods: { shift: boolean }) => {
    // Margin note cards have their own buttons and links.
    if (target.closest('[data-margin]')) return;
    const fn = target.closest<HTMLElement>('[data-fn]');
    if (fn) {
      const r = fn.getBoundingClientRect();
      setFootnote({ marker: fn.dataset.fn ?? '', text: fn.dataset.noteText ?? '', x: r.left + r.width / 2, y: r.bottom + 6 });
      return;
    }
    setFootnote(null);
    const dot = target.closest<HTMLElement>('[data-note]');
    if (dot?.dataset.note) return openNote(dot.dataset.note);
    const num = target.closest<HTMLElement>('[data-vn]');
    if (num) return selectVerse(Number(num.dataset.vn), mods.shift);
    const word = target.closest<HTMLElement>('[data-s]');
    const vEl = target.closest<HTMLElement>('[data-v]');
    if (!vEl) return;
    const id = Number(vEl.dataset.v);
    const d = decodeVerseId(id);
    const selecting = selectedRef.current.length > 0;
    if (!selecting && !mods.shift) {
      if (rs.followAlong && pPlaying && pChapter && pChapter.book === d.book && pChapter.chapter === d.chapter) {
        player.seekToVerse(d.verse);
        return;
      }
      if (word?.dataset.s) return openLexicon(word.dataset.s);
    }
    selectVerse(id, mods.shift);
  };

  const onClick = (e: React.MouseEvent) => {
    if (suppressClick.current) {
      suppressClick.current = false;
      return;
    }
    // A drag-selection of text must never be turned into a tap.
    const sel = window.getSelection();
    if (sel && !sel.isCollapsed && sel.toString().trim()) return;
    activate(e.target as Element, { shift: e.shiftKey });
  };

  const onKeyDown = (e: React.KeyboardEvent) => {
    if ((e.key === 'Enter' || e.key === ' ') && (e.target as Element).getAttribute('role') === 'button') {
      e.preventDefault();
      activate(e.target as Element, { shift: e.shiftKey });
    }
  };

  const press = useRef<{ x: number; y: number; timer: ReturnType<typeof setTimeout> } | null>(null);
  const cancelPress = () => {
    if (press.current) clearTimeout(press.current.timer);
    press.current = null;
  };
  const onPointerDown = (e: React.PointerEvent) => {
    if (e.button !== 0) return;
    const vEl = (e.target as Element).closest<HTMLElement>('[data-v]');
    if (!vEl || (e.target as Element).closest('[data-fn],[data-note]')) return;
    const id = Number(vEl.dataset.v);
    cancelPress();
    press.current = {
      x: e.clientX,
      y: e.clientY,
      timer: setTimeout(() => {
        press.current = null;
        suppressClick.current = true;
        window.getSelection()?.removeAllRanges();
        navigator.vibrate?.(8);
        setSelected((sel) => (sel.includes(id) ? sel : toggleVerse(sel, id)));
        anchorVerse.current = id;
      }, LONG_PRESS_MS),
    };
  };
  const onPointerMove = (e: React.PointerEvent) => {
    const p = press.current;
    if (p && Math.hypot(e.clientX - p.x, e.clientY - p.y) > 10) cancelPress();
  };

  useEffect(() => {
    if (!footnote) return;
    const close = () => setFootnote(null);
    const y0 = window.scrollY;
    const onScrollClose = () => {
      if (Math.abs(window.scrollY - y0) > 80) close();
    };
    const onDown = (e: PointerEvent) => {
      if (!(e.target as Element).closest('[data-footnote-pop],[data-fn]')) close();
    };
    window.addEventListener('pointerdown', onDown);
    window.addEventListener('scroll', onScrollClose, { passive: true });
    return () => {
      window.removeEventListener('pointerdown', onDown);
      window.removeEventListener('scroll', onScrollClose);
    };
  }, [footnote]);

  // ---- selection actions ------------------------------------------------------------------------------------------------
  const verseText = (id: number): string => {
    const d = decodeVerseId(id);
    const ch = chaptersRef.current.find((c) => c.book === d.book && c.chapter === d.chapter);
    const v = ch?.data.verses.find((x) => x.id === id);
    return v ? plainText(v.t) : '';
  };
  const selectionText = () => shareText(selectedRef.current.map((id) => ({ id, text: verseText(id) })));
  const reportError = (what: string) => (e: unknown) => toast(`${what}: ${e instanceof Error ? e.message : 'failed'}`, { kind: 'error' });

  const onHighlight = (color: HighlightColorId | null) => {
    let local = [...hlRanges];
    for (const run of runsOf(selectedRef.current)) {
      const ch = applyHighlight(local, run.start, run.end, color);
      for (const id of ch.remove) {
        void hlWriter.remove(id).catch(reportError('Highlight'));
        local = local.filter((h) => h.id !== id);
      }
      for (const a of ch.add) {
        const r = hlWriter.put(a);
        r.done.catch(reportError('Highlight'));
        local.push({ id: r.id, ...a });
      }
    }
    clearSelection();
  };

  const onBookmark = () => {
    const ids = selectedRef.current;
    const all = ids.every((id) => bookmarkSet.has(id));
    for (const id of ids) {
      if (all) void bmWriter.remove(String(id)).catch(reportError('Bookmark'));
      else if (!bookmarkSet.has(id)) bmWriter.put({ label: '' }, String(id)).done.catch(reportError('Bookmark'));
    }
    toast(all ? 'Bookmark removed' : 'Bookmarked', { kind: 'success' });
    clearSelection();
  };

  const onNote = () => {
    const { start, end } = noteAnchor(selectedRef.current);
    const r = noteWriter.put({ kind: 'verse', title: formatSelection(selectedRef.current), bodyMd: '', tags: [], anchorStart: start, anchorEnd: end });
    r.done.catch(reportError('Note'));
    clearSelection();
    navigate(`/notes/${r.id}`);
  };

  const onCopy = () => {
    void copyText(selectionText()).then(
      () => toast('Copied', { kind: 'success' }),
      reportError('Copy'),
    );
    clearSelection();
  };

  const onShare = () => {
    const text = selectionText();
    const title = formatSelection(selectedRef.current);
    clearSelection();
    if (typeof navigator.share === 'function') {
      navigator.share({ title, text }).catch((e: unknown) => {
        if (e instanceof DOMException && e.name === 'AbortError') return;
        void copyText(text).then(() => toast('Copied', { kind: 'success' }), reportError('Share'));
      });
    } else {
      void copyText(text).then(() => toast('Copied to clipboard', { kind: 'success' }), reportError('Share'));
    }
  };

  const onImage = () => {
    const ids = [...selectedRef.current].sort((a, b) => a - b);
    const text = ids.map(verseText).filter(Boolean).join(' ');
    const label = formatSelection(ids);
    clearSelection();
    shareVerseImage(text, label).then(
      (r) => {
        if (r === 'downloaded') toast('Image saved', { kind: 'success' });
      },
      reportError('Image'),
    );
  };

  const onListen = () => {
    const first = Math.min(...selectedRef.current);
    const d = decodeVerseId(first);
    player.play({ book: d.book, chapter: d.chapter }, d.verse);
    clearSelection();
  };

  const memorize = useMemorize();
  const onMemorize = () => {
    const { start, end } = noteAnchor(selectedRef.current);
    memorize(start, end);
    clearSelection();
  };

  const onXrefs = () => {
    const first = Math.min(...selectedRef.current);
    openSheet({ id: XREF_SHEET_ID, title: `Cross references · ${formatVerseId(first)}`, size: 'auto', content: <XrefSheet verse={first} /> });
  };

  const onCircle = () => {
    const { start, end } = noteAnchor(selectedRef.current);
    openSheet({
      id: SHARE_SHEET_ID,
      title: 'Share to circle',
      size: 'auto',
      content: (
        <Suspense fallback={<Spinner />}>
          <ShareToCircleSheet start={start} end={end} />
        </Suspense>
      ),
    });
    clearSelection();
  };

  // ---- reader menu: chapter notes and the notes of this book (Android overflow menu + BookNotesSheet) --------------------
  const addChapterNote = () => {
    const at = verseId(current.book, current.chapter, 0);
    const r = noteWriter.put({ kind: 'chapter', title: formatReference({ book: current.book, chapter: current.chapter }), bodyMd: '', tags: [], anchorStart: at, anchorEnd: at });
    r.done.catch(reportError('Note'));
    closeSheet(NOTES_SHEET_ID);
    navigate(`/notes/${r.id}`);
  };
  const openNotes = (tab: 'chapter' | 'book') =>
    openSheet({
      id: NOTES_SHEET_ID,
      title: tab === 'chapter' ? 'Chapter notes' : 'Notes in this book',
      size: 'auto',
      content: <NotesSheet book={current.book} chapter={current.chapter} initialTab={tab} onNewChapterNote={addChapterNote} />,
    });
  const openMore = () =>
    openSheet({
      id: MORE_SHEET_ID,
      title: 'More',
      size: 'auto',
      content: <MoreSheet book={current.book} chapter={current.chapter} onAddChapterNote={addChapterNote} onChapterNotes={() => openNotes('chapter')} onBookNotes={() => openNotes('book')} />,
    });

  const openPicker = () => openSheet({ id: PICKER_SHEET_ID, title: 'Go to', size: 'full', content: <BookPicker book={current.book} chapter={current.chapter} /> });
  const openDisplay = () => openSheet({ id: DISPLAY_SHEET_ID, title: 'Reading options', size: 'auto', content: <DisplaySheet /> });
  const listenChapter = () => player.play({ book: current.book, chapter: current.chapter });
  /** Commentary / Compare translations for the first selected verse, else for the chapter. */
  const openLibrary = () => {
    const sel = selectedRef.current;
    if (sel.length === 0) return openLibrarySheet({ book: current.book, chapter: current.chapter });
    const d = decodeVerseId(Math.min(...sel));
    openLibrarySheet({ book: d.book, chapter: d.chapter, verse: d.verse });
  };

  // ---- per-chapter marks ------------------------------------------------------------------------------------------------
  const marks = useMemo(() => {
    const out = new Map<string, ChapterMarks>();
    const sel = new Set(selected);
    for (const c of chapters) {
      const base = c.book * 1_000_000 + c.chapter * 1000;
      const highlights = new Map<number, HighlightColorId>();
      const bookmarks = new Set<number>();
      const notes = new Map<number, string>();
      for (const v of c.data.verses) {
        const col = hlIndex.colorAt(v.id);
        if (col) highlights.set(v.id, col);
        if (bookmarkSet.has(v.id)) bookmarks.add(v.id);
      }
      for (const n of verseNotes) {
        if (n.end < base || n.start > base + 999) continue;
        for (const v of c.data.verses) if (v.id >= n.start && v.id <= n.end && !notes.has(v.id)) notes.set(v.id, n.id);
      }
      const layer = layerOf(c.data.verses.map((v) => v.id));
      const selHere = new Set([...sel].filter((id) => id >= base && id < base + 1000));
      const playing = pChapter && followActive && pChapter.book === c.book && pChapter.chapter === c.chapter && pVerse ? base + pVerse : null;
      out.set(keyStr(c), {
        highlights,
        bookmarks,
        notes,
        selected: selHere,
        playing,
        flash: flash !== null && flash >= base && flash < base + 1000 ? flash : null,
        layer,
      });
    }
    return out;
  }, [chapters, hlIndex, bookmarkSet, verseNotes, selected, pChapter, pVerse, followActive, flash, layerOf]);

  const selectedColor = useMemo(() => {
    const cols = new Set(selected.map((id) => hlIndex.colorAt(id)));
    return cols.size === 1 ? [...cols][0] : undefined;
  }, [selected, hlIndex]);

  // ---- margin notes (per-device pref; see MarginNotes.tsx) ------------------------------------------------------------
  const hiddenMargin = useHiddenMargin();
  const marginNotes = useMemo(
    () => (prefs.marginNotes ? noteDocs.filter((n) => !hiddenMargin.has(n.id)).flatMap((n) => toMarginNote(n) ?? []) : []),
    [prefs.marginNotes, noteDocs, hiddenMargin],
  );
  const onNoteRef = useRef(onNote);
  onNoteRef.current = onNote;
  const noteDocsRef = useRef(noteDocs);
  noteDocsRef.current = noteDocs;
  const marginActions = useMemo<MarginProps['actions']>(
    () => ({
      open: (id) => navigate(`/notes/${id}`),
      hide: hideFromMargin,
      remove: (id) => {
        const doc = noteDocsRef.current.find((n) => n.id === id);
        if (!doc) return;
        const { id: _id, created: _c, updated: _u, deleted: _d, pending: _p, ...snapshot } = doc;
        void noteWriter.remove(id).catch(reportError('Note'));
        toast('Note deleted', { action: { label: 'Undo', onClick: () => void noteWriter.put(snapshot, id) }, duration: 6000 });
      },
    }),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [navigate],
  );
  const margin = useMemo<MarginProps | undefined>(
    () => (prefs.marginNotes ? { notes: marginNotes, actions: marginActions, addNote: () => onNoteRef.current() } : undefined),
    [prefs.marginNotes, marginNotes, marginActions],
  );

  // ---- render -----------------------------------------------------------------------------------------------------------
  const label = `${books.name(current.book)} ${current.chapter}`;
  const style = {
    ['--scripture-size' as string]: `${rs.fontSize}px`,
    ['--scripture-leading' as string]: String(rs.lineHeight),
  };

  return (
    <div className={`${s.reader} ${rs.fontFamily === 'sans' ? s.sans : ''}`} style={style} data-margins={prefs.margins} data-margin-notes={prefs.marginNotes ? 'on' : undefined}>
      <ReaderHeader ref={headerRef} label={label} onPicker={openPicker} onDisplay={openDisplay} onListen={listenChapter} onLibrary={openLibrary} onMore={openMore} prevTo={prev ? readPath(prev) : undefined} nextTo={next ? readPath(next) : undefined} />
      <CircleReaderBar />
      <div className={s.layerRow}>
        <LayerPicker />
      </div>
      {failed && chapters.length === 0 ? (
        <EmptyState
          icon="info"
          title="Could not load this chapter"
          description="Check your connection and try again."
          action={
            <Button variant="tonal" onClick={() => navigate(readPath(target), { replace: true })}>
              Try again
            </Button>
          }
        />
      ) : chapters.length === 0 ? (
        <div className={s.center}>
          <Spinner size={32} />
        </div>
      ) : (
        <div
          ref={readingRef}
          className={`${s.reading} ${paged ? s.paged : ''}`}
          onClick={onClick}
          onKeyDown={onKeyDown}
          onPointerDown={onPointerDown}
          onPointerMove={onPointerMove}
          onPointerUp={cancelPress}
          onPointerCancel={cancelPress}
          onPointerLeave={cancelPress}
          onTouchStart={onTouchStart}
          onTouchEnd={onTouchEnd}
        >
          {chapters.map((c) => (
            <ChapterView
              key={keyStr(c)}
              data={c.data}
              marks={marks.get(keyStr(c)) ?? EMPTY_MARKS}
              paragraphs={rs.paragraphs}
              showNumbers={rs.showVerseNumbers}
              showHeadings={rs.showHeadings}
              strongsTap={rs.strongsTap}
              current={sameChapter(c, current)}
              margin={margin}
            />
          ))}
          {paged ? (
            <nav className={s.pageNav} aria-label="Chapter navigation">
              <Button variant="tonal" icon="chevron-left" onClick={goPrev} disabled={!goPrev}>
                {prev ? `${books.name(prev.book)} ${prev.chapter}` : 'Start'}
              </Button>
              <Button variant="filled" onClick={goNext} disabled={!goNext}>
                {next ? `${books.name(next.book)} ${next.chapter}` : 'The end'}
              </Button>
            </nav>
          ) : (
            !nextOf(chapters[chapters.length - 1]!) && <p className={s.end}>The end. Amen.</p>
          )}
        </div>
      )}
      {selected.length > 0 && (
        <SelectionToolbar
          selected={selected}
          bookmarked={selected.every((id) => bookmarkSet.has(id))}
          color={selectedColor}
          onHighlight={onHighlight}
          onBookmark={onBookmark}
          onNote={onNote}
          onCopy={onCopy}
          onShare={onShare}
          onListen={onListen}
          onXrefs={onXrefs}
          onMemorize={onMemorize}
          onCircle={onCircle}
          onImage={onImage}
          onClear={clearSelection}
        />
      )}
      {footnote && (
        <div
          className={`${s.footnote} glass`}
          data-footnote-pop
          role="dialog"
          aria-label={`Footnote ${footnote.marker}`}
          style={{ left: Math.min(Math.max(footnote.x, 172), Math.max(172, window.innerWidth - 172)), top: footnote.y }}
        >
          <strong>{footnote.marker}</strong> {footnote.text}
        </div>
      )}
    </div>
  );
}
