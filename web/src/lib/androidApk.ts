/**
 * Where an Android visitor downloads the app: the newest `word-play-…apk` on the GitHub "nightly" pre-release.
 * The file name carries the build number, so it is looked up through the GitHub API (unauthenticated, 60 requests
 * per hour per IP, cached for the session). If the lookup fails (offline, rate limit, or the few seconds while CI
 * replaces the release), the link falls back to the release page, where the APK is one tap away.
 */
export const REPO = 'Flexingg/Word';
export const NIGHTLY_PAGE = `https://github.com/${REPO}/releases/tag/nightly`;
const API = `https://api.github.com/repos/${REPO}/releases/tags/nightly`;
const CACHE_KEY = 'word.androidApk';

export interface ApkLink {
  url: string;
  /** e.g. "0.0.0-nightly.93"; null when only the release page is known. */
  version: string | null;
  /** Size in MB, rounded; null when unknown. */
  sizeMb: number | null;
}

export const FALLBACK: ApkLink = { url: NIGHTLY_PAGE, version: null, sizeMb: null };

/** True on Android browsers (phones and tablets), including Chrome's "desktop site" mode when it keeps the token. */
export function isAndroid(ua: string = typeof navigator === 'undefined' ? '' : navigator.userAgent): boolean {
  return /\bAndroid\b/i.test(ua);
}

interface Asset {
  name: string;
  browser_download_url: string;
  size: number;
}

/** Picks the Play-flavor APK from a release's assets. */
export function pickApk(assets: readonly Asset[]): ApkLink | null {
  const a = assets.find((x) => /^word-play-.+\.apk$/i.test(x.name));
  if (!a) return null;
  const version = a.name.replace(/^word-play-/i, '').replace(/\.apk$/i, '');
  return { url: a.browser_download_url, version, sizeMb: Math.round(a.size / 1_000_000) };
}

function readCache(): ApkLink | null {
  try {
    const raw = sessionStorage.getItem(CACHE_KEY);
    return raw ? (JSON.parse(raw) as ApkLink) : null;
  } catch {
    return null;
  }
}

function writeCache(link: ApkLink) {
  try {
    sessionStorage.setItem(CACHE_KEY, JSON.stringify(link));
  } catch {
    /* storage unavailable: just look it up again next time */
  }
}

/** Resolves the direct APK link, or [FALLBACK]. Never throws. */
export async function resolveApk(fetchImpl: typeof fetch = fetch): Promise<ApkLink> {
  const cached = readCache();
  if (cached) return cached;
  try {
    const res = await fetchImpl(API, { headers: { Accept: 'application/vnd.github+json' } });
    if (!res.ok) return FALLBACK;
    const body = (await res.json()) as { assets?: Asset[] };
    const link = pickApk(body.assets ?? []);
    if (!link) return FALLBACK;
    writeCache(link);
    return link;
  } catch {
    return FALLBACK;
  }
}
