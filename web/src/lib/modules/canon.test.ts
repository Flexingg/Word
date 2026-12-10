import { describe, expect, it } from 'vitest';
import { Canon, KjvIndex, vid } from './canon';

// Port of Android KjvIndexTest.
describe('canon and KJV index', () => {
  it('canon has 66 books and 31102 verses', () => {
    expect(Canon.books).toHaveLength(66);
    expect(Canon.books.reduce((n, b) => n + b.chapters, 0)).toBe(1189);
    expect(Canon.books.reduce((n, b) => n + b.verses.reduce((a, c) => a + c, 0), 0)).toBe(31102);
    expect(Canon.usfm('MAT')!.id).toBe(40);
    expect(Canon.osis('gen')!.id).toBe(1);
    expect(Canon.osis('Rev')!.id).toBe(66);
  });

  it('first slots of each testament', () => {
    // 0 module heading, 1 testament heading, 2 Genesis intro, 3 Genesis 1 intro, 4 Genesis 1:1
    expect(KjvIndex.slotOf(vid(1, 0, 0))).toBe(2);
    expect(KjvIndex.slotOf(vid(1, 1, 0))).toBe(3);
    expect(KjvIndex.slotOf(vid(1, 1, 1))).toBe(4);
    expect(KjvIndex.slotOf(vid(1, 1, 31))).toBe(34); // Genesis 1 has 31 verses: 3 + 31
  });

  it('new testament restarts at its own file', () => {
    expect(KjvIndex.slotOf(vid(40, 0, 0))).toBe(2);
    expect(KjvIndex.slotOf(vid(40, 1, 1))).toBe(4);
    // Matthew 1 has 25 verses: chapter 2 intro follows 4 + 24 = 28 -> 29
    expect(KjvIndex.slotOf(vid(40, 2, 0))).toBe(29);
  });

  it('testament sizes match real modules', () => {
    // The record counts of real KJV/MHCC ot.bzv / nt.bzv: 241150 / 10 and 82460 / 10.
    expect(KjvIndex.slots(1)).toBe(24115);
    expect(KjvIndex.slots(2)).toBe(8246);
  });

  it('last verse is the last slot', () => {
    expect(KjvIndex.slotOf(vid(39, 4, 6))).toBe(KjvIndex.slots(1) - 1);
    expect(KjvIndex.slotOf(vid(66, 22, 21))).toBe(KjvIndex.slots(2) - 1);
  });

  it('walk visits every slot once in order', () => {
    for (const t of [1, 2] as const) {
      let expected = KjvIndex.FIRST_SLOT;
      KjvIndex.walk(t, (slot, id) => {
        expect(slot).toBe(expected);
        expect(KjvIndex.slotOf(id)).toBe(slot);
        expected++;
      });
      expect(expected).toBe(KjvIndex.slots(t));
    }
  });

  it('verses outside the versification have no slot', () => {
    expect(KjvIndex.slotOf(vid(1, 51, 1))).toBe(-1);
    expect(KjvIndex.slotOf(vid(1, 1, 32))).toBe(-1);
    expect(KjvIndex.slotOf(vid(67, 1, 1))).toBe(-1);
    expect(KjvIndex.slotOf(vid(19, 119, 176))).toBeGreaterThan(0);
  });
});
