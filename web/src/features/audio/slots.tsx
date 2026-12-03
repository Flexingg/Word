/**
 * Global audio slot (loaded by the shell at start-up): the mini player above the nav island, and the place where the
 * audio feature installs its playback engine:
 *
 *     import { registerPlayerEngine } from '../../lib/stores';
 *     registerPlayerEngine((api) => ({ play(item) { ... api.set({ status: 'playing', chapter: item }) }, ... }));
 *
 * The default export is rendered inside <MiniPlayerSlot/>; return null when nothing is loaded.
 */
export default function MiniPlayer() {
  return null;
}
