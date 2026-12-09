import { describe, expect, it, vi } from 'vitest';
import { FALLBACK, isAndroid, pickApk, resolveApk } from './androidApk';

// The unit tests run in Node, which has no sessionStorage.
const store = new Map<string, string>();
Object.assign(globalThis, {
  sessionStorage: {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => void store.set(k, v),
    clear: () => store.clear(),
  },
});

describe('androidApk', () => {
  it('detects Android user agents', () => {
    expect(isAndroid('Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36')).toBe(true);
    expect(isAndroid('Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15')).toBe(false);
    expect(isAndroid('Mozilla/5.0 (X11; Linux x86_64) Chrome/131 Safari/537.36')).toBe(false);
  });

  it('picks the play APK, not the bundle or checksums', () => {
    const link = pickApk([
      { name: 'SHA256SUMS', browser_download_url: 'u0', size: 200 },
      { name: 'word-play-0.0.0-nightly.93.aab', browser_download_url: 'u1', size: 47_000_000 },
      { name: 'word-play-0.0.0-nightly.93.apk', browser_download_url: 'u2', size: 62_969_218 },
    ]);
    expect(link).toEqual({ url: 'u2', version: '0.0.0-nightly.93', sizeMb: 63 });
    expect(pickApk([{ name: 'word-play-1.aab', browser_download_url: 'x', size: 1 }])).toBeNull();
  });

  it('falls back to the release page when the lookup fails', async () => {
    sessionStorage.clear();
    const failing = vi.fn().mockResolvedValue({ ok: false });
    expect(await resolveApk(failing as unknown as typeof fetch)).toEqual(FALLBACK);
    const throwing = vi.fn().mockRejectedValue(new Error('offline'));
    expect(await resolveApk(throwing as unknown as typeof fetch)).toEqual(FALLBACK);
  });

  it('caches a successful lookup for the session', async () => {
    sessionStorage.clear();
    const ok = vi.fn().mockResolvedValue({
      ok: true,
      json: async () => ({ assets: [{ name: 'word-play-0.0.0-nightly.94.apk', browser_download_url: 'u', size: 1_000_000 }] }),
    });
    const f = ok as unknown as typeof fetch;
    expect((await resolveApk(f)).url).toBe('u');
    expect((await resolveApk(f)).url).toBe('u');
    expect(ok).toHaveBeenCalledTimes(1);
  });
});
