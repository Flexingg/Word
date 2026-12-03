import { useRef, useSyncExternalStore } from 'react';

/**
 * A tiny external store (no dependency): `get`, `set(patch)` and `subscribe`. Use `useStore` in components.
 * State is replaced immutably on every `set`, so selectors can use reference equality.
 */
export interface Store<S> {
  get(): S;
  /** Shallow-merges the patch (or the function's result) into the state and notifies subscribers. */
  set(patch: Partial<S> | ((s: S) => Partial<S>)): void;
  subscribe(listener: () => void): () => void;
}

export function createStore<S extends object>(initial: S): Store<S> {
  let state = initial;
  const listeners = new Set<() => void>();
  return {
    get: () => state,
    set(patch) {
      const next = typeof patch === 'function' ? patch(state) : patch;
      state = { ...state, ...next };
      for (const l of [...listeners]) l();
    },
    subscribe(l) {
      listeners.add(l);
      return () => void listeners.delete(l);
    },
  };
}

/**
 * Subscribe a component to a slice of a store. The selector must return a primitive or a stable reference
 * (a field of the state); to select a derived object pass `isEqual` (e.g. `shallowEqual`).
 */
export function useStore<S, T = S>(
  store: Pick<Store<S>, 'get' | 'subscribe'>,
  selector: (s: S) => T = (s) => s as unknown as T,
  isEqual: (a: T, b: T) => boolean = Object.is,
): T {
  const last = useRef<{ state: S; value: T } | null>(null);
  const getSnapshot = () => {
    const state = store.get();
    const prev = last.current;
    if (prev && prev.state === state) return prev.value;
    const value = selector(state);
    if (prev && isEqual(prev.value, value)) {
      last.current = { state, value: prev.value };
      return prev.value;
    }
    last.current = { state, value };
    return value;
  };
  return useSyncExternalStore(store.subscribe, getSnapshot, getSnapshot);
}

export function shallowEqual<T>(a: T, b: T): boolean {
  if (Object.is(a, b)) return true;
  if (typeof a !== 'object' || typeof b !== 'object' || a === null || b === null) return false;
  const ka = Object.keys(a);
  const kb = Object.keys(b);
  return ka.length === kb.length && ka.every((k) => Object.is((a as Record<string, unknown>)[k], (b as Record<string, unknown>)[k]));
}
