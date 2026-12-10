import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { createPortal } from 'react-dom';
import { Button, IconButton, Sheet, Spinner } from '../../ui';
import { LiveTranscriber, speechCtor, type SpeechState } from '../../lib/notes/speech';
import { ocrDownloaded, OCR_DOWNLOAD_MB, scanSlide } from '../../lib/notes/ocr';
import { asMarkdownQuote, joinSentences } from '../../lib/notes/transcript';
import s from './transcribe.module.css';

/** Toolbar glyphs the shared icon set lacks (reported for the integrator). */
export function MicGlyph({ off }: { off?: boolean }) {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <rect x="9" y="3" width="6" height="11" rx="3" />
      <path d="M5 11a7 7 0 0 0 14 0 M12 18v3" />
      {off && <path d="M4 4l16 16" />}
    </svg>
  );
}
export function CameraGlyph() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M4 8h3l2-3h6l2 3h3v11H4z" />
      <circle cx="12" cy="13" r="3.5" />
    </svg>
  );
}

/** Owns one recognizer for the editor's lifetime; null where the browser has no Web Speech API. */
export function useTranscriber() {
  const [tx] = useState(() => {
    const C = speechCtor();
    return C ? new LiveTranscriber(C) : null;
  });
  useEffect(() => () => tx?.destroy(), [tx]);
  const state = useSyncExternalStore(
    (cb) => (tx ? tx.subscribe(cb) : () => {}),
    () => (tx ? tx.state : EMPTY),
  );
  return { tx, state };
}
const EMPTY: SpeechState = { isListening: false, partialText: '', sentences: [], error: null };

/**
 * Floating live transcript (port of Android `TranscriptDrawer`): rolling sentences, tap one to put it in the note,
 * pause/resume, minimise, clear, insert latest / all.
 */
export function TranscriptDrawer({
  tx,
  state,
  onInsert,
  onClose,
}: {
  tx: LiveTranscriber;
  state: SpeechState;
  onInsert: (text: string) => void;
  onClose: () => void;
}) {
  const [minimized, setMinimized] = useState(false);
  const listRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = listRef.current;
    if (el) el.scrollTop = el.scrollHeight;
  }, [state.sentences.length, state.partialText]);
  const latest = state.sentences[state.sentences.length - 1];

  return createPortal(
    <section className={`${s.drawer} glass`} aria-label="Live sermon transcript" data-testid="transcript-drawer">
      <div className={s.head}>
        <button type="button" className={s.title} onClick={() => setMinimized(!minimized)} aria-expanded={!minimized}>
          <span className={s.dot} data-live={state.isListening} aria-hidden="true" />
          <strong>{state.isListening ? 'Live sermon transcript' : 'Transcript paused'}</strong>
          <span className={s.count}>({state.sentences.length})</span>
        </button>
        <span className={s.grow} />
        <button type="button" className={s.round} aria-label={state.isListening ? 'Pause transcription' : 'Resume transcription'} onClick={() => tx.toggle()}>
          <MicGlyph off={state.isListening} />
        </button>
        <IconButton size="sm" icon={minimized ? 'chevron-up' : 'chevron-down'} label={minimized ? 'Expand transcript' : 'Minimize transcript'} onClick={() => setMinimized(!minimized)} />
        <IconButton size="sm" icon="close" label="Close transcript" onClick={onClose} />
      </div>
      <p className={s.notice}>Your browser sends the microphone audio to its speech service (Google, in Chrome) to turn it into text.</p>
      {state.error && (
        <p className={s.error} role="alert">
          {state.error}
        </p>
      )}
      {!minimized && (
        <>
          {state.sentences.length === 0 && !state.partialText ? (
            <p className={s.empty}>{state.isListening ? 'Listening for speech… Tap any sentence to paste it into your note.' : 'Microphone paused. Tap the mic to resume listening.'}</p>
          ) : (
            <>
              <div className={s.list} ref={listRef}>
                {state.sentences.map((t, i) => (
                  <button key={i} type="button" className={s.sentence} onClick={() => onInsert(t)} aria-label={`Insert into note: ${t}`}>
                    <span>{t}</span>
                    <span className={s.plus} aria-hidden="true">+</span>
                  </button>
                ))}
                {state.partialText && <p className={s.partial}>{state.partialText}…</p>}
              </div>
              <div className={s.actions}>
                <Button size="sm" variant="ghost" onClick={() => tx.clear()}>Clear</Button>
                <span className={s.grow} />
                <Button size="sm" variant="tonal" disabled={!latest} onClick={() => latest && onInsert(latest)}>Insert latest</Button>
                <Button size="sm" variant="tonal" disabled={!latest} onClick={() => onInsert(joinSentences(state.sentences))}>Insert all</Button>
              </div>
            </>
          )}
        </>
      )}
    </section>,
    document.body,
  );
}

type Phase = 'pick' | 'confirm' | 'scanning' | 'review';

/**
 * Slide scanning (port of Android `SlideOcrDialog` + camera flow): pick/take/paste/drop a photo, OCR it with
 * tesseract.js (first use downloads ~10 MB, so we ask first), edit the text, then insert it as text or a quote.
 */
