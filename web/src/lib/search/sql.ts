/** Query execution against search.db through a minimal runner, so the SQL lives in one place and stays testable. */
import { buildFtsQuery, scopeRange } from './query';
import { HL_CLOSE, HL_OPEN, type LexiconHit, type Scope, type VerseHit } from './types';

export interface SqlRunner {
  all(sql: string, bind?: (string | number)[]): Record<string, unknown>[];
}

const hl = `'${HL_OPEN}','${HL_CLOSE}'`;

/** Ranked full text hits with the matched words marked. Phrases, OR and prefixes are handled by `buildFtsQuery`. */
export function searchVerses(db: SqlRunner, q: string, scope: Scope, limit: number, offset: number): VerseHit[] {
  const match = buildFtsQuery(q);
  if (!match) return [];
  const { min, max } = scopeRange(scope);
  try {
    return db
      .all(
        `SELECT rowid AS id, highlight(verses_fts, 0, ${hl}) AS text FROM verses_fts
         WHERE verses_fts MATCH ? AND rowid BETWEEN ? AND ? ORDER BY rank, rowid LIMIT ? OFFSET ?`,
        [match, min, max, limit, offset],
      )
      .map((r) => ({ id: Number(r.id), text: String(r.text) }));
  } catch {
    return []; // malformed expression: no results rather than an error screen
  }
}

/** Plain verse texts by id (chunked to stay under SQLite's variable limit). */
export function verseTexts(db: SqlRunner, ids: readonly number[]): Record<number, string> {
  const out: Record<number, string> = {};
  for (let i = 0; i < ids.length; i += 500) {
    const chunk = ids.slice(i, i + 500);
    const rows = db.all(`SELECT id, text FROM verses WHERE id IN (${chunk.map(() => '?').join(',')})`, chunk);
    for (const r of rows) out[Number(r.id)] = String(r.text);
  }
  return out;
}

const toLexicon = (r: Record<string, unknown>): LexiconHit => ({
  strongs: String(r.strongs),
  lemma: String(r.lemma),
  translit: String(r.translit),
  definition: String(r.definition),
});

/** Lemma / transliteration / definition search; an exact Strong's code (if given) comes first. */
export function searchLexicon(db: SqlRunner, q: string, limit: number, code?: string): LexiconHit[] {
  const out: LexiconHit[] = [];
  if (code) {
    out.push(...db.all('SELECT strongs, lemma, translit, definition FROM lexicon WHERE strongs = ?', [code]).map(toLexicon));
  }
  const match = code ? null : buildFtsQuery(q);
  if (match) {
    try {
      const rows = db.all(
        `SELECT l.strongs, l.lemma, l.translit, l.definition FROM lexicon_fts f JOIN lexicon l ON l.rowid = f.rowid
         WHERE lexicon_fts MATCH ? ORDER BY bm25(lexicon_fts, 8, 6, 1) LIMIT ?`,
        [match, limit],
      );
      for (const r of rows.map(toLexicon)) if (!out.some((o) => o.strongs === r.strongs)) out.push(r);
    } catch {
      /* ignore */
    }
  }
  return out.slice(0, limit);
}
