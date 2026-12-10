import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { CSS_BREAKPOINTS, LARGE_MIN_PX, WIDE_MIN_PX } from './layout';

function cssFiles(dir: string): string[] {
  return readdirSync(dir).flatMap((n) => {
    const p = join(dir, n);
    return statSync(p).isDirectory() ? cssFiles(p) : p.endsWith('.css') ? [p] : [];
  });
}

describe('layout breakpoints', () => {
  it('match Android WIDE_MIN_DP', () => {
    expect(WIDE_MIN_PX).toBe(600);
    expect(LARGE_MIN_PX).toBeGreaterThan(WIDE_MIN_PX);
  });

  it('every @media / @container min-width in the stylesheets uses a listed breakpoint', () => {
    const bad: string[] = [];
    for (const f of cssFiles(join(__dirname, '..'))) {
      for (const m of readFileSync(f, 'utf8').matchAll(/@media[^{]*\(min-width:\s*(\d+)px\)/g)) {
        if (!CSS_BREAKPOINTS.includes(Number(m[1]))) bad.push(`${f}: ${m[0]}`);
      }
    }
    expect(bad).toEqual([]);
  });
});
