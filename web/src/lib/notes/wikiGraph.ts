/**
 * The wiki as a graph for the graph view (port of Android `WikiGraph` + `ForceLayout`): notes, topics and tags are
 * nodes, links / tag membership / verse references are edges. Built from a `WikiIndex`; pure so it is tested without a
 * screen and runs in a worker.
 */
import { key } from './wikiSyntax';
import type { WikiIndex, WikiNote } from './wikiIndex';

export type NodeKind = 'note' | 'topic' | 'tag' | 'book';
export type EdgeKind = 'link' | 'tag' | 'verse';

/** `ref` is what the node stands for: a note id, topic key, tag key or book id. */
export interface GraphNode {
  id: string;
  kind: NodeKind;
  label: string;
  ref: string;
  degree: number;
}

/** An undirected edge between node indices `a` and `b`. */
export interface GraphEdge {
  a: number;
  b: number;
  kind: EdgeKind;
}

export class WikiGraph {
  private adj: Int32Array[] | undefined;

  constructor(
    readonly nodes: GraphNode[],
    readonly edges: GraphEdge[],
  ) {}

  neighbours(node: number): Int32Array {
    if (!this.adj) {
      const lists: number[][] = this.nodes.map(() => []);
      for (const e of this.edges) {
        lists[e.a]!.push(e.b);
        lists[e.b]!.push(e.a);
      }
      this.adj = lists.map((l) => Int32Array.from(l));
    }
    return this.adj[node]!;
  }

  indexOf(id: string): number {
    return this.nodes.findIndex((n) => n.id === id);
  }

  /** The graph within `depth` hops of `centerId` (1 or 2 in the UI); empty when the node does not exist. */
  local(centerId: string, depth: number): WikiGraph {
    const start = this.indexOf(centerId);
    if (start < 0) return new WikiGraph([], []);
    const dist = new Map<number, number>([[start, 0]]);
    let frontier = [start];
    for (let d = 1; d <= depth; d++) {
      const next: number[] = [];
      for (const n of frontier) for (const m of this.neighbours(n)) if (!dist.has(m)) (dist.set(m, d), next.push(m));
      frontier = next;
    }
    const keep = [...dist.keys()].sort((x, y) => x - y);
    const remap = new Map(keep.map((old, i) => [old, i]));
    const kept: GraphEdge[] = this.edges
      .filter((e) => remap.has(e.a) && remap.has(e.b))
      .map((e) => ({ a: remap.get(e.a)!, b: remap.get(e.b)!, kind: e.kind }));
    const degree = new Array<number>(keep.length).fill(0);
    for (const e of kept) (degree[e.a]!++, degree[e.b]!++);
    return new WikiGraph(
      keep.map((old, i) => ({ ...this.nodes[old]!, degree: degree[i]! })),
      kept,
    );
  }

  /**
   * `includeBooks` adds one node per Bible book that notes link verses in; `includeOrphans` keeps notes (and tags) that
   * connect to nothing.
   */
  static build(index: WikiIndex, bookName: (book: number) => string, includeBooks = false, includeOrphans = false): WikiGraph {
    const ids = new Map<string, number>();
    const kinds: NodeKind[] = [];
    const labels: string[] = [];
    const refs: string[] = [];
    const node = (id: string, kind: NodeKind, label: string, ref: string): number => {
      const have = ids.get(id);
      if (have !== undefined) return have;
      kinds.push(kind);
      labels.push(label);
      refs.push(ref);
      ids.set(id, ids.size);
      return ids.size - 1;
    };
    const seen = new Set<string>();
    const edges: GraphEdge[] = [];
    const edge = (a: number, b: number, kind: EdgeKind) => {
      if (a === b) return;
      const k = `${Math.min(a, b)}:${Math.max(a, b)}:${kind}`;
      if (!seen.has(k)) (seen.add(k), edges.push({ a, b, kind }));
    };
    const noteNode = new Map<string, number>();
    const noteIndex = (id: string): number => {
      let i = noteNode.get(id);
      if (i === undefined) {
        const n = index.note(id)!;
        i = node(`n:${id}`, 'note', noteLabel(n), id);
        noteNode.set(id, i);
      }
      return i;
    };
    for (const n of index.notes) {
      const from = noteIndex(n.id);
      for (const o of index.outgoing(n.id)) {
        const t = o.target;
        if (t.k === 'note') edge(from, noteIndex(t.id), 'link');
        else if (t.k === 'topic') edge(from, node(`t:${t.key}`, 'topic', index.topic(t.key)?.name ?? t.key, t.key), 'link');
      }
      for (const tag of index.tagsOf(n.id)) edge(from, node(`g:${key(tag)}`, 'tag', `#${tag}`, key(tag)), 'tag');
      if (includeBooks) for (const book of index.booksOf(n.id)) edge(from, node(`b:${book}`, 'book', bookName(book), String(book)), 'verse');
    }
    const degree = new Array<number>(ids.size).fill(0);
    for (const e of edges) (degree[e.a]!++, degree[e.b]!++);
    const idList = [...ids.keys()];
    const all: GraphNode[] = idList.map((id, i) => ({ id, kind: kinds[i]!, label: labels[i]!, ref: refs[i]!, degree: degree[i]! }));
    if (includeOrphans) return new WikiGraph(all, edges);
    const keep = all.map((_, i) => i).filter((i) => degree[i]! > 0);
    const remap = new Map(keep.map((old, i) => [old, i]));
    return new WikiGraph(
      keep.map((i) => all[i]!),
      edges.map((e) => ({ a: remap.get(e.a)!, b: remap.get(e.b)!, kind: e.kind })),
    );
  }
}

