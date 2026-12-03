/**
 * Toasts: `toast('Saved')`, `toast('Could not save', { kind: 'error' })`. Rendered by the shell's `<ToastHost/>`.
 */
import { createStore, useStore } from './createStore';

export type ToastKind = 'info' | 'success' | 'error';

export interface ToastItem {
  id: number;
  message: string;
  kind: ToastKind;
  /** Optional action button (e.g. Undo). */
  action?: { label: string; onClick: () => void };
}

export interface ToastOptions {
  kind?: ToastKind;
  /** ms before it disappears; 0 keeps it until dismissed. Default 4000. */
  duration?: number;
  action?: ToastItem['action'];
}

export const toastStore = createStore<{ toasts: ToastItem[] }>({ toasts: [] });

let counter = 0;

export function dismissToast(id: number): void {
  toastStore.set((s) => ({ toasts: s.toasts.filter((t) => t.id !== id) }));
}

export function toast(message: string, opts: ToastOptions = {}): number {
  const id = ++counter;
  const item: ToastItem = { id, message, kind: opts.kind ?? 'info', ...(opts.action ? { action: opts.action } : {}) };
  toastStore.set((s) => ({ toasts: [...s.toasts.slice(-2), item] }));
  const duration = opts.duration ?? 4000;
  if (duration > 0) setTimeout(() => dismissToast(id), duration);
  return id;
}

export function useToasts(): ToastItem[] {
  return useStore(toastStore, (s) => s.toasts);
}
