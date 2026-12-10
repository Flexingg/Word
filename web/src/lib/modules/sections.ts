/** Largest section kept as one record: longer chapters are split (Android `ModuleWriter.MAX_SECTION_CHARS`). */
export const MAX_SECTION_CHARS = 180_000;

/** Splits any section exceeding `limit` cleanly along `\n` block boundaries (Android `splitLargeSection`). */
export function splitLargeSection(title: string, raw: string, limit = MAX_SECTION_CHARS): [string, string][] {
  const baseTitle = title.slice(0, 200);
  if (raw.length <= limit) return [[baseTitle, raw]];
  const chunks: string[] = [];
  let cur = '';
  for (const line of raw.split('\n')) {
    if (line.length > limit) {
      if (cur !== '') {
        chunks.push(cur);
        cur = '';
      }
      let start = 0;
      while (start < line.length) {
        let end = Math.min(start + limit, line.length);
        if (end < line.length) {
          const sp = line.lastIndexOf(' ', end - 1);
          if (sp > start + Math.floor(limit / 2)) end = sp;
        }
        chunks.push(line.slice(start, end).trim());
        start = end;
        while (start < line.length && line[start] === ' ') start++;
      }
      continue;
    }
    const needed = cur === '' ? line.length : cur.length + 1 + line.length;
    if (needed > limit && cur !== '') {
      chunks.push(cur);
      cur = '';
    }
    cur = cur !== '' ? `${cur}\n${line}` : line;
  }
  if (cur !== '') chunks.push(cur);
  if (chunks.length === 0) return [[baseTitle, '']];
  return chunks.map((body, idx) => {
    if (idx === 0) return [baseTitle, body];
    const suffix = ` (${idx + 1})`;
    return [baseTitle.slice(0, 200 - suffix.length) + suffix, body];
  });
}
