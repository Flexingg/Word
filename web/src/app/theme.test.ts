import { describe, expect, it } from 'vitest';
import { resolveTheme } from './themeModel';

describe('resolveTheme', () => {
  it('follows the OS only for system', () => {
    expect(resolveTheme('system', true)).toBe('light');
    expect(resolveTheme('system', false)).toBe('dark');
    expect(resolveTheme('amoled', true)).toBe('amoled');
    expect(resolveTheme('light', false)).toBe('light');
  });
});
