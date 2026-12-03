import { useEffect } from 'react';
import { settingsStore } from '../data/settings';
import type { ThemeMode } from '../data/schema';
import { useStore } from '../lib/stores/createStore';
import { resolveTheme, type ResolvedTheme } from './themeModel';

export { resolveTheme, type ResolvedTheme } from './themeModel';

const THEME_COLOR: Record<ResolvedTheme, string> = { light: '#fbf8f1', dark: '#141311', amoled: '#000000' };

/** Writes the theme to <html>: data-theme, data-reduce-* and the browser chrome colour. */
export function applyTheme(mode: ThemeMode, opts: { reduceTransparency: boolean; reduceMotion: boolean }): ResolvedTheme {
  const prefersLight = typeof matchMedia === 'function' && matchMedia('(prefers-color-scheme: light)').matches;
  const resolved = resolveTheme(mode, prefersLight);
  const root = document.documentElement;
  root.dataset.theme = resolved;
  root.dataset.reduceTransparency = String(opts.reduceTransparency);
  root.dataset.reduceMotion = String(opts.reduceMotion);
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', THEME_COLOR[resolved]);
  return resolved;
}

/** Keeps <html> in sync with the appearance settings and the OS colour scheme. Rendered once by the app. */
export function ThemeSync() {
  const appearance = useStore(settingsStore, (s) => s.settings.appearance);
  useEffect(() => {
    const apply = () => applyTheme(appearance.theme, appearance);
    apply();
    if (appearance.theme !== 'system' || typeof matchMedia !== 'function') return;
    const mq = matchMedia('(prefers-color-scheme: light)');
    mq.addEventListener('change', apply);
    return () => mq.removeEventListener('change', apply);
  }, [appearance]);
  return null;
}
