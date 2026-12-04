import { describe, expect, it } from 'vitest';
import { ART_MAP_W, MAP_H, SEED_Y, frameParams, grow, layout, smooth } from './growth';

describe('launch growth maths', () => {
  it('starts black and ends fully grown', () => {
    expect(grow(0)).toBe(0);
    expect(grow(1)).toBe(1);
    const end = frameParams(1);
    expect(end.fp).toBeGreaterThan(1 + 0.07); // every reveal time (<= 1) is past the front
    expect(frameParams(0).fp).toBe(0);
  });

  it('is monotonic', () => {
    let last = -1;
    for (let i = 0; i <= 20; i++) {
      const v = frameParams(i / 20).fp;
      expect(v).toBeGreaterThanOrEqual(last);
      last = v;
    }
  });

  it('starts with the seed low and finishes with the art centred', () => {
    const w = 360;
    const h = 780;
    const s0 = layout(w, h, 0);
    expect(s0.originY + (SEED_Y * s0.scale)).toBeCloseTo(0.8 * h, 3);
    const end = layout(w, h, 1);
    expect(end.originY + (MAP_H * end.scale) / 2).toBeCloseTo(h / 2, 3);
    expect(end.scale).toBeCloseTo((w * 0.83) / ART_MAP_W, 6);
    expect(smooth(0, 1, 0.5)).toBe(0.5);
  });
});
