import { describe, expect, it } from 'vitest';
import { CAR_MAX_PX, CAR_MIN_PX, carText, fitFont, shrinkFont } from './carMode';

describe('car mode text fitting', () => {
  it('uses the largest size when everything fits', () => {
    expect(fitFont(() => true)).toBe(CAR_MAX_PX);
  });
  it('shrinks in 10% steps until it fits', () => {
    const sizes: number[] = [];
    const px = fitFont((s) => {
      sizes.push(s);
      return s <= 60;
    });
    expect(px).toBeLessThanOrEqual(60);
    expect(sizes[0]).toBe(96);
    expect(sizes[1]).toBe(shrinkFont(96));
  });
  it('never goes below the floor, even for text that cannot fit', () => {
    expect(fitFont(() => false)).toBe(CAR_MIN_PX);
    expect(shrinkFont(CAR_MIN_PX)).toBe(CAR_MIN_PX);
  });
});

describe('carText', () => {
  it('says nothing is playing without a chapter', () => {
    expect(carText(null, null, null)).toEqual({ title: 'Nothing playing', body: '' });
  });
  it('shows the verse number and text of the verse being read', () => {
    expect(carText('John 3', 16, 'For God so loved the world')).toEqual({ title: 'John 3 · 16', body: 'For God so loved the world' });
  });
  it('before the first verse only the chapter shows', () => {
    expect(carText('John 3', null, null)).toEqual({ title: 'John 3', body: '' });
  });
});