export function SlideScanSheet({ open, onClose, onInsert }: { open: boolean; onClose: () => void; onInsert: (text: string) => void }) {
  const [phase, setPhase] = useState<Phase>('pick');
  const [file, setFile] = useState<Blob | null>(null);
  const [text, setText] = useState('');
  const [progress, setProgress] = useState<{ fraction: number; status: string } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [drag, setDrag] = useState(false);
  const run = useRef(0);

  useEffect(() => {
    if (open) return;
    run.current++; // abandon an in-flight scan
    setPhase('pick');
    setFile(null);
    setText('');
    setProgress(null);
    setError(null);
  }, [open]);

  async function scan(img: Blob) {
    const id = ++run.current;
    setError(null);
    setPhase('scanning');
    setProgress({ fraction: 0, status: 'Starting' });
    try {
      const out = await scanSlide(img, (fraction, status) => {
        if (run.current === id) setProgress({ fraction, status });
      });
      if (run.current !== id) return;
      if (!out.trim()) {
        setError('No text was found in that photo. Try a closer, sharper shot.');
        setPhase('pick');
        return;
      }
      setText(out);
      setPhase('review');
    } catch (e) {
      if (run.current !== id) return;
      const offline = typeof navigator !== 'undefined' && !navigator.onLine;
      setError(offline && !ocrDownloaded() ? 'Slide scanning needs an internet connection the first time, to download the text-recognition data.' : `Could not read the photo: ${e instanceof Error ? e.message : String(e)}`);
      setPhase('pick');
    }
  }

  function choose(img: Blob | null | undefined) {
    if (!img) return;
    if (!img.type.startsWith('image/')) return setError('That file is not an image.');
    setFile(img);
    if (ocrDownloaded()) void scan(img);
    else {
      setError(null);
      setPhase('confirm');
    }
  }

  // Paste an image (Ctrl/Cmd+V) while the sheet is open.
  useEffect(() => {
    if (!open || phase !== 'pick') return;
    const onPaste = (e: ClipboardEvent) => {
      const f = Array.from(e.clipboardData?.files ?? []).find((x) => x.type.startsWith('image/'));
      if (f) {
        e.preventDefault();
        choose(f);
      }
    };
    document.addEventListener('paste', onPaste);
    return () => document.removeEventListener('paste', onPaste);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, phase]);

  const done = (t: string) => {
    onInsert(t.trim());
    onClose();
  };

  return (
    <Sheet open={open} onClose={onClose} title="Scan slide text" size="auto">
      <div className={s.scan}>
        {phase === 'pick' && (
          <>
            <label
              className={s.drop}
              data-over={drag}
              onDragOver={(e) => {
                e.preventDefault();
                setDrag(true);
              }}
              onDragLeave={() => setDrag(false)}
              onDrop={(e) => {
                e.preventDefault();
                setDrag(false);
                choose(Array.from(e.dataTransfer.files).find((f) => f.type.startsWith('image/')));
              }}
            >
              <CameraGlyph />
              <span>Take a photo of a slide, choose an image, drop one here or paste it.</span>
              <input
                type="file"
                accept="image/*"
                capture="environment"
                aria-label="Slide photo"
                className="sr-only"
                onChange={(e) => {
                  choose(e.target.files?.[0]);
                  e.target.value = '';
                }}
              />
            </label>
            {error && <p className={s.error} role="alert">{error}</p>}
          </>
        )}
        {phase === 'confirm' && file && (
          <>
            <p>
              The first scan downloads about {OCR_DOWNLOAD_MB} MB of text-recognition data (tesseract.js, from the jsDelivr CDN). It is saved in your browser, so later scans are
              quick and work offline. The photo itself is read on this device and never uploaded.
            </p>
            <div className={s.row}>
              <Button variant="ghost" onClick={() => setPhase('pick')}>Cancel</Button>
              <span className={s.grow} />
              <Button onClick={() => void scan(file)}>Download and scan</Button>
            </div>
          </>
        )}
        {phase === 'scanning' && (
          <div className={s.busy} role="status" aria-live="polite">
            <Spinner />
            <span>
              Reading the slide… {progress ? `${progress.status.replace(/^./, (c) => c.toUpperCase())} ${Math.round(progress.fraction * 100)}%` : ''}
            </span>
          </div>
        )}
        {phase === 'review' && (
          <>
            <p className={s.hint}>Review or edit the text extracted from the slide before adding it to your note.</p>
            <textarea className={s.ocrText} aria-label="Recognized slide text" value={text} onChange={(e) => setText(e.target.value)} rows={8} />
            <div className={s.row}>
              <Button variant="ghost" onClick={onClose}>Cancel</Button>
              <span className={s.grow} />
              <Button variant="tonal" disabled={!text.trim()} onClick={() => done(asMarkdownQuote(text.trim()))}>Quote</Button>
              <Button disabled={!text.trim()} onClick={() => done(text)}>Paste</Button>
            </div>
          </>
        )}
      </div>
    </Sheet>
  );
}
