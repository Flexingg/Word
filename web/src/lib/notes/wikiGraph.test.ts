/** Port of Android `WikiGraphTest` (graph building, local graphs, force layout). */
import { describe, expect, it } from 'vitest';
import { ForceLayout, WikiGraph, type GraphEdge } from './wikiGraph';
import { WikiIndex, type WikiNote } from './wikiIndex';
import { appParser as parser } from './wikiSyntax';

const note = (id: string, title: string, body: string, updated = 0): WikiNote => ({ id, title, body, tags: [], updated });
const bookNames: Record<number, string> = { 43: 'John', 45: 'Romans' };
const notes = [
  note('a', 'Alpha', '[[Beta]] [[Topic X]] #t1 [[John 3:16]]', 4),
  note('b', 'Beta', '[[Gamma]] #t1', 3),
  note('c', 'Gamma', '[[Delta]]', 2),
  note('d', 'Delta', 'end', 1),
  note('o', 'Orphan', 'alone', 0),
];
const index = WikiIndex.build(notes, parser);
const graph = (books = false, orphans = false) => WikiGraph.build(index, (b) => bookNames[b] ?? '?', books, orphans);
const ids = (g: WikiGraph) => new Set(g.nodes.map((n) => n.id));

describe('WikiGraph', () => {
  it('nodes and edges of all kinds', () => {
    const g = graph();
    expect(ids(g)).toEqual(new Set(['n:a', 'n:b', 'n:c', 'n:d', 't:topic x', 'g:t1']));
    expect(g.nodes.find((n) => n.id === 't:topic x')!.kind).toBe('topic');
    expect(g.nodes.find((n) => n.kind === 'tag')!.label).toBe('#t1');
    expect(g.edges.filter((e) => e.kind === 'link' && g.nodes[e.a]!.kind === 'note' && g.nodes[e.b]!.kind === 'note')).toHaveLength(3);
    expect(g.edges.filter((e) => e.kind === 'tag')).toHaveLength(2);
    expect(g.edges.some((e) => e.kind === 'verse')).toBe(false);
  });

  it('orphans are optional', () => {
    expect(graph().nodes.some((n) => n.id === 'n:o')).toBe(false);
    expect(graph(false, true).nodes.some((n) => n.id === 'n:o')).toBe(true);
  });

  it('book nodes group verse links behind a toggle', () => {
    const g = graph(true);
    const books = g.nodes.filter((n) => n.kind === 'book');
    expect(books).toHaveLength(1);
    expect([books[0]!.label, books[0]!.ref]).toEqual(['John', '43']);
    expect(g.edges.filter((e) => e.kind === 'verse')).toHaveLength(1);
    expect(graph().nodes.some((n) => n.kind === 'book')).toBe(false);
  });

  it('degree counts edges', () => {
    expect(graph().nodes.find((n) => n.id === 'n:a')!.degree).toBe(3); // Beta, topic, tag
  });

  it('edges are not duplicated when linked both ways', () => {
    const i = WikiIndex.build([note('a', 'A', '[[B]] [[B]]'), note('b', 'B', '[[A]]')], parser);
    expect(WikiGraph.build(i, () => '?').edges).toHaveLength(1);
  });

  it('local graph depth one and two', () => {
    const g = graph();
    expect(ids(g.local('n:b', 1))).toEqual(new Set(['n:b', 'n:a', 'n:c', 'g:t1']));
    expect(ids(g.local('n:b', 2))).toEqual(new Set(['n:a', 'n:b', 'n:c', 'n:d', 't:topic x', 'g:t1']));
    const l = g.local('n:d', 1);
    expect(ids(l)).toEqual(new Set(['n:d', 'n:c']));
    expect(l.edges).toHaveLength(1);
    expect(l.edges.every((e) => e.a < l.nodes.length && e.b < l.nodes.length)).toBe(true);
    expect(l.nodes.find((n) => n.id === 'n:d')!.degree).toBe(1);
  });

  it('local graph of an unknown node is empty', () => {
    expect(graph().local('n:zzz', 2).nodes).toEqual([]);
  });

  it('neighbours', () => {
    const g = graph();
    expect(new Set([...g.neighbours(g.indexOf('n:b'))].map((i) => g.nodes[i]!.id))).toEqual(new Set(['n:a', 'n:c', 'g:t1']));
  });

  it('builds a 2,000 note graph', () => {
    const many = Array.from({ length: 2000 }, (_, k) => note(`n${k}`, `Note ${k}`, `[[Note ${(k * 3 + 1) % 2000}]] [[topic ${k % 60}]] #tag${k % 20}`, k));
    const t = performance.now();
    const g = WikiGraph.build(WikiIndex.build(many, parser), () => '?');
    expect(g.nodes.length).toBeGreaterThan(2000);
    expect(performance.now() - t).toBeLessThan(4000);
  });
});

