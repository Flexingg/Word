/**
 * Verse image (port of Android `VerseImage.kt`): the verse on a soft square card, about 1080x1080, with a small accent
 * rule, the reference and a "Word" signature. Layout maths is pure (`layoutVerse`, unit tested); `renderVerseImage`
 * draws it on a canvas and `shareVerseImage` hands the PNG to the Web Share sheet, falling back to a download.
 */

export const IMAGE_SIZE = 1080;

export interface VerseImageColors {
  background: string;
  foreground: string;
  accent: string;
}

export interface VerseLayout {
  /** Final text size in px. */
  fontSize: number;
  lineHeight: number;
  lines: string[];
  /** Top of the text block (vertically centred in the text area). */
  textTop: number;
  margin: number;
  ruleY: number;
  refY: number;
  sigY: number;
}

/** Greedy word wrap with a measuring function (px width of a string at the current font). */
export function wrapLines(text: string, maxWidth: number, measure: (s: string) => number): string[] {
  const lines: string[] = [];
  for (const para of text.split('\n')) {
    let cur = '';
    for (const word of para.split(/\s+/).filter(Boolean)) {
      const next = cur ? `${cur} ${word}` : word;
      if (cur && measure(next) > maxWidth) {
        lines.push(cur);
        cur = word;
      } else cur = next;
    }
    lines.push(cur);
  }
  return lines;
}

/** Android `renderVerseBitmap` geometry: shrink the text from 6% to 3% of the size until it fits above the reference. */
export function layoutVerse(text: string, measureAt: (fontSize: number, s: string) => number, size = IMAGE_SIZE): VerseLayout {
  const margin = size * 0.1;
  const textWidth = size - 2 * margin;
  const top = size * 0.16;
  const bottomReserved = size * 0.26;
  const maxHeight = size - top - bottomReserved;
  const minSize = size * 0.03;
  let fontSize = size * 0.06;
  let lines: string[];
  let height: number;
  for (;;) {
    lines = wrapLines(text, textWidth, (s) => measureAt(fontSize, s));
    height = lines.length * fontSize * 1.25;
    if (height <= maxHeight || fontSize <= minSize) break;
    fontSize -= size * 0.002;
  }
  const ruleY = size - bottomReserved + size * 0.03;
  return {
    fontSize,
    lineHeight: fontSize * 1.25,
    lines,
    textTop: top + Math.max(0, maxHeight - height) / 2,
    margin,
    ruleY,
    refY: ruleY + size * 0.075,
    sigY: size - size * 0.05,
  };
}

/** Colours from the active theme's CSS tokens (so the image matches light, dark and AMOLED). */
export function themeColors(el: Element = document.documentElement): VerseImageColors {
  const cs = getComputedStyle(el);
  const v = (name: string, fallback: string) => cs.getPropertyValue(name).trim() || fallback;
  return { background: v('--surface-1', v('--bg', '#fbf7ee')), foreground: v('--text', '#1d1b16'), accent: v('--primary', '#8a6a1f') };
}

const SERIF = '"Source Serif 4", Georgia, serif';
const SANS = 'system-ui, -apple-system, "Segoe UI", sans-serif';

export function renderVerseImage(text: string, label: string, colors: VerseImageColors, size = IMAGE_SIZE): HTMLCanvasElement {
  const canvas = document.createElement('canvas');
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Canvas is not available');
  ctx.fillStyle = colors.background;
  ctx.fillRect(0, 0, size, size);
  const layout = layoutVerse(
    text,
    (fs, s) => {
      ctx.font = `${fs}px ${SERIF}`;
      return ctx.measureText(s).width;
    },
    size,
  );
  ctx.textAlign = 'center';
  ctx.textBaseline = 'alphabetic';
  ctx.fillStyle = colors.foreground;
  ctx.font = `${layout.fontSize}px ${SERIF}`;
  layout.lines.forEach((line, i) => ctx.fillText(line, size / 2, layout.textTop + i * layout.lineHeight + layout.fontSize * 0.95));
  ctx.strokeStyle = colors.accent;
  ctx.lineWidth = size * 0.004;
  ctx.beginPath();
  ctx.moveTo(size / 2 - size * 0.04, layout.ruleY);
  ctx.lineTo(size / 2 + size * 0.04, layout.ruleY);
  ctx.stroke();
  ctx.fillStyle = colors.foreground;
  ctx.font = `bold ${size * 0.04}px ${SERIF}`;
  ctx.fillText(label, size / 2, layout.refY);
  ctx.fillStyle = colors.accent;
  ctx.font = `${size * 0.028}px ${SANS}`;
  (ctx as CanvasRenderingContext2D & { letterSpacing?: string }).letterSpacing = `${size * 0.028 * 0.15}px`;
  ctx.fillText('Word', size / 2, layout.sigY);
  return canvas;
}

export function canvasToPng(canvas: HTMLCanvasElement): Promise<Blob> {
  return new Promise((resolve, reject) => canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('Could not create the image'))), 'image/png'));
}

export function verseImageFileName(label: string): string {
  return `${label.replace(/[^\w]+/g, '-').replace(/^-+|-+$/g, '').toLowerCase() || 'verse'}.png`;
}

export type VerseImageResult = 'shared' | 'downloaded' | 'cancelled';

/** Renders the image and shares it as a file when the browser can, else downloads it. */
export async function shareVerseImage(text: string, label: string): Promise<VerseImageResult> {
  await document.fonts?.ready?.catch(() => undefined);
  const blob = await canvasToPng(renderVerseImage(text, label, themeColors()));
  const file = new File([blob], verseImageFileName(label), { type: 'image/png' });
  if (typeof navigator.share === 'function' && navigator.canShare?.({ files: [file] })) {
    try {
      await navigator.share({ files: [file], title: label });
      return 'shared';
    } catch (e) {
      if (e instanceof DOMException && e.name === 'AbortError') return 'cancelled';
    }
  }
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = file.name;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
  return 'downloaded';
}
