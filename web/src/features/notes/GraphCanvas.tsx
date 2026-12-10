import { useEffect, useMemo, useRef, useState } from 'react';
import { Button } from '../../ui';
import type { EdgeKind, GraphNode, NodeKind, WikiGraph } from '../../lib/notes/wikiGraph';
import { ForceLayout } from '../../lib/notes/wikiGraph';
import type { LayoutRequest, LayoutResult } from './graphWorker';
import s from './notes.module.css';

const MIN_SCALE = 0.05;
const MAX_SCALE = 5;

export const NODE_COLOR: Record<NodeKind, string> = { note: '--primary', topic: '--tertiary', tag: '--hl-green', book: '--text-muted' };
const EDGE_COLOR: Record<EdgeKind, string> = { link: '--text-muted', tag: '--hl-green', verse: '--text-muted' };
export const KIND_NAME: Record<NodeKind, string> = { note: 'Note', topic: 'Topic', tag: 'Tag', book: 'Book' };

const reducedMotion = () =>
  (typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches) || document.documentElement.dataset.reduceMotion === 'true';

interface Positions {
  x: Float32Array;
  y: Float32Array;
}

/** Lays the graph out in a worker (main-thread fallback) and returns the latest positions. */
function useLayout(graph: WikiGraph): { pos: Positions | null; done: boolean } {
  const [state, setState] = useState<{ graph: WikiGraph; pos: Positions | null; done: boolean }>({ graph, pos: null, done: false });
  useEffect(() => {
    let live = true;
    const reduced = reducedMotion();
    const count = graph.nodes.length;
    const pairs = new Int32Array(graph.edges.length * 2);
    graph.edges.forEach((e, i) => {
      pairs[i * 2] = e.a;
      pairs[i * 2 + 1] = e.b;
    });
    setState({ graph, pos: null, done: false });
    const fallback = () => {
      const timer = setTimeout(() => {
        const l = new ForceLayout(count, graph.edges);
        l.settle();
        if (live) setState({ graph, pos: { x: l.x, y: l.y }, done: true });
      }, 0);
      return () => clearTimeout(timer);
    };
    let worker: Worker | undefined;
    let cancelFallback: (() => void) | undefined;
    if (typeof Worker === 'undefined') cancelFallback = fallback();
    else {
      try {
        worker = new Worker(new URL('./graphWorker.ts', import.meta.url), { type: 'module' });
        let token = 0;
        worker.onmessage = (e: MessageEvent<LayoutResult>) => {
          if (!live) return;
          token = e.data.token;
          setState({ graph, pos: { x: e.data.x, y: e.data.y }, done: e.data.done });
        };
        worker.onerror = () => {
          worker?.terminate();
          worker = undefined;
          if (live && token === 0) cancelFallback = fallback();
        };
        worker.postMessage({ count, pairs, reduced } satisfies LayoutRequest, [pairs.buffer]);
      } catch {
        cancelFallback = fallback();
      }
    }
    return () => {
      live = false;
      worker?.terminate();
      cancelFallback?.();
    };
  }, [graph]);
  return state.graph === graph ? { pos: state.pos, done: state.done } : { pos: null, done: false };
}

interface View {
  scale: number;
  px: number;
  py: number;
}

