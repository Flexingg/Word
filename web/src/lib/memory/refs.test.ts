import { expect, it } from 'vitest';
import { rangeFromInput } from './refs';

it('parses references into verse-id ranges', () => {
  expect(rangeFromInput('John 3:16')).toEqual({ start: 43003016, end: 43003016 });
  expect(rangeFromInput(' jn 3:16-18 ')).toEqual({ start: 43003016, end: 43003018 });
  expect(rangeFromInput('Ps 23')?.start).toBe(19023001);
  expect(rangeFromInput('hello world')).toBeUndefined();
  expect(rangeFromInput('')).toBeUndefined();
});
