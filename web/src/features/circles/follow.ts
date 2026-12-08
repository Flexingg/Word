/** Follow-me and circle-layer state that must survive route changes (per tab). */
import { createStore } from '../../lib/stores';

export interface StudyRef {
  cid: string;
  sid: string;
}

const KEY = 'word.circles.follow';
const LAYER_KEY = 'word.circles.layer';

function read<T>(key: string, fallback: T, storage: Storage | undefined): T {
  try {
    const raw = storage?.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}
const ss = (): Storage | undefined => (typeof sessionStorage === 'undefined' ? undefined : sessionStorage);
const ls = (): Storage | undefined => (typeof localStorage === 'undefined' ? undefined : localStorage);

interface FollowState {
  leading: StudyRef | null;
  following: StudyRef | null;
  /** The follower stepped away from the leader (no automatic jumps until "Back to leader"). */
  away: boolean;
  /** Circle whose members' highlights are shown in the reader, or null. */
  layer: string | null;
}

const saved = read<Pick<FollowState, 'leading' | 'following'>>(KEY, { leading: null, following: null }, ss());
export const followStore = createStore<FollowState>({ ...saved, away: false, layer: read<string | null>(LAYER_KEY, null, ls()) });

function persist() {
  const { leading, following, layer } = followStore.get();
  try {
    ss()?.setItem(KEY, JSON.stringify({ leading, following }));
    if (layer) ls()?.setItem(LAYER_KEY, JSON.stringify(layer));
    else ls()?.removeItem(LAYER_KEY);
  } catch {
    /* ignore */
  }
}

export const startLeading = (r: StudyRef) => {
  followStore.set({ leading: r, following: null });
  persist();
};
export const stopLeading = () => {
  followStore.set({ leading: null });
  persist();
};
export const startFollowing = (r: StudyRef) => {
  followStore.set({ following: r, leading: null, away: false });
  persist();
};
export const stopFollowing = () => {
  followStore.set({ following: null, away: false });
  persist();
};
export const setAway = (away: boolean) => followStore.set({ away });
export const setLayerCircle = (cid: string | null) => {
  followStore.set({ layer: cid });
  persist();
};
