import { cleanOcrText } from './transcript';

/** Recognizes the text in a photo. The default engine is tesseract.js, loaded on first use. */
export interface OcrEngine {
  recognize(image: Blob, onProgress?: (fraction: number, status: string) => void): Promise<string>;
}

/** Approximate size of the English language data + wasm core downloaded on first use. */
export const OCR_DOWNLOAD_MB = 10;
const READY_KEY = 'word.ocr.ready';

/** True once a scan has completed on this device (the language data then sits in IndexedDB and works offline). */
export function ocrDownloaded(): boolean {
  try {
    return localStorage.getItem(READY_KEY) === '1';
  } catch {
    return false;
  }
}
function markDownloaded() {
  try {
    localStorage.setItem(READY_KEY, '1');
  } catch {
    /* private mode */
  }
}

declare global {
  interface Window {
    /** Dev/test seam: an engine installed by e2e (`addInitScript`) so no language data is downloaded. Ignored in production builds. */
    __wordOcr?: OcrEngine;
  }
}

const MAX_SIDE = 2200;

/** Phone photos are 12 MP+; recognition is no better above ~2200px and much slower, so shrink them first (best effort). */
async function downscale(image: Blob): Promise<Blob> {
  try {
    if (typeof createImageBitmap !== 'function' || typeof document === 'undefined') return image;
    const bmp = await createImageBitmap(image);
    const scale = Math.min(1, MAX_SIDE / Math.max(bmp.width, bmp.height));
    if (scale >= 1) {
      bmp.close();
      return image;
    }
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(bmp.width * scale);
    canvas.height = Math.round(bmp.height * scale);
    canvas.getContext('2d')?.drawImage(bmp, 0, 0, canvas.width, canvas.height);
    bmp.close();
    return await new Promise<Blob>((res) => canvas.toBlob((b) => res(b ?? image), 'image/png'));
  } catch {
    return image;
  }
}

const tesseractEngine: OcrEngine = {
  async recognize(image, onProgress) {
    // Dynamic import: tesseract.js stays out of the main bundle and out of the notes chunk until a scan starts.
    const { createWorker } = await import('tesseract.js');
    const worker = await createWorker('eng', 1, {
      logger: (m: { status: string; progress: number }) => onProgress?.(m.progress, m.status),
    });
    try {
      const { data } = await worker.recognize(await downscale(image));
      return data.text;
    } finally {
      await worker.terminate();
    }
  },
};

export function getOcrEngine(): OcrEngine {
  if (import.meta.env.DEV && typeof window !== 'undefined' && window.__wordOcr) return window.__wordOcr;
  return tesseractEngine;
}

/** Scans a photo and returns tidied text (possibly empty). */
export async function scanSlide(image: Blob, onProgress?: (fraction: number, status: string) => void): Promise<string> {
  const text = await getOcrEngine().recognize(image, onProgress);
  markDownloaded();
  return cleanOcrText(text);
}
