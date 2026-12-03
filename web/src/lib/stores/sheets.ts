/**
 * Global bottom sheets. Any code (a feature, a store, an event handler) can open one; the shell's `<SheetHost/>`
 * renders them with the shared `Sheet` primitive, so features never touch shared files to add a sheet.
 *
 *     const id = openSheet({ title: 'H430 · elohim', content: <LexiconSheet strongs="H430" /> });
 *     closeSheet(id);
 *
 * `content` may be any React node (lazy components welcome: wrap them in your own Suspense). Sheets stack; closing
 * the top one (swipe down, Escape, backdrop) calls `onClose`.
 */
import type { ReactNode } from 'react';
import { createStore, useStore } from './createStore';

export interface SheetSpec {
  /** Stable id: opening a sheet with an existing id replaces it. Generated when omitted. */
  id?: string;
  title?: ReactNode;
  content: ReactNode;
  /** `auto` fits the content (max 85% of the viewport), `full` takes nearly the whole viewport. */
  size?: 'auto' | 'full';
  onClose?: () => void;
}

export interface OpenSheet extends SheetSpec {
  id: string;
}

export const sheetsStore = createStore<{ sheets: OpenSheet[] }>({ sheets: [] });

let counter = 0;

export function openSheet(spec: SheetSpec): string {
  const id = spec.id ?? `sheet-${++counter}`;
  sheetsStore.set((s) => ({ sheets: [...s.sheets.filter((x) => x.id !== id), { ...spec, id }] }));
  return id;
}

export function closeSheet(id?: string): void {
  const { sheets } = sheetsStore.get();
  const target = id ? sheets.find((s) => s.id === id) : sheets[sheets.length - 1];
  if (!target) return;
  sheetsStore.set({ sheets: sheets.filter((s) => s !== target) });
  target.onClose?.();
}

export function useSheets(): OpenSheet[] {
  return useStore(sheetsStore, (s) => s.sheets);
}
