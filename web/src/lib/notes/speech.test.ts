import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LiveTranscriber, type SpeechRecognitionLike, type SpeechResultEvent } from './speech';

let instances: Fake[] = [];
class Fake implements SpeechRecognitionLike {
  continuous = false;
  interimResults = false;
  lang = '';
  onresult: ((e: SpeechResultEvent) => void) | null = null;
  onerror: ((e: { error: string }) => void) | null = null;
  onend: (() => void) | null = null;
  started = 0;
  constructor() {
    instances.push(this);
  }
  start() {
    this.started++;
  }
  stop() {
    this.onend?.();
  }
  abort() {}
  emit(parts: [string, boolean][], resultIndex = 0) {
    const results = parts.map(([t, f]) => Object.assign([{ transcript: t }], { isFinal: f }));
    this.onresult?.({ resultIndex, results });
  }
}
const last = () => instances[instances.length - 1]!;

beforeEach(() => {
  instances = [];
  vi.useFakeTimers();
});
afterEach(() => vi.useRealTimers());

describe('LiveTranscriber', () => {
  it('configures continuous interim recognition and collects finals/partials', () => {
    const t = new LiveTranscriber(Fake, 'en-US');
    t.start();
    const r = last();
    expect([r.continuous, r.interimResults, r.lang]).toEqual([true, true, 'en-US']);
    r.emit([['In the beginning', false]]);
    expect(t.state.partialText).toBe('In the beginning');
    r.emit([['In the beginning God', true], ['created', false]]);
    expect(t.state.sentences).toEqual(['In the beginning God']);
    expect(t.state.partialText).toBe('created');
  });
  it('restarts after the browser ends the session while active', () => {
    const t = new LiveTranscriber(Fake, 'en-US');
    t.start();
    last().emit([['hello', true]]);
    last().onend?.();
    vi.advanceTimersByTime(400);
    expect(instances).toHaveLength(2);
    expect(t.state.isListening).toBe(true);
    expect(t.state.sentences).toEqual(['hello']);
  });
  it('does not restart after stop and keeps sentences', () => {
    const t = new LiveTranscriber(Fake, 'en-US');
    t.start();
    last().emit([['x', true]]);
    t.stop();
    vi.advanceTimersByTime(5000);
    expect(instances).toHaveLength(1);
    expect(t.state).toMatchObject({ isListening: false, sentences: ['x'] });
  });
  it('stops with a message when the mic is blocked', () => {
    const t = new LiveTranscriber(Fake, 'en-US');
    t.start();
    last().onerror?.({ error: 'not-allowed' });
    last().onend?.();
    vi.advanceTimersByTime(5000);
    expect(instances).toHaveLength(1);
    expect(t.state.isListening).toBe(false);
    expect(t.state.error).toMatch(/Microphone access is blocked/);
  });
  it('ignores no-speech and keeps going', () => {
    const t = new LiveTranscriber(Fake, 'en-US');
    t.start();
    last().onerror?.({ error: 'no-speech' });
    last().onend?.();
    vi.advanceTimersByTime(1200);
    expect(instances).toHaveLength(2);
    expect(t.state.error).toBeNull();
  });
  it('gives up after endless silent restarts', () => {
    const t = new LiveTranscriber(Fake, 'en-US');
    t.start();
    for (let i = 0; i < 40 && t.state.isListening; i++) {
      last().onend?.();
      vi.advanceTimersByTime(1100);
    }
    expect(t.state.isListening).toBe(false);
    expect(t.state.error).not.toBeNull();
  });
  it('clear and removeSentence', () => {
    const t = new LiveTranscriber(Fake, 'en-US');
    t.start();
    last().emit([['a', true], ['b', true]]);
    t.removeSentence(0);
    expect(t.state.sentences).toEqual(['b']);
    t.clear();
    expect(t.state.sentences).toEqual([]);
  });
});
