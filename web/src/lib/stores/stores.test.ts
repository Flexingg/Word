import { describe, expect, it, vi } from 'vitest';
import { createStore, shallowEqual } from './createStore';
import { createPlayerStore } from './player';
import { closeSheet, openSheet, sheetsStore } from './sheets';
import { dismissToast, toast, toastStore } from './toast';

describe('createStore', () => {
  it('merges patches and notifies subscribers', () => {
    const s = createStore({ a: 1, b: 2 });
    const l = vi.fn();
    const off = s.subscribe(l);
    s.set({ a: 5 });
    s.set((x) => ({ b: x.a + 1 }));
    expect(s.get()).toEqual({ a: 5, b: 6 });
    expect(l).toHaveBeenCalledTimes(2);
    off();
    s.set({ a: 0 });
    expect(l).toHaveBeenCalledTimes(2);
  });
  it('shallowEqual compares one level deep', () => {
    expect(shallowEqual({ a: 1 }, { a: 1 })).toBe(true);
    expect(shallowEqual({ a: [1] }, { a: [1] })).toBe(false);
  });
});

describe('player store (stub engine)', () => {
  it('records the requested chapter and verse without sound', () => {
    const p = createPlayerStore();
    expect(p.get().status).toBe('idle');
    p.play({ book: 43, chapter: 3 }, 16);
    expect(p.get().chapter).toEqual({ book: 43, chapter: 3 });
    expect(p.get().verse).toBe(16);
    expect(p.get().playing).toBe(false);
    expect(p.hasEngine).toBe(false);
  });
  it('replays a pending play() when the engine registers and derives playing from status', () => {
    const p = createPlayerStore();
    p.play({ book: 1, chapter: 1 });
    const played: unknown[] = [];
    p.registerEngine((api) => ({
      play: (item) => {
        played.push(item);
        api.set({ chapter: item, status: 'playing' });
      },
      resume: () => undefined,
      pause: () => api.set({ status: 'paused' }),
      stop: () => undefined,
      seekToMs: () => undefined,
      seekToVerse: () => undefined,
      setSpeed: () => undefined,
      next: () => undefined,
      previous: () => undefined,
    }));
    expect(played).toEqual([{ book: 1, chapter: 1 }]);
    expect(p.get().playing).toBe(true);
    p.toggle();
    expect(p.get()).toMatchObject({ status: 'paused', playing: false });
    expect(p.hasEngine).toBe(true);
  });
  it('manages the queue and clamps speed', () => {
    const p = createPlayerStore();
    p.enqueue([{ book: 43, chapter: 1 }, { book: 43, chapter: 2 }]);
    expect(p.get().queue).toHaveLength(2);
    p.enqueue([{ book: 43, chapter: 3 }], true);
    expect(p.get().chapter).toEqual({ book: 43, chapter: 1 });
    expect(p.get().queue).toEqual([{ book: 43, chapter: 2 }, { book: 43, chapter: 3 }]);
    p.setSpeed(9);
    expect(p.get().speed).toBe(2.5);
    p.clearQueue();
    expect(p.get().queue).toEqual([]);
  });
});

describe('sheets and toasts', () => {
  it('opens, replaces by id, and closes the top sheet with onClose', () => {
    const onClose = vi.fn();
    openSheet({ id: 'a', content: 'A' });
    openSheet({ id: 'b', content: 'B', onClose });
    openSheet({ id: 'a', content: 'A2' });
    expect(sheetsStore.get().sheets.map((s) => s.id)).toEqual(['b', 'a']);
    closeSheet('b');
    expect(onClose).toHaveBeenCalledOnce();
    closeSheet();
    expect(sheetsStore.get().sheets).toEqual([]);
  });
  it('keeps at most three toasts and can dismiss', () => {
    vi.useFakeTimers();
    const ids = [1, 2, 3, 4].map((i) => toast(`m${i}`, { duration: 0 }));
    expect(toastStore.get().toasts.map((t) => t.message)).toEqual(['m2', 'm3', 'm4']);
    dismissToast(ids[3]!);
    expect(toastStore.get().toasts).toHaveLength(2);
    toast('auto', { duration: 100 });
    vi.advanceTimersByTime(150);
    expect(toastStore.get().toasts.map((t) => t.message)).toEqual(['m2', 'm3']);
    vi.useRealTimers();
  });
});
