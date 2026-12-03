import type { Plugin } from 'vite';

/** Emits `sw.js` (app shell precache + runtime caching) into the build output. */
export function pwaPlugin(): Plugin;
