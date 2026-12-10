import { classifySpeechError, speechErrorMessage } from './transcript';

/** Minimal slice of the Web Speech API we use (it is not in lib.dom). */
export interface SpeechRecognitionLike {
  continuous: boolean;
  interimResults: boolean;
  lang: string;
  maxAlternatives?: number;
  onresult: ((e: SpeechResultEvent) => void) | null;
  onerror: ((e: { error: string }) => void) | null;
  onend: (() => void) | null;
  start(): void;
  stop(): void;
  abort(): void;
}
export interface SpeechResultEvent {
  resultIndex: number;
  results: ArrayLike<ArrayLike<{ transcript: string }> & { isFinal: boolean }>;
}
export type SpeechCtor = new () => SpeechRecognitionLike;

export interface SpeechState {
  isListening: boolean;
  partialText: string;
  sentences: string[];
  error: string | null;
}

export const INITIAL_SPEECH: SpeechState = { isListening: false, partialText: '', sentences: [], error: null };

/** The browser's recognizer, or undefined where the Web Speech API is missing (Firefox, most embedded webviews). */
export function speechCtor(): SpeechCtor | undefined {
  if (typeof window === 'undefined') return undefined;
  const w = window as unknown as { SpeechRecognition?: SpeechCtor; webkitSpeechRecognition?: SpeechCtor };
  return w.SpeechRecognition ?? w.webkitSpeechRecognition;
}

const RESTART_MS = 300;
const ERROR_RESTART_MS = 1000;
/** Consecutive recognizer runs that end with no result and no speech, before we stop instead of looping forever. */
const MAX_EMPTY_RUNS = 25;

/**
 * Continuous recognizer that keeps listening through a whole sermon (port of Android `LiveSpeechTranscriber`).
 * Browsers end a recognition session after silence or about a minute, so `end` restarts it while active.
 */
export class LiveTranscriber {
  private rec: SpeechRecognitionLike | null = null;
  private active = false;
  private timer: ReturnType<typeof setTimeout> | undefined;
  private emptyRuns = 0;
  private gotResult = false;
  private _state: SpeechState = INITIAL_SPEECH;
  private listeners = new Set<(s: SpeechState) => void>();

  constructor(
    private readonly Ctor: SpeechCtor,
    private readonly lang: string = typeof navigator !== 'undefined' ? navigator.language || 'en-US' : 'en-US',
  ) {}

  get state(): SpeechState {
    return this._state;
  }
  subscribe(fn: (s: SpeechState) => void): () => void {
    this.listeners.add(fn);
    return () => this.listeners.delete(fn);
  }
  private set(patch: Partial<SpeechState>) {
    this._state = { ...this._state, ...patch };
    for (const l of this.listeners) l(this._state);
  }

  start() {
    if (this.active) return;
    this.active = true;
    this.emptyRuns = 0;
    this.set({ isListening: true, error: null });
    this.run();
  }

  stop() {
    this.active = false;
    clearTimeout(this.timer);
    this.set({ isListening: false, partialText: '' });
    try {
      this.rec?.stop();
    } catch {
      /* already stopped */
    }
  }

  toggle() {
    if (this.active) this.stop();
    else this.start();
  }

  clear() {
    this.set({ sentences: [], partialText: '' });
  }

  removeSentence(index: number) {
    if (index >= 0 && index < this._state.sentences.length) this.set({ sentences: this._state.sentences.filter((_, i) => i !== index) });
  }

  destroy() {
    this.stop();
    this.listeners.clear();
    if (this.rec) {
      this.rec.onresult = this.rec.onerror = this.rec.onend = null;
      try {
        this.rec.abort();
      } catch {
        /* ignore */
      }
      this.rec = null;
    }
  }

  private fail(kind: Parameters<typeof speechErrorMessage>[0]) {
    this.active = false;
    clearTimeout(this.timer);
    this.set({ isListening: false, partialText: '', error: speechErrorMessage(kind) });
  }

  private schedule(ms: number) {
    clearTimeout(this.timer);
    this.timer = setTimeout(() => this.run(), ms);
  }

  private run() {
    if (!this.active) return;
    // A fresh recognizer per run: Chrome sometimes wedges one that already ended.
    if (this.rec) {
      this.rec.onresult = this.rec.onerror = this.rec.onend = null;
    }
    let r: SpeechRecognitionLike;
    try {
      r = new this.Ctor();
    } catch {
      return this.fail('other');
    }
    this.rec = r;
    this.gotResult = false;
    r.continuous = true;
    r.interimResults = true;
    r.lang = this.lang;
    r.maxAlternatives = 1;
    r.onresult = (e) => {
      this.gotResult = true;
      this.emptyRuns = 0;
      let interim = '';
      const finals: string[] = [];
      for (let i = e.resultIndex; i < e.results.length; i++) {
        const res = e.results[i];
        const text = res?.[0]?.transcript.trim() ?? '';
        if (!text) continue;
        if (res?.isFinal) finals.push(text);
        else interim += (interim ? ' ' : '') + text;
      }
      this.set({ sentences: finals.length ? [...this._state.sentences, ...finals] : this._state.sentences, partialText: interim });
    };
    r.onerror = (e) => {
      const kind = classifySpeechError(e.error);
      if (kind === 'transient') return; // `end` follows and restarts
      if (kind === 'other') {
        // Android restarts after a pause on a non-fatal error; do the same via `end`.
        this.emptyRuns += 5;
        return;
      }
      if (kind === 'network' && typeof navigator !== 'undefined' && navigator.onLine) {
        // Chrome reports `network` for flaky connections too: retry a few times before giving up.
        this.emptyRuns += 8;
        if (this.emptyRuns < MAX_EMPTY_RUNS) return;
      }
      this.fail(kind);
    };
    r.onend = () => {
      if (!this.active) return;
      this.set({ partialText: '' });
      if (!this.gotResult) this.emptyRuns += 1;
      if (this.emptyRuns >= MAX_EMPTY_RUNS) return this.fail('other');
      this.schedule(this.gotResult ? RESTART_MS : ERROR_RESTART_MS);
    };
    try {
      r.start();
    } catch {
      this.emptyRuns += 3;
      this.schedule(ERROR_RESTART_MS);
    }
  }
}
