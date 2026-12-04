import { useCallback, useEffect, useRef, useState } from 'react';
import {
  FADE_MS,
  GROW_MS,
  MAP_H,
  MAP_W,
  SKIP_MS,
  STILL_MS,
  buildMap,
  layout,
  markLaunchSeen,
  reducedMotion,
  renderMap,
  shouldShowLaunch,
} from './growth';

/**
 * Launch animation: vines grow from a seed into the Word icon (see ./growth.ts), then fade into the app. It sits over the
 * app, which keeps loading underneath. Shown once per browser session; never under automation; tap or Esc to skip;
 * with prefers-reduced-motion it just shows the finished icon for 300 ms.
 */
export function LaunchOverlay() {
  const [show, setShow] = useState(shouldShowLaunch);
  const done = useCallback(() => setShow(false), []);
  if (!show) return null;
  return <Overlay onDone={done} />;
}

function Overlay({ onDone }: { onDone: () => void }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const skip = useRef<() => void>(() => {});

  useEffect(() => {
    markLaunchSeen();
    const cv = canvas.current;
    const ctx = cv?.getContext('2d');
    if (!cv || !ctx) {
      onDone();
      return;
    }
    let raf = 0;
    let cancelled = false;
    const still = reducedMotion();
    const off = document.createElement('canvas');
    off.width = MAP_W;
    off.height = MAP_H;
    const offCtx = off.getContext('2d');
    if (!offCtx) {
      onDone();
      return;
    }
    const frame = offCtx.createImageData(MAP_W, MAP_H);
    const visBuf = new Float32Array(MAP_W * MAP_H);
    const aBuf = new Float32Array(MAP_W * MAP_H);
    const img = new Image();
    // Give up quietly if the map is slow: the app is already underneath.
    const giveUp = window.setTimeout(() => !cancelled && onDone(), 2500);

    const draw = (p: number) => {
      const dpr = window.devicePixelRatio || 1;
      const w = window.innerWidth;
      const h = window.innerHeight;
      if (cv.width !== Math.round(w * dpr) || cv.height !== Math.round(h * dpr)) {
        cv.width = Math.round(w * dpr);
        cv.height = Math.round(h * dpr);
      }
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.fillStyle = '#000';
      ctx.fillRect(0, 0, w, h);
      offCtx.putImageData(frame, 0, 0);
      const l = layout(w, h, p);
      ctx.imageSmoothingEnabled = true;
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(off, l.originX, l.originY, MAP_W * l.scale, MAP_H * l.scale);
    };

    img.onload = () => {
      if (cancelled) return;
      window.clearTimeout(giveUp);
      const src = document.createElement('canvas');
      src.width = MAP_W;
      src.height = MAP_H;
      const sctx = src.getContext('2d', { willReadFrequently: true });
      if (!sctx) return onDone();
      sctx.drawImage(img, 0, 0);
      const map = buildMap(sctx.getImageData(0, 0, MAP_W, MAP_H).data);
      const root = cv.parentElement as HTMLElement;
      const t0 = performance.now();
      let exitAt = -1; // time the fade began, once skipped
      let exitFrom = 1;
      let alpha = 1;
      let rendered = false;
      skip.current = () => {
        if (exitAt < 0) {
          exitAt = performance.now();
          exitFrom = alpha;
        }
      };
      const tick = (now: number) => {
        if (cancelled) return;
        let p: number;
        if (still) {
          p = 1;
          alpha = now - t0 < STILL_MS ? 1 : 0;
        } else {
          const t = now - t0;
          p = Math.min(1, t / GROW_MS);
          alpha = t < GROW_MS ? 1 : 1 - (t - GROW_MS) / FADE_MS;
        }
        if (exitAt >= 0) alpha = exitFrom * (1 - (now - exitAt) / SKIP_MS);
        if (alpha <= 0) return onDone();
        if (!still || !rendered) renderMap(map, p, frame.data, visBuf, aBuf);
        rendered = true;
        draw(p);
        root.style.opacity = String(Math.min(1, alpha));
        raf = requestAnimationFrame(tick);
      };
      raf = requestAnimationFrame(tick);
    };
    img.onerror = () => !cancelled && onDone();
    img.src = `${import.meta.env.BASE_URL}launch/word-growth.png`;

    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && skip.current();
    window.addEventListener('keydown', onKey);
    return () => {
      cancelled = true;
      cancelAnimationFrame(raf);
      window.clearTimeout(giveUp);
      window.removeEventListener('keydown', onKey);
    };
  }, [onDone]);

  return (
    <div
      aria-hidden="true"
      onPointerDown={() => skip.current()}
      style={{ position: 'fixed', inset: 0, zIndex: 10000, background: '#000', touchAction: 'manipulation' }}
    >
      <canvas ref={canvas} style={{ display: 'block', width: '100%', height: '100%' }} />
    </div>
  );
}
