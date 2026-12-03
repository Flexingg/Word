import { describe, expect, it } from 'vitest';
import { codecs, parseMeta } from './codec';
import { samples } from './__fixtures__/samples';
import { COLLECTION_NAMES } from './schema';

describe('codecs', () => {
  it('covers every collection the rules allow', () => {
    expect(Object.keys(codecs).sort()).toEqual([...COLLECTION_NAMES].sort());
    expect(Object.keys(samples).sort()).toEqual([...COLLECTION_NAMES].sort());
  });

  for (const name of COLLECTION_NAMES) {
    it(`${name}: encode then parse round-trips`, () => {
      const codec = codecs[name] as { encode(d: unknown): Record<string, unknown>; parse(r: Record<string, unknown>): unknown };
      const encoded = codec.encode(samples[name]);
      expect(Object.values(encoded).every((v) => v !== undefined)).toBe(true);
      expect(codec.parse(encoded)).toEqual(samples[name]);
    });
  }

  it('encodes only plain JSON-safe values (no Dates, no undefined) for a full sample', () => {
    for (const name of COLLECTION_NAMES) {
      const enc = (codecs[name] as { encode(d: unknown): unknown }).encode(samples[name]);
      expect(JSON.parse(JSON.stringify(enc))).toEqual(enc);
    }
  });

  it('applies defaults for missing optional/default fields', () => {
    expect(codecs.bookmarks.parse({})).toEqual({ label: '' });
    expect(codecs.milestones.parse({ achievedAt: 1 })).toEqual({ achievedAt: 1, seen: false });
    expect(codecs.chapterProgress.parse({})).toEqual({ readCount: 0, listenCount: 0 });
    expect(codecs.highlights.parse({ verseStart: 1, verseEnd: 2, color: 'mauve' })).toEqual({ verseStart: 1, verseEnd: 2, color: 'yellow' });
    expect(codecs.plans.parse({ startDate: '2026-01-01' })).toEqual({ startDate: '2026-01-01', mode: 'subscription', progress: {} });
    expect(codecs.notes.parse({ kind: 'free', title: '', bodyMd: '' })).toEqual({ kind: 'free', title: '', bodyMd: '', tags: [] });
  });

  it('does not share default arrays between parses', () => {
    const a = codecs.prayerPeople.parse({ name: 'x' })!;
    a.groupIds.push('z');
    expect(codecs.prayerPeople.parse({ name: 'y' })!.groupIds).toEqual([]);
  });

  it('rejects documents missing required fields', () => {
    expect(codecs.notes.parse({ kind: 'bogus', title: '', bodyMd: '' })).toBeNull();
    expect(codecs.notes.parse({ kind: 'free', title: 5, bodyMd: '' })).toBeNull();
    expect(codecs.highlights.parse({ color: 'red' })).toBeNull();
    expect(codecs.sessions.parse({ start: 1, end: 2, kind: 'nap' })).toBeNull();
    expect(codecs.prayers.parse({ details: 'x' })).toBeNull();
  });

  it('truncates numbers to integers (rules require int anchors)', () => {
    expect(codecs.notes.encode({ anchorStart: 1.9 })).toEqual({ anchorStart: 1 });
  });

  it('encodes a partial update with only the given keys, and clears optionals with undefined', () => {
    expect(codecs.prayers.encode({ prayedCount: 4 })).toEqual({ prayedCount: 4 });
    const cleared = codecs.notes.encode({ anchorEnd: undefined, title: 'x' });
    expect(cleared).toEqual({ anchorEnd: undefined, title: 'x' });
    expect('anchorEnd' in cleared).toBe(true);
  });

  it('drops malformed nested entries instead of failing the document', () => {
    const p = codecs.plans.parse({ startDate: 'x', progress: { '1': { completedAt: 5, via: 'listen' }, '2': 'bad', '3': { via: 'read' } } })!;
    expect(p.progress).toEqual({ '1': { completedAt: 5, via: 'listen' } });
    const pr = codecs.prayers.parse({ title: 't', verses: [{ start: 1, end: 2 }, { start: 'x' }], reminders: [{ minuteOfDay: 5 }, 3] })!;
    expect(pr.verses).toEqual([{ start: 1, end: 2 }]);
    expect(pr.reminders).toEqual([{ minuteOfDay: 5, days: 0, enabled: true }]);
  });
});

describe('parseMeta', () => {
  const ts = (ms: number) => ({ toDate: () => new Date(ms) });
  it('reads timestamps and the tombstone flag', () => {
    const m = parseMeta('id', { created: ts(1), updated: ts(2), deleted: true }, true);
    expect(m).toMatchObject({ id: 'id', deleted: true, pending: true });
    expect(m.created.getTime()).toBe(1);
    expect(m.updated.getTime()).toBe(2);
  });
  it('uses now for pending server timestamps', () => {
    const now = new Date(7);
    expect(parseMeta('id', { created: null, updated: null }, true, now).updated).toBe(now);
  });
});