describe('ForceLayout', () => {
  const chain = (n: number): GraphEdge[] => Array.from({ length: n - 1 }, (_, i) => ({ a: i, b: i + 1, kind: 'link' }));

  it('settles within its iteration cap', () => {
    const l = new ForceLayout(100, chain(100), 300);
    let steps = 0;
    while (!l.settled) {
      l.step();
      steps++;
    }
    expect(steps).toBeLessThanOrEqual(300);
    l.step(); // a settled layout stays put
    expect(l.iteration).toBe(steps);
  });

  it('stays finite', () => {
    const edges: GraphEdge[] = Array.from({ length: 200 }, (_, i) => ({ a: i, b: (i * 7 + 3) % 200, kind: 'link' as const })).filter((e) => e.a !== e.b);
    const l = new ForceLayout(200, edges);
    l.settle();
    for (let i = 0; i < 200; i++) {
      expect(Number.isFinite(l.x[i]!)).toBe(true);
      expect(Number.isFinite(l.y[i]!)).toBe(true);
    }
  });

  it('connected nodes end up near the rest length', () => {
    const l = new ForceLayout(2, [{ a: 0, b: 1, kind: 'link' }], 300, 70);
    l.settle();
    const d = Math.hypot(l.x[0]! - l.x[1]!, l.y[0]! - l.y[1]!);
    expect(d).toBeGreaterThanOrEqual(40);
    expect(d).toBeLessThanOrEqual(140);
  });

  it('unconnected nodes do not overlap', () => {
    const l = new ForceLayout(30, []);
    l.settle();
    let min = Infinity;
    for (let i = 0; i < 30; i++) for (let j = i + 1; j < 30; j++) min = Math.min(min, Math.hypot(l.x[i]! - l.x[j]!, l.y[i]! - l.y[j]!));
    expect(min).toBeGreaterThan(10);
  });

  it('is deterministic', () => {
    const a = new ForceLayout(60, chain(60));
    const b = new ForceLayout(60, chain(60));
    a.settle();
    b.settle();
    expect([...a.x]).toEqual([...b.x]);
    expect([...a.y]).toEqual([...b.y]);
  });

  it('coincident nodes separate', () => {
    const l = new ForceLayout(2, []);
    l.x[0] = 5; l.y[0] = 5; l.x[1] = 5; l.y[1] = 5;
    l.settle();
    expect(Math.hypot(l.x[0]! - l.x[1]!, l.y[0]! - l.y[1]!)).toBeGreaterThan(1);
  });

  it('a few hundred nodes lay out fast', () => {
    const n = 500;
    const edges: GraphEdge[] = Array.from({ length: n - 1 }, (_, k) => ({ a: k + 1, b: ((k + 1) * 31) % (k + 1), kind: 'link' as const }));
    const l = new ForceLayout(n, edges);
    const t = performance.now();
    l.settle();
    expect(performance.now() - t).toBeLessThan(5000);
  });

  it('2,500 nodes settle in a few seconds at most', () => {
    const n = 2500;
    const edges: GraphEdge[] = Array.from({ length: n - 1 }, (_, k) => ({ a: k + 1, b: Math.floor((k + 1) / 3), kind: 'link' as const }));
    const l = new ForceLayout(n, edges);
    const t = performance.now();
    l.settle();
    expect(performance.now() - t).toBeLessThan(8000);
  });

  it('empty and single node layouts', () => {
    new ForceLayout(0, []).settle();
    const one = new ForceLayout(1, []);
    one.settle();
    expect(Number.isFinite(one.x[0]!)).toBe(true);
  });
});
