/** Notes hidden from the margin until the page is reloaded (Android: until the app restarts). */
import { createStore, useStore } from '../stores/createStore';

export const marginHidden = createStore<{ ids: ReadonlySet<string> }>({ ids: new Set() });

export const hideFromMargin = (id: string) => marginHidden.set((s) => ({ ids: new Set([...s.ids, id]) }));
export const showHiddenMargin = () => marginHidden.set({ ids: new Set() });
export const useHiddenMargin = () => useStore(marginHidden, (s) => s.ids);