/** Force-directed graph on a canvas: drag pans, wheel / pinch zooms, tap selects, tap again (or Open) navigates. */
export function GraphCanvas({ graph, centerId, onOpen }: { graph: WikiGraph; centerId?: string | undefined; onOpen: (n: GraphNode) => void }) {
  const { pos, done } = useLayout(graph);
  const box = useRef<HTMLDivElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const view = useRef<View>({ scale: 1, px: 0, py: 0 });
  const touched = useRef(false); // the user moved the view: stop auto-fitting
  const selectedRef = useRef(-1);
  const [selected, setSelected] = useState(-1);
  const raf = useRef(0);
  const posRef = useRef<Positions | null>(null);
  const size = useRef({ w: 0, h: 0, dpr: 1 });
  const colors = useRef<Record<string, string>>({});

  const radius = (i: number) => 5 + Math.sqrt(graph.nodes[i]!.degree) * 1.6;
  const labelOrder = useMemo(() => graph.nodes.map((_, i) => i).sort((a, b) => graph.nodes[b]!.degree - graph.nodes[a]!.degree), [graph]);
  const highlighted = useMemo(() => {
    if (selected < 0 || selected >= graph.nodes.length) return null;
    return new Set<number>([selected, ...graph.neighbours(selected)]);
  }, [graph, selected]);

  const draw = useRef(() => {});
  draw.current = () => {
    const cv = canvas.current;
    const p = posRef.current;
    if (!cv) return;
    const ctx = cv.getContext('2d');
    if (!ctx) return;
    const { w, h, dpr } = size.current;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, w, h);
    if (!p) return;
    const { scale, px, py } = view.current;
    const cx = w / 2 + px;
    const cy = h / 2 + py;
    const sel = selectedRef.current;
    const dim = sel >= 0 && highlighted !== null;
    const col = (name: string) => colors.current[name] ?? '#888';
    const X = (i: number) => cx + p.x[i]! * scale;
    const Y = (i: number) => cy + p.y[i]! * scale;
    ctx.lineWidth = 1;
    for (const kind of ['link', 'tag', 'verse'] as EdgeKind[]) {
      ctx.strokeStyle = col(EDGE_COLOR[kind]);
      for (const lit of [false, true]) {
        ctx.globalAlpha = lit ? 0.85 : dim ? 0.08 : 0.4;
        ctx.lineWidth = lit ? 2 : 1;
        ctx.beginPath();
        for (const e of graph.edges) {
          if (e.kind !== kind) continue;
          const isLit = dim && (e.a === sel || e.b === sel);
          if (isLit !== lit) continue;
          ctx.moveTo(X(e.a), Y(e.a));
          ctx.lineTo(X(e.b), Y(e.b));
        }
        ctx.stroke();
      }
    }
    const rs = Math.min(Math.max(scale, 0.6), 1.6);
    for (let i = 0; i < graph.nodes.length; i++) {
      const n = graph.nodes[i]!;
      const x = X(i);
      const y = Y(i);
      if (x < -30 || y < -30 || x > w + 30 || y > h + 30) continue;
      const r = radius(i) * rs;
      ctx.globalAlpha = dim && !highlighted!.has(i) ? 0.2 : 1;
      ctx.fillStyle = col(NODE_COLOR[n.kind]);
      ctx.beginPath();
      ctx.arc(x, y, r, 0, Math.PI * 2);
      ctx.fill();
      if (i === sel || n.id === centerId) {
        ctx.globalAlpha = 1;
        ctx.strokeStyle = col('--text');
        ctx.lineWidth = 2;
        ctx.beginPath();
        ctx.arc(x, y, r + 3, 0, Math.PI * 2);
        ctx.stroke();
      }
    }
    ctx.globalAlpha = 1;
    ctx.fillStyle = col('--text');
    ctx.font = '12px system-ui, sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'top';
    let drawn = 0;
    for (const i of labelOrder) {
      const showAlways = dim && highlighted!.has(i);
      if (!showAlways && (dim || scale < 0.7 || drawn >= 60)) continue;
      const x = X(i);
      const y = Y(i);
      if (x < -50 || y < -20 || x > w + 50 || y > h + 20) continue;
      let label = graph.nodes[i]!.label;
      if (label.length > 22) label = `${label.slice(0, 21)}…`;
      ctx.fillText(label, x, y + radius(i) * rs + 3);
      drawn++;
    }
  };
  const schedule = () => {
    if (raf.current) return;
    raf.current = requestAnimationFrame(() => {
      raf.current = 0;
      draw.current();
    });
  };

  const fit = (p: Positions) => {
    const { w, h } = size.current;
    if (!w || !h || graph.nodes.length === 0) return;
    let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
    for (let i = 0; i < graph.nodes.length; i++) {
      minX = Math.min(minX, p.x[i]!); maxX = Math.max(maxX, p.x[i]!);
      minY = Math.min(minY, p.y[i]!); maxY = Math.max(maxY, p.y[i]!);
    }
    const scale = Math.min(Math.max(Math.min((w - 80) / Math.max(maxX - minX, 1), (h - 80) / Math.max(maxY - minY, 1)), MIN_SCALE), 1.2);
    view.current = { scale, px: -((minX + maxX) / 2) * scale, py: -((minY + maxY) / 2) * scale };
  };

  // New graph: a fresh view and no selection.
  useEffect(() => {
    touched.current = false;
    view.current = { scale: 1, px: 0, py: 0 };
    selectedRef.current = -1;
    setSelected(-1);
  }, [graph]);

  useEffect(() => {
    posRef.current = pos;
    if (pos && !touched.current) fit(pos);
    schedule();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pos]);

  useEffect(() => {
    selectedRef.current = selected;
    schedule();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selected, highlighted]);

  // Size, DPR and theme colours.
  useEffect(() => {
    const el = box.current;
    const cv = canvas.current;
    if (!el || !cv) return;
    const readColors = () => {
      const cs = getComputedStyle(el);
      const next: Record<string, string> = {};
      for (const name of [...Object.values(NODE_COLOR), ...Object.values(EDGE_COLOR), '--text']) next[name] = cs.getPropertyValue(name).trim() || '#888';
      colors.current = next;
    };
    const resize = () => {
      const dpr = window.devicePixelRatio || 1;
      const w = el.clientWidth;
      const h = el.clientHeight;
      size.current = { w, h, dpr };
      cv.width = Math.max(1, Math.round(w * dpr));
      cv.height = Math.max(1, Math.round(h * dpr));
      readColors();
      if (posRef.current && !touched.current) fit(posRef.current);
      schedule();
    };
    resize();
    const ro = new ResizeObserver(resize);
    ro.observe(el);
    const mo = new MutationObserver(() => (readColors(), schedule()));
    mo.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme', 'class'] });
    return () => {
      ro.disconnect();
      mo.disconnect();
      cancelAnimationFrame(raf.current);
      raf.current = 0;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // ---- gestures: one pointer pans (or taps), two pinch, wheel zooms ----
  const pointers = useRef(new Map<number, { x: number; y: number }>());
  const gesture = useRef({ moved: 0, start: 0, pinch: 0 });

  const zoomAt = (clientX: number, clientY: number, factor: number) => {
    const rect = canvas.current!.getBoundingClientRect();
    const mx = clientX - rect.left - rect.width / 2;
    const my = clientY - rect.top - rect.height / 2;
    const v = view.current;
    const next = Math.min(Math.max(v.scale * factor, MIN_SCALE), MAX_SCALE);
    const k = next / v.scale;
    view.current = { scale: next, px: mx - (mx - v.px) * k, py: my - (my - v.py) * k };
    touched.current = true;
    schedule();
  };

  const hit = (clientX: number, clientY: number): number => {
    const p = posRef.current;
    if (!p) return -1;
    const rect = canvas.current!.getBoundingClientRect();
    const v = view.current;
    const wx = (clientX - rect.left - rect.width / 2 - v.px) / v.scale;
    const wy = (clientY - rect.top - rect.height / 2 - v.py) / v.scale;
    let best = -1;
    let bestD = Infinity;
    const rs = Math.min(Math.max(v.scale, 0.6), 1.6);
    for (let i = 0; i < graph.nodes.length; i++) {
      const d = Math.hypot(p.x[i]! - wx, p.y[i]! - wy);
      const reach = (radius(i) * rs + 12) / v.scale;
      if (d <= reach && d < bestD) {
        best = i;
        bestD = d;
      }
    }
    return best;
  };

  const onPointerDown = (e: React.PointerEvent) => {
    canvas.current!.setPointerCapture(e.pointerId);
    pointers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (pointers.current.size === 1) gesture.current = { moved: 0, start: performance.now(), pinch: 0 };
    else {
      const [a, b] = [...pointers.current.values()];
      gesture.current.pinch = Math.hypot(a!.x - b!.x, a!.y - b!.y);
      gesture.current.moved = 99;
    }
  };
  const onPointerMove = (e: React.PointerEvent) => {
    const prev = pointers.current.get(e.pointerId);
    if (!prev) return;
    const cur = { x: e.clientX, y: e.clientY };
    pointers.current.set(e.pointerId, cur);
    if (pointers.current.size === 1) {
      const dx = cur.x - prev.x;
      const dy = cur.y - prev.y;
      gesture.current.moved += Math.abs(dx) + Math.abs(dy);
      if (gesture.current.moved > 6) {
        view.current = { ...view.current, px: view.current.px + dx, py: view.current.py + dy };
        touched.current = true;
        schedule();
      }
    } else if (pointers.current.size === 2) {
      const [a, b] = [...pointers.current.values()];
      const d = Math.hypot(a!.x - b!.x, a!.y - b!.y);
      if (gesture.current.pinch > 0 && d > 0) zoomAt((a!.x + b!.x) / 2, (a!.y + b!.y) / 2, d / gesture.current.pinch);
      gesture.current.pinch = d;
    }
  };
  const onPointerUp = (e: React.PointerEvent) => {
    if (!pointers.current.has(e.pointerId)) return;
    const wasSingle = pointers.current.size === 1;
    pointers.current.delete(e.pointerId);
    const g = gesture.current;
    if (wasSingle && g.moved <= 6 && performance.now() - g.start < 600) {
      const i = hit(e.clientX, e.clientY);
      if (i >= 0 && i === selectedRef.current) onOpen(graph.nodes[i]!);
      else setSelected(i);
    }
  };
  useEffect(() => {
    const cv = canvas.current;
    if (!cv) return;
    const onWheel = (e: WheelEvent) => {
      e.preventDefault();
      zoomAt(e.clientX, e.clientY, Math.exp(-e.deltaY * 0.0015));
    };
    cv.addEventListener('wheel', onWheel, { passive: false });
    return () => cv.removeEventListener('wheel', onWheel);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const onKeyDown = (e: React.KeyboardEvent) => {
    const step = 40;
    const v = view.current;
    const move = (dx: number, dy: number) => {
      view.current = { ...v, px: v.px + dx, py: v.py + dy };
      touched.current = true;
      schedule();
    };
    const rect = canvas.current!.getBoundingClientRect();
    if (e.key === 'ArrowLeft') move(step, 0);
    else if (e.key === 'ArrowRight') move(-step, 0);
    else if (e.key === 'ArrowUp') move(0, step);
    else if (e.key === 'ArrowDown') move(0, -step);
    else if (e.key === '+' || e.key === '=') zoomAt(rect.left + rect.width / 2, rect.top + rect.height / 2, 1.25);
    else if (e.key === '-') zoomAt(rect.left + rect.width / 2, rect.top + rect.height / 2, 0.8);
    else if (e.key === 'Escape') setSelected(-1);
    else return;
    e.preventDefault();
  };

  // Dev builds only: lets e2e tests tap a node on the canvas by id.
  useEffect(() => {
    if (!import.meta.env.DEV) return;
    const w = window as unknown as { __wikiGraph?: unknown };
    w.__wikiGraph = {
      client(id: string): { x: number; y: number } | null {
        const i = graph.indexOf(id);
        const p = posRef.current;
        const cv = canvas.current;
        if (i < 0 || !p || !cv) return null;
        const rect = cv.getBoundingClientRect();
        const v = view.current;
        return { x: rect.left + rect.width / 2 + v.px + p.x[i]! * v.scale, y: rect.top + rect.height / 2 + v.py + p.y[i]! * v.scale };
      },
      ids: () => graph.nodes.map((n) => n.id),
    };
    return () => {
      delete w.__wikiGraph;
    };
  }, [graph]);

  const sel = selected >= 0 ? graph.nodes[selected] : undefined;
  return (
    <div ref={box} className={s.graphBox} data-testid="graph-box" data-nodes={graph.nodes.length} data-settled={done ? 'true' : 'false'}>
      <canvas
        ref={canvas}
        className={s.graphCanvas}
        data-testid="graph-canvas"
        tabIndex={0}
        role="img"
        aria-label={`Graph of ${graph.nodes.length} items. Drag to pan, scroll or pinch to zoom, tap an item to select it. The full list is below.`}
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={onPointerUp}
        onPointerCancel={onPointerUp}
        onKeyDown={onKeyDown}
      />
      {!done && <span className={s.graphStatus} role="status">Arranging…</span>}
      {sel && (
        <div className={s.graphCard} data-testid="graph-selection">
          <div>
            <strong>{sel.label}</strong>
            <small>
              {KIND_NAME[sel.kind]} · {graph.neighbours(selected).length} {graph.neighbours(selected).length === 1 ? 'connection' : 'connections'}
            </small>
          </div>
          <Button variant="tonal" size="sm" onClick={() => onOpen(sel)}>Open</Button>
        </div>
      )}
    </div>
  );
}
