import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Link, useNavigate } from 'react-router';
import { useCollection, useWriter } from '../../data';
import { books, verseId } from '../../lib/bible';
import { loadResume } from '../../lib/audio/resume';
import { getChapter, plainText } from '../../lib/content';
import { player, toast, usePlayer } from '../../lib/stores';
import { Icon, Spinner } from '../../ui';
import { fitFont, carText, HOLD_TO_FLAG_MS, CAR_MAX_PX } from './carMode';
import { FlagGlyph } from './Glyphs';
import s from './carMode.module.css';

/** The text of one verse of a chapter (cached by the content layer); null while loading or when unavailable. */
function useVerseText(book: number | undefined, chapter: number | undefined, verse: number | null): string | null {
  const [text, setText] = useState<{ key: string; t: string } | null>(null);
  const key = book && chapter && verse ? `${book}:${chapter}:${verse}` : '';
  useEffect(() => {
    if (!key || !book || !chapter || !verse) return;
    let live = true;
    getChapter(book, chapter)
      .then((c) => {
        const v = c.verses.find((x) => x.v === verse);
        if (live && v) setText({ key, t: plainText(v.t) });
      })
      .catch(() => undefined);
    return () => {
      live = false;
    };
  }, [key, book, chapter, verse]);
  return text && text.key === key ? text.t : null;
}

/** Keeps the screen on while car mode is open (Screen Wake Lock, where the browser has it). */
function useWakeLock(): void {
  useEffect(() => {
    let lock: { release(): Promise<void> } | null = null;
    let gone = false;
    const nav = navigator as Navigator & { wakeLock?: { request(type: 'screen'): Promise<{ release(): Promise<void> }> } };
    const acquire = () => {
      if (!nav.wakeLock || document.visibilityState !== 'visible') return;
      nav.wakeLock
        .request('screen')
        .then((l) => {
          if (gone) void l.release().catch(() => undefined);
          else lock = l;
        })
        .catch(() => undefined);
    };
    acquire();
    document.addEventListener('visibilitychange', acquire);
    return () => {
      gone = true;
      document.removeEventListener('visibilitychange', acquire);
      void lock?.release().catch(() => undefined);
    };
  }, []);
}

/** The verse fills the box: starts at 96px and shrinks until it fits, so short verses are huge and long ones never scroll. */
function FitText({ text }: { text: string }) {
  const box = useRef<HTMLDivElement>(null);
  const p = useRef<HTMLParagraphElement>(null);
  const [px, setPx] = useState(CAR_MAX_PX);
  const fit = useCallback(() => {
    const b = box.current;
    const el = p.current;
    if (!b || !el) return;
    setPx(
      fitFont((size) => {
        el.style.fontSize = `${size}px`;
        return el.scrollHeight <= b.clientHeight + 1;
      }),
    );
  }, []);
  useLayoutEffect(fit, [fit, text]);
  useEffect(() => {
    const b = box.current;
    if (!b || typeof ResizeObserver === 'undefined') return;
    const ro = new ResizeObserver(fit);
    ro.observe(b);
    return () => ro.disconnect();
  }, [fit]);
  return (
    <div ref={box} className={s.fit}>
      <p ref={p} className={`${s.verse} scripture`} style={{ fontSize: px }} data-testid="car-verse" data-size={px}>
        {text}
      </p>
    </div>
  );
}

/**
 * Car / glance mode (Android `CarModeScreen`): the verse being read fills the screen, tapping it plays or pauses, holding it
 * flags the verse for study (no aiming while driving), and the controls are big. The screen stays on while it is open.
 */
