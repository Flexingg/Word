/** Port of Android `Slugs` (file names, short ids, content hash). `slugify` / `safeFileName` are shared with the zip export. */
import { safeFileName, slugify } from '../notes/export';
import { sha256 } from './sha256';

export { safeFileName, slugify, sha256 };

/** First 8 hex characters of a uuid (dashes removed), like Android `Slugs.shortId` (letters and digits, any script). */
export function shortId(id: string): string {
  const hex = [...id].filter((c) => /[\p{L}\p{Nd}]/u.test(c)).join('').toLowerCase();
  return hex.slice(0, 8) || '00000000';
}
