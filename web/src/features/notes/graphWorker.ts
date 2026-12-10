/// <reference lib="webworker" />
/** Runs the force layout off the main thread and streams positions back (~12 ms of steps per message). */
import { ForceLayout, type GraphEdge } from '../../lib/notes/wikiGraph';

export interface LayoutRequest {
  count: number;
  /** Flat `[a0, b0, a1, b1, ...]`. */
  pairs: Int32Array;
  /** Settle in one go (reduced motion): a single message with the final positions. */
  reduced: boolean;
}
export interface LayoutResult {
  token: number;
  x: Float32Array;
  y: Float32Array;
  done: boolean;
}

let token = 0;

self.onmessage = (e: MessageEvent<LayoutRequest>) => {
  const mine = ++token;
  const { count, pairs, reduced } = e.data;
  const edges: GraphEdge[] = [];
  for (let i = 0; i + 1 < pairs.length; i += 2) edges.push({ a: pairs[i]!, b: pairs[i + 1]!, kind: 'link' });
  const layout = new ForceLayout(count, edges);
  const post = (done: boolean) => {
    const x = layout.x.slice();
    const y = layout.y.slice();
    (self as unknown as Worker).postMessage({ token: mine, x, y, done } satisfies LayoutResult, [x.buffer, y.buffer]);
  };
  if (reduced) {
    layout.settle();
    post(true);
    return;
  }
  const tick = () => {
    if (mine !== token) return;
    const t = performance.now();
    while (!layout.settled && performance.now() - t < 12) layout.step();
    post(layout.settled);
    if (!layout.settled) setTimeout(tick, 0);
  };
  tick();
};