export default function CarMode() {
  const navigate = useNavigate();
  const chapter = usePlayer((p) => p.chapter);
  const status = usePlayer((p) => p.status);
  const verse = usePlayer((p) => p.verse);
  const positionMs = usePlayer((p) => p.positionMs);
  const durationMs = usePlayer((p) => p.durationMs);
  const { docs: flags } = useCollection('verseFlags');
  const flagWriter = useWriter('verseFlags');
  const text = useVerseText(chapter?.book, chapter?.chapter, verse);
  const hold = useRef<ReturnType<typeof setTimeout> | null>(null);
  const held = useRef(false);
  useWakeLock();

  const playing = status === 'playing';
  const loading = status === 'loading';
  const title = chapter ? `${books.name(chapter.book)} ${chapter.chapter}` : null;
  const total = chapter ? books.verseCount(chapter.book, chapter.chapter) : 0;
  const label = carText(title, verse, text);
  const flagId = chapter ? String(verseId(chapter.book, chapter.chapter, verse ?? 0)) : '';
  const flagged = !!verse && flags.some((f) => f.id === flagId);

  const toggleFlag = () => {
    if (!chapter || !verse) return;
    const where = `${title}:${verse}`;
    if (flagged) {
      void flagWriter.remove(flagId).catch(() => undefined);
      toast(`Unflagged ${where}`);
    } else {
      void flagWriter.put({ positionMs }, flagId).done.catch(() => toast('Could not save the flag', { kind: 'error' }));
      toast(`Flagged ${where} for study`, { kind: 'success' });
    }
  };
  const toggle = () => {
    if (chapter) return player.toggle();
    const last = loadResume();
    if (last) player.play({ book: last.book, chapter: last.chapter });
    else navigate('/listen');
  };

  const startHold = () => {
    held.current = false;
    if (hold.current) clearTimeout(hold.current);
    hold.current = setTimeout(() => {
      held.current = true;
      toggleFlag();
    }, HOLD_TO_FLAG_MS);
  };
  const endHold = () => {
    if (hold.current) clearTimeout(hold.current);
    hold.current = null;
  };
  useEffect(() => endHold, []);

  const exit = () => navigate('/listen');

  // Portalled to <body>: the shell's page container is a stacking context that would keep the header and nav above it.
  return createPortal(
    <div className={s.car} data-testid="car-mode" role="region" aria-label="Car mode">
      <header className={s.top}>
        <p className={s.ref} data-testid="car-ref" aria-label={`Reading ${label.title}`}>
          {label.title}
        </p>
        {chapter && <span className={s.hint}>Hold the verse to flag</span>}
        <Link to="/listen" className={s.close} aria-label="Exit car mode" onClick={(e) => { e.preventDefault(); exit(); }}>
          <Icon name="close" size={28} />
        </Link>
      </header>

      <button
        type="button"
        className={s.stage}
        aria-label={chapter ? 'Verse. Tap to play or pause, hold to flag' : 'Nothing playing. Tap to resume listening'}
        data-testid="car-stage"
        onPointerDown={startHold}
        onPointerUp={endHold}
        onPointerLeave={endHold}
        onPointerCancel={endHold}
        onContextMenu={(e) => e.preventDefault()}
        onClick={() => {
          if (held.current) {
            held.current = false;
            return;
          }
          toggle();
        }}
      >
        {label.body ? (
          <FitText text={label.body} />
        ) : chapter ? (
          loading ? <Spinner size={48} /> : <span className={s.big}>{label.title}</span>
        ) : (
          <span className={s.idle}>Nothing playing. Tap to resume listening</span>
        )}
      </button>

      <div className={s.bar} aria-hidden="true">
        <div className={s.barFill} style={{ width: `${durationMs > 0 ? Math.min(100, (positionMs / durationMs) * 100) : 0}%` }} />
      </div>

      <div className={s.controls} role="group" aria-label="Playback controls">
        <button type="button" className={s.btn} aria-label="Previous chapter" disabled={!chapter} onClick={() => player.previous()}>
          <Icon name="skip-prev" size={40} />
        </button>
        <button type="button" className={s.btn} aria-label="Previous verse" disabled={!verse} onClick={() => player.seekToVerse(Math.max(1, (verse ?? 1) - 1))}>
          <Icon name="chevron-left" size={44} />
        </button>
        <button type="button" className={`${s.btn} ${s.play}`} aria-label={playing ? 'Pause' : 'Play'} onClick={toggle}>
          {loading ? <Spinner size={44} /> : <Icon name={playing ? 'pause' : 'play'} size={56} />}
        </button>
        <button type="button" className={`${s.btn} ${flagged ? s.on : ''}`} aria-label={flagged ? 'Remove flag' : 'Flag this verse'} aria-pressed={flagged} disabled={!verse} onClick={toggleFlag}>
          <FlagGlyph filled={flagged} size={36} />
        </button>
        <button type="button" className={s.btn} aria-label="Next verse" disabled={!verse || verse >= total} onClick={() => player.seekToVerse(Math.min(total, (verse ?? 0) + 1))}>
          <Icon name="chevron-right" size={44} />
        </button>
        <button type="button" className={s.btn} aria-label="Next chapter" disabled={!chapter} onClick={() => player.next()}>
          <Icon name="skip-next" size={40} />
        </button>
      </div>
    </div>,
    document.body,
  );
}
