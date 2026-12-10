/** The in-app reminder banners currently on screen (a tiny store; `RemindersHost` renders it). */
import { createStore, useStore } from '../stores/createStore';
import type { DueReminder } from './due';

export const bannerStore = createStore<{ items: DueReminder[] }>({ items: [] });

export const showBanner = (r: DueReminder): void => bannerStore.set((s) => (s.items.some((x) => x.key === r.key) ? s : { items: [...s.items, r].slice(-3) }));
export const dismissBanner = (key: string): void => bannerStore.set((s) => ({ items: s.items.filter((x) => x.key !== key) }));
export const useBanners = (): DueReminder[] => useStore(bannerStore, (s) => s.items);
