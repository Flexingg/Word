/**
 * Launch animation maths: "vines growing from a seed". Mirrors tools/icon/splash_preview.py (the reference, which
 * renders docs/icon/splash-*.png) and the AGSL shader in app/.../WordIntro.kt. Keep the three in step.
 *
 * The growth map (public/launch/word-growth.png, tools/icon/growth_map.py) stores R = reveal time and G = coverage.
 * A pixel is visible once the growth front has passed its reveal time.
 */
export const MAP_W = 560;
export const MAP_H = 386;
export const ART_MAP_W = 512;
export const SEED_X = 280.5;
export const SEED_Y = 359.5;
export const ART_FRAC = 0.83;
export const FRONT_W = 0.07;
/** Animation progress runs over GROW_MS; FADE_MS more fades the finished icon out (total 2.2 s). */
export const GROW_MS = 1900;
export const FADE_MS = 300;
export const SKIP_MS = 180;
export const STILL_MS = 300;

const PURPLE = [0xae, 0x73, 0xe7] as const;
const FRONT = [0xe3, 0xc8, 0xff] as const;
const GLOW = [0xb9, 0x8a, 0xf0] as const;

export const clamp01 = (v: number): number => (v < 0 ? 0 : v > 1 ? 1 : v);

export function smooth(lo: number, hi: number, v: number): number {
  const t = clamp01((v - lo) / (hi - lo));
  return t * t * (3 - 2 * t);
}

export function grow(p: number): number {
  const u = clamp01((p - 0.05) / 0.77);
  return 0.5 * u + 0.5 * u * u * (3 - 2 * u);
}

export interface Layout {
  /** Canvas px per map px. */
  scale: number;
  originX: number;
  originY: number;
}

/** Where the map sits on a w x h canvas at progress p: the seed starts at 80% of the height and the art eases up to centre. */
export function layout(w: number, h: number, p: number): Layout {
  const s = Math.min(w * ART_FRAC, 560) / ART_MAP_W;
  const dy = 0.8 * h - (h / 2 + (SEED_Y - MAP_H / 2) * s);
  const cam = dy * (1 - smooth(0, 1, (p - 0.05) / 0.8));
  return { scale: s, originX: w / 2 - (MAP_W * s) / 2, originY: h / 2 - (MAP_H * s) / 2 + cam };
}

const TAPS = Array.from({ length: 8 }, (_, k) => [Math.cos((k * Math.PI) / 4), Math.sin((k * Math.PI) / 4)] as const);

/** Per-map state: reveal/coverage as floats, and the pixels worth visiting (art plus its glow halo). */
export interface GrowthMap {
  rev: Float32Array;
  cov: Float32Array;
  active: Uint32Array;
}

export function buildMap(rgba: Uint8ClampedArray): GrowthMap {
  const n = MAP_W * MAP_H;
  const rev = new Float32Array(n);
  const cov = new Float32Array(n);
  for (let i = 0; i < n; i++) {
    rev[i] = (rgba[i * 4] ?? 0) / 255;
    cov[i] = (rgba[i * 4 + 1] ?? 0) / 255;
  }
  // Active = within 11 px of any art pixel (the widest glow tap is 10), or near the seed glow.
  const near = new Uint8Array(n);
  const R = 11;
  for (let y = 0; y < MAP_H; y++) {
    for (let x = 0; x < MAP_W; x++) {
      if ((cov[y * MAP_W + x] ?? 0) <= 0) continue;
      for (let dy = -R; dy <= R; dy += 1) {
        const yy = y + dy;
        if (yy < 0 || yy >= MAP_H) continue;
        for (let dx = -R; dx <= R; dx += 1) {
          const xx = x + dx;
          if (xx >= 0 && xx < MAP_W) near[yy * MAP_W + xx] = 1;
        }
      }
    }
  }
  for (let y = Math.floor(SEED_Y - 30); y <= SEED_Y + 30; y++) {
    for (let x = Math.floor(SEED_X - 30); x <= SEED_X + 30; x++) {
      if (x >= 0 && x < MAP_W && y >= 0 && y < MAP_H) near[y * MAP_W + x] = 1;
    }
  }
  const idx: number[] = [];
  for (let i = 0; i < n; i++) if (near[i]) idx.push(i);
  return { rev, cov, active: Uint32Array.from(idx) };
}

/** Per-frame scalars shared by every pixel. */
export function frameParams(p: number) {
  const pop = smooth(0, 0.06, p);
  return {
    fp: grow(p) * (1 + FRONT_W) + 0.5 * FRONT_W * pop,
    amt: 0.35 + 0.9 * Math.sin(Math.PI * clamp01((p - 0.74) / 0.26)),
    seedK: pop * (1 - 0.5 * smooth(0.08, 0.4, p)),
  };
}

/** Renders the map at progress p into `out` (MAP_W x MAP_H RGBA, premultiplied-free: black background, opaque). */
export function renderMap(map: GrowthMap, p: number, out: Uint8ClampedArray, visBuf: Float32Array, aBuf: Float32Array): void {
  const { fp, amt, seedK } = frameParams(p);
  const { rev, cov, active } = map;
  for (let k = 0; k < active.length; k++) {
    const i = active[k] as number;
    const a = clamp01((fp - (rev[i] as number)) / FRONT_W);
    aBuf[i] = a;
    visBuf[i] = (cov[i] as number) * smooth(0, 0.35, a);
  }
  out.fill(0);
  for (let k = 0; k < active.length; k++) {
    const i = active[k] as number;
    const x = i % MAP_W;
    const y = (i - x) / MAP_W;
    let glow = 0;
    for (const [rad, wt] of [
      [4, 0.6],
      [10, 0.4],
    ] as const) {
      let s = 0;
      for (const [dx, dy] of TAPS) {
        const tx = Math.floor(x + 0.5 + dx * rad);
        const ty = Math.floor(y + 0.5 + dy * rad);
        if (tx >= 0 && tx < MAP_W && ty >= 0 && ty < MAP_H) s += visBuf[ty * MAP_W + tx] as number;
      }
      glow += (wt * s) / 8;
    }
    const d2 = ((x + 0.5 - SEED_X) ** 2 + (y + 0.5 - SEED_Y) ** 2) / 100;
    const g = clamp01(glow * amt * 0.9 + Math.exp(-d2) * seedK * 0.8);
    const v = visBuf[i] as number;
    const m = (1 - (aBuf[i] as number)) ** 1.5;
    for (let c = 0; c < 3; c++) {
      const col = (PURPLE[c] as number) + ((FRONT[c] as number) - (PURPLE[c] as number)) * m;
      out[i * 4 + c] = 255 * clamp01((col / 255) * v + ((GLOW[c] as number) / 255) * g * (1 - v));
    }
    out[i * 4 + 3] = 255;
  }
}

export function reducedMotion(): boolean {
  try {
    return window.matchMedia('(prefers-reduced-motion: reduce)').matches || document.documentElement.dataset.reduceMotion === 'true';
  } catch {
    return false;
  }
}

const SEEN_KEY = 'word.launch.seen';

/** Once per browser session, never under automation (e2e), never when storage says it already ran. */
export function shouldShowLaunch(): boolean {
  try {
    if (navigator.webdriver) return false;
  } catch {
    return false;
  }
  try {
    return sessionStorage.getItem(SEEN_KEY) === null;
  } catch {
    return true;
  }
}

export function markLaunchSeen(): void {
  try {
    sessionStorage.setItem(SEEN_KEY, '1');
  } catch {
    /* storage unavailable: it may show again next load, which is harmless */
  }
}