function noteLabel(n: WikiNote): string {
  const t = n.title.trim();
  if (t) return t;
  for (const line of n.body.split('\n')) {
    const s = line.trim().replace(/^[# ]+/, '');
    if (s) return s.slice(0, 24);
  }
  return 'Untitled';
}

const GOLDEN_ANGLE = 2.3999632;
const MIN_ALPHA = 0.02;
const COOLING = 0.985;
const DAMPING = 0.6;
const SPRING = 0.12;
const GRAVITY = 0.01;
const REPULSION = 0.25;

/**
 * Force-directed layout that runs a step at a time. Nodes repel (only those within a cut-off, found through a spatial
 * grid so thousands of nodes stay cheap), edges pull toward a rest length, a weak gravity keeps components together, and
 * the whole thing cools until `settled` or `maxIterations`. Starts from a deterministic spiral, so the same graph always
 * lays out the same way.
 */
export class ForceLayout {
  readonly x: Float32Array;
  readonly y: Float32Array;
  private readonly vx: Float32Array;
  private readonly vy: Float32Array;
  private readonly fx: Float32Array;
  private readonly fy: Float32Array;
  private readonly grid = new Map<number, number[]>();
  private alpha = 1;
  iteration = 0;

  constructor(
    private readonly count: number,
    private readonly edges: readonly GraphEdge[],
    readonly maxIterations = 300,
    private readonly spacing = 70,
  ) {
    this.x = new Float32Array(count);
    this.y = new Float32Array(count);
    this.vx = new Float32Array(count);
    this.vy = new Float32Array(count);
    this.fx = new Float32Array(count);
    this.fy = new Float32Array(count);
    for (let i = 0; i < count; i++) {
      const angle = i * GOLDEN_ANGLE;
      const r = spacing * 0.8 * Math.sqrt(i + 1);
      this.x[i] = Math.cos(angle) * r;
      this.y[i] = Math.sin(angle) * r;
    }
  }

  get settled(): boolean {
    return this.iteration >= this.maxIterations || this.alpha < MIN_ALPHA;
  }

  /** Runs one iteration; does nothing once settled. */
  step(): void {
    if (this.settled) return;
    const { x, y, vx, vy, fx, fy, spacing } = this;
    fx.fill(0);
    fy.fill(0);
    this.repel();
    for (const e of this.edges) {
      const dx = x[e.b]! - x[e.a]!;
      const dy = y[e.b]! - y[e.a]!;
      const d = Math.max(Math.hypot(dx, dy), 0.01);
      const pull = ((d - spacing) * SPRING) / d;
      fx[e.a]! += dx * pull;
      fy[e.a]! += dy * pull;
      fx[e.b]! -= dx * pull;
      fy[e.b]! -= dy * pull;
    }
    const maxMove = spacing * 0.4;
    const clamp = (v: number) => Math.min(Math.max(v, -maxMove), maxMove);
    for (let i = 0; i < this.count; i++) {
      fx[i]! -= x[i]! * GRAVITY;
      fy[i]! -= y[i]! * GRAVITY;
      vx[i] = clamp((vx[i]! + fx[i]!) * DAMPING);
      vy[i] = clamp((vy[i]! + fy[i]!) * DAMPING);
      x[i]! += vx[i]! * this.alpha;
      y[i]! += vy[i]! * this.alpha;
    }
    this.alpha *= COOLING;
    this.iteration++;
  }

  /** Runs to rest (at most `maxIterations` steps). */
  settle(): void {
    while (!this.settled) this.step();
  }

  private repel(): void {
    const { x, y, fx, fy, spacing, grid } = this;
    const cutoff = spacing * 3;
    for (const l of grid.values()) l.length = 0;
    for (let i = 0; i < this.count; i++) {
      const k = cellKey(Math.floor(x[i]! / cutoff), Math.floor(y[i]! / cutoff));
      const b = grid.get(k);
      if (b) b.push(i);
      else grid.set(k, [i]);
    }
    for (let i = 0; i < this.count; i++) {
      const cx = Math.floor(x[i]! / cutoff);
      const cy = Math.floor(y[i]! / cutoff);
      for (let gx = cx - 1; gx <= cx + 1; gx++) {
        for (let gy = cy - 1; gy <= cy + 1; gy++) {
          const bucket = grid.get(cellKey(gx, gy));
          if (!bucket) continue;
          for (const j of bucket) {
            if (j <= i) continue;
            let dx = x[i]! - x[j]!;
            let dy = y[i]! - y[j]!;
            let d2 = dx * dx + dy * dy;
            if (d2 > cutoff * cutoff) continue;
            if (d2 < 0.01) {
              dx = (i - j) * 0.1;
              dy = 0.1;
              d2 = dx * dx + dy * dy;
            }
            const d = Math.sqrt(d2);
            const push = (spacing * spacing * REPULSION) / d2;
            fx[i]! += (dx / d) * push;
            fy[i]! += (dy / d) * push;
            fx[j]! -= (dx / d) * push;
            fy[j]! -= (dy / d) * push;
          }
        }
      }
    }
  }
}

// Cell coordinates stay far below 2^20 (the layout is bounded by gravity), so a plain integer key is collision free.
const cellKey = (cx: number, cy: number): number => (cx + 1048576) * 2097152 + (cy + 1048576);
