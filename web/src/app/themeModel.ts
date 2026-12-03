import type { ThemeMode } from '../data/schema';

export type ResolvedTheme = 'light' | 'dark' | 'amoled';

export function resolveTheme(mode: ThemeMode, prefersLight: boolean): ResolvedTheme {
  if (mode === 'system') return prefersLight ? 'light' : 'dark';
  return mode;
}
