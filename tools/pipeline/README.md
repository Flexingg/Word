# Word content pipeline

Builds `out/bible.db`, the SQLite file shipped in the Android app's `assets/` and opened with `Room.createFromAsset`.

```
python3 build_bible_db.py        # ~3-5 min (difflib alignment); downloads are cached in .cache/
python3 validate.py              # sanity checks, exit 1 on failure
```
Python 3.12 stdlib only. Options: `--src` (WordWideWeb checkout, default `~/Desktop/WordWideWeb`), `--out`, `--min-votes` (cross-ref threshold, default 1).

## Sources
| What | Source | Licence |
|---|---|---|
| Verse text + Strong's tags | WordWideWeb `bibles/BSB` | BSB: public domain |
| Section headings, paragraph/poetry layout, footnotes | eBible.org `engbsb_usfm.zip` | BSB: public domain |
| Lexicon | WordWideWeb `lexicon/*.md` | Strong's: public domain |
| Cross-references | OpenBible.info `cross-references.zip` | CC-BY 4.0, attribution required (stored in `meta`) |
| Plans | WordWideWeb `plans/*.json` | Apache-2.0 |

**Important data finding:** the WordWideWeb text is the *older* Berean Study Bible; eBible's USFM is the 2023 *Berean Standard Bible* revision. About 20% of verses (6,424) are worded slightly differently, and 16 verses that WordWideWeb has (e.g. Matt 17:21, Acts 8:37) are omitted from the 2023 text. The text always comes from WordWideWeb. Headings, paragraph breaks and footnotes are mapped onto it with a word-level diff (`difflib`): exact for 24,615 verses, fuzzy for 6,424, and for 47 badly diverging verses only the verse-start layout is applied (footnote anchored at end of verse). Every verse is present exactly once and the numbering matches the USFM 1:1 (no verse in USFM missing from WordWideWeb).

## Schema (user_version = 1)
All tables have an explicit primary key, INTEGER/TEXT only, `NOT NULL` everywhere (empty string instead of NULL), and index names follow Room's `index_<table>_<cols>` convention. See `SCHEMA` in `build_bible_db.py` for the exact DDL; mirror it in the Room entities (Room validates columns, types, nullability, primary keys and declared indices against the asset; extra tables are fine and `room_master_table` is not required for pre-packaged DBs).

```
books(id PK 1..66, osis, name, abbrev, testament 'OT'|'NT', chapter_count, aliases)   -- aliases: comma list incl. osis, abbrev, name, name without spaces ("1John"), "Jn,Jhn,Joh", ...
chapters(book, chapter, PK(book,chapter), verse_count)
verses(id PK = book*1000000 + chapter*1000 + verse, book, chapter, verse, text, tokens, para)
headings(id PK, verse_id, level, text)       idx verse_id    -- heading is shown BEFORE the verse; several per verse possible, order by id
footnotes(id PK, verse_id, marker, pos, text) idx verse_id   -- marker 'a','b',.. per verse; pos = char offset in verses.text after which the marker goes
verses_fts  FTS4 virtual table (text, tokenize=porter), docid = verses.id
lexicon(strongs PK 'G26', lemma, translit, pronunciation, definition, derivation, see_also)
strongs_occ(strongs, verse_id, PK(strongs, verse_id)) WITHOUT ROWID    -- reverse concordance, distinct verses
cross_refs(from_verse, to_start, to_end, votes, PK(from_verse,to_start,to_end)) WITHOUT ROWID
plans(id PK, name, description, total_days, icon, json)
meta(key PK, value)
```

### FTS: use FTS4, not FTS5
Room natively supports `@Fts4` entities, not FTS5 (which would need raw queries and is not in every Android SQLite build). `verses_fts` is a standalone FTS4 table (no external content) with the `porter` tokenizer, so "loved" matches "love". Its text is the verse text with every non-word character replaced by a space, because the FTS3/4 `porter`/`simple` tokenizers treat non-ASCII bytes (curly quotes, em dashes) as letters and would glue them to words. **Normalise the user query the same way** (`replace(Regex("[^\\w]|_"), " ")`) before building the MATCH expression. Join: `SELECT v.* FROM verses v JOIN verses_fts ON verses_fts.docid = v.id WHERE verses_fts MATCH ?`. Declare in Room as `@Fts4(tokenizer = FtsOptions.TOKENIZER_PORTER) @Entity(tableName="verses_fts") class VerseFts(@ColumnInfo(name="text") val text: String)` (with `@PrimaryKey @ColumnInfo(name="rowid") val rowId: Int`).

### verses.tokens encoding (compact JSON array)
`text` is the clean readable string. `tokens` is the same verse split into phrases, each carrying the Strong's code of the English word/phrase it translates. Elements:

| element | meaning |
|---|---|
| `"text"` (plain string) | untagged, not supplied |
| `["text","G1161"]` | phrase with Strong's code (`H`/`G` + number, key into `lexicon`/`strongs_occ`) |
| `["text",null,1]` or `["text","G5100",1]` | supplied word(s) (the translators' `[man]`): render italic |
| `[n]` (array holding one integer) | line break, new line starts with flags `n` (same bits as `verses.para`) |

Spacing is already in the strings: each token carries its own leading space, so **concatenating the token texts, with each `[n]` counted as one space, gives exactly `verses.text`** (checked for every verse by `validate.py`). Breaks therefore render as a newline in place of that space. When a line break splits a tagged phrase, both halves repeat the Strong's code. `{braces}` from the source are dropped (plain text).

### verses.para / break flags
Bits 0-2: poetry indent level (0 = prose, 1 = `\q1`/`\li1`, 2 = `\q2`...). Bit 8: verse/line starts a new paragraph. Bit 16: blank line (stanza break) before, only emitted for poetry. For `para`, the flags apply to the beginning of the verse; a verse with `para = 0` continues the current line/paragraph. Example: `17` = poetry level 1 after a stanza break; `8` = prose paragraph start.

### headings.level
1 = major division (`\ms1`, e.g. "BOOK I" of the Psalms), 2 = section heading (`\s1`), 3 = sub-heading (`\s2`), 4 = acrostic letter (Psalm 119 "ALEPH"). Parallel-passage lists (`\r`) are dropped. Psalm superscriptions (`\d`) are NOT stored as headings because in the WordWideWeb text they are already the first sentence of verse 1.

### cross_refs
`to_start..to_end` is a verse-id range (equal for a single verse). Only votes >= 1 are kept (3,521 zero/negative rows dropped, 5 unresolvable rows dropped). Rank by `votes DESC`. No extra index is needed: the clustered PK is led by `from_verse`.

### lexicon
`definition` is Markdown. Strong's references stay as `[[G25]]` for the app to turn into links. `derivation` is the leading "from [[G25]]"-style clause when the definition starts with one (heuristic, may be empty). `see_also` is a comma-separated list of codes. Text is NFC normalised.

### Known source problems handled
* Deut 32:43 and Ps 145:13 in WordWideWeb have scraped interlinear junk (Hebrew, "OpenBible.com") glued into the verse; those two verse lines are rebuilt from the USFM instead (Strong's tags there are word-level and a little noisier).
* Per-book index pages `BER-X/X.md` and `Holy Bible.md` are ignored.
