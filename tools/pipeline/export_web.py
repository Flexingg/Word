#!/usr/bin/env python3
"""Export bible.db (+ audio manifest/timings) to static, cache-friendly files for the web app.

    python3 tools/pipeline/export_web.py [--db PATH] [--out web/public/content] [--check-only]

Python stdlib only. Output (all JSON is minified UTF-8; see web/AGENTS.md for the TypeScript view of each):

    meta.json                         version hash (sha256 of every other file), counts, licences, audio base URL
    books.json                        [{id, osis, name, abbrev, testament, chapters, aliases[], verses[]}]  (verses[i] = verse count of chapter i+1)
    chapters/{book}/{chapter}.json    {book, chapter, verses:[{id, v, p, t}], headings:[{v, l, t}], footnotes:[{v, m, pos, t}]}
                                      t = compact tokens exactly as in bible.db (see tools/pipeline/README.md)
    xrefs/{book}/{chapter}.json       {"43003016": [[toStart, toEnd, votes], ...]}  top 20 per verse by votes
    lexicon/{H|G}/{lo}-{hi}.json      {"H430": {lemma, translit, pron, def, deriv, see:[...]}}   100 numbers per shard
    strongs/{H|G}/{lo}-{hi}.json      {"G25": [firstVerseId, delta, delta, ...]}   occurrence verse ids, delta encoded ascending
    plans/index.json, plans/{id}.json plan summaries and the full WordWideWeb-format plan
    files.json                        offline file list: {version, count, bytes, searchDbBytes, files:[{p, b}]} (all JSON except meta.json)
    audio/manifest.json               {baseUrl, chapters: {"43003": {file: "John_3", d: seconds, b: bytes}}}
    audio/timings/{book}/{chapter}.json   [verse 1 start ms, verse 2 start ms, ...]
    search.db                         SQLite for sqlite-wasm: verses + verses_fts (fts5), lexicon + lexicon_fts, books

bible.db is generated and not committed; it is located via --db, $WORD_BIBLE_DB, tools/pipeline/out/bible.db, or the same
path in the main git worktree (so agents working in `git worktree`s can export without copying the database).
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import sqlite3
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
XREF_TOP_N = 20
LEXICON_SHARD = 100
AUDIO_BASE_URL = "https://pub-7ee87394d6934e9cad8cab2a142c6586.r2.dev"
EXPECTED = {"verses": 31102, "books": 66, "chapters": 1189}


def repo_roots() -> list[Path]:
    """This checkout, then the main git worktree (they differ inside `git worktree`s)."""
    roots = [REPO]
    try:
        common = subprocess.run(
            ["git", "rev-parse", "--path-format=absolute", "--git-common-dir"],
            cwd=REPO, capture_output=True, text=True, check=True,
        ).stdout.strip()
        if Path(common).parent != REPO:
            roots.append(Path(common).parent)
    except Exception:
        pass
    return roots


def find_db(explicit: str | None) -> Path:
    cands: list[Path] = []
    if explicit:
        cands.append(Path(explicit))
    if os.environ.get("WORD_BIBLE_DB"):
        cands.append(Path(os.environ["WORD_BIBLE_DB"]))
    cands += [r / "tools/pipeline/out/bible.db" for r in repo_roots()]
    for c in cands:
        if c.is_file():
            return c
    sys.exit("bible.db not found. Tried:\n  " + "\n  ".join(map(str, cands)) +
             "\nBuild it with tools/pipeline/build_bible_db.py or pass --db / set WORD_BIBLE_DB.")


def find_audio_file(name: str) -> Path:
    for r in repo_roots():
        p = r / "tools/audio" / name
        if p.is_file():
            return p
    sys.exit(f"tools/audio/{name} not found")


def dump(path: Path, obj) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")


def shard_name(num: int) -> str:
    lo = num // LEXICON_SHARD * LEXICON_SHARD
    return f"{lo}-{lo + LEXICON_SHARD - 1}"


def split_strongs(code: str) -> tuple[str, int]:
    m = re.fullmatch(r"([GH])(\d+)[a-z]?", code)
    if not m:
        raise ValueError(f"unexpected Strong's code {code!r}")
    return m.group(1), int(m.group(2))


def export(db_path: Path, out: Path) -> dict:
    t0 = time.time()
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    db = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
    db.row_factory = sqlite3.Row

    # ---- books ---------------------------------------------------------------------------------------------------
    chapter_counts: dict[int, list[int]] = {}
    for r in db.execute("SELECT book, chapter, verse_count FROM chapters ORDER BY book, chapter"):
        chapter_counts.setdefault(r["book"], []).append(r["verse_count"])
    books = []
    for r in db.execute("SELECT * FROM books ORDER BY id"):
        vc = chapter_counts[r["id"]]
        assert len(vc) == r["chapter_count"], (r["name"], len(vc), r["chapter_count"])
        books.append({
            "id": r["id"], "osis": r["osis"], "name": r["name"], "abbrev": r["abbrev"], "testament": r["testament"],
            "chapters": r["chapter_count"], "aliases": [a for a in r["aliases"].split(",") if a], "verses": vc,
        })
    dump(out / "books.json", books)
    bundled = REPO / "web/src/lib/bible/books.json"
    if out.resolve() == (REPO / "web/public/content").resolve() and bundled.parent.is_dir():
        # The same table is bundled into the app (src/lib/bible/books.ts) so reference parsing needs no fetch.
        dump(bundled, books)

    # ---- chapters ------------------------------------------------------------------------------------------------
    headings: dict[int, list] = {}
    for r in db.execute("SELECT verse_id, level, text FROM headings ORDER BY id"):
        headings.setdefault(r["verse_id"], []).append({"v": r["verse_id"] % 1000, "l": r["level"], "t": r["text"]})
    footnotes: dict[int, list] = {}
    for r in db.execute("SELECT verse_id, marker, pos, text FROM footnotes ORDER BY id"):
        footnotes.setdefault(r["verse_id"], []).append(
            {"v": r["verse_id"] % 1000, "m": r["marker"], "pos": r["pos"], "t": r["text"]})
    chapters: dict[tuple[int, int], dict] = {}
    for r in db.execute("SELECT id, book, chapter, verse, tokens, para FROM verses ORDER BY id"):
        ch = chapters.setdefault((r["book"], r["chapter"]), {
            "book": r["book"], "chapter": r["chapter"], "verses": [], "headings": [], "footnotes": []})
        ch["verses"].append({"id": r["id"], "v": r["verse"], "p": r["para"], "t": json.loads(r["tokens"])})
        ch["headings"] += headings.get(r["id"], [])
        ch["footnotes"] += footnotes.get(r["id"], [])
    for (b, c), obj in chapters.items():
        dump(out / "chapters" / str(b) / f"{c}.json", obj)

    # ---- cross references ----------------------------------------------------------------------------------------
    xr: dict[tuple[int, int], dict[str, list]] = {}
    cur_from = None
    cur: list = []

    def flush() -> None:
        if cur_from is None:
            return
        cur.sort(key=lambda x: -x[2])
        b, c = cur_from // 1_000_000, cur_from // 1000 % 1000
        xr.setdefault((b, c), {})[str(cur_from)] = cur[:XREF_TOP_N]

    for r in db.execute("SELECT from_verse, to_start, to_end, votes FROM cross_refs ORDER BY from_verse"):
        if r["from_verse"] != cur_from:
            flush()
            cur_from, cur = r["from_verse"], []
        cur.append([r["to_start"], r["to_end"], r["votes"]])
    flush()
    for (b, c), obj in xr.items():
        dump(out / "xrefs" / str(b) / f"{c}.json", obj)

    # ---- lexicon + strongs occurrences ---------------------------------------------------------------------------
    lex: dict[tuple[str, str], dict] = {}
    for r in db.execute("SELECT * FROM lexicon ORDER BY strongs"):
        lang, n = split_strongs(r["strongs"])
        lex.setdefault((lang, shard_name(n)), {})[r["strongs"]] = {
            "lemma": r["lemma"], "translit": r["translit"], "pron": r["pronunciation"], "def": r["definition"],
            "deriv": r["derivation"], "see": [s for s in r["see_also"].split(",") if s],
        }
    for (lang, name), obj in lex.items():
        dump(out / "lexicon" / lang / f"{name}.json", obj)

    occ: dict[tuple[str, str], dict[str, list[int]]] = {}
    prev_occ: dict[str, int] = {}
    for r in db.execute("SELECT strongs, verse_id FROM strongs_occ ORDER BY strongs, verse_id"):
        lang, n = split_strongs(r["strongs"])
        lst = occ.setdefault((lang, shard_name(n)), {}).setdefault(r["strongs"], [])
        lst.append(r["verse_id"] - prev_occ.get(r["strongs"], 0))
        prev_occ[r["strongs"]] = r["verse_id"]
    for (lang, name), obj in occ.items():
        dump(out / "strongs" / lang / f"{name}.json", obj)

    # ---- plans ---------------------------------------------------------------------------------------------------
    plan_index = []
    for r in db.execute("SELECT * FROM plans ORDER BY id"):
        plan_index.append({"id": r["id"], "name": r["name"], "description": r["description"],
                           "totalDays": r["total_days"], "icon": r["icon"]})
        dump(out / "plans" / f"{r['id']}.json", json.loads(r["json"]))
    dump(out / "plans" / "index.json", plan_index)

    # ---- audio ---------------------------------------------------------------------------------------------------
    name_to_id = {b["name"]: b["id"] for b in books}
    manifest = json.loads(find_audio_file("manifest.json").read_text(encoding="utf-8"))
    audio_chapters = {}
    for m in manifest:
        cid = name_to_id[m["book"]] * 1000 + m["chapter"]
        audio_chapters[str(cid)] = {"file": m["file"].rsplit(".", 1)[0], "d": round(m["duration"], 3), "b": m["bytes"]}
    dump(out / "audio" / "manifest.json", {"baseUrl": AUDIO_BASE_URL, "ext": ["opus", "mp3"], "chapters": audio_chapters})
    timings = json.loads(find_audio_file("timings.json").read_text(encoding="utf-8"))
    n_timings = 0
    for key, starts in timings.items():
        book_name, chap = key.rsplit("_", 1)
        b = name_to_id[book_name.replace("_", " ")]
        dump(out / "audio" / "timings" / str(b) / f"{int(chap)}.json", starts)
        n_timings += 1

    # ---- search.db -----------------------------------------------------------------------------------------------
    build_search_db(db, out / "search.db", books)
    db.close()

    # ---- validation + meta ---------------------------------------------------------------------------------------
    counts = validate(out, books, chapters)
    version = tree_hash(out)
    meta = {
        "version": version,
        "counts": {**counts, "audioChapters": len(audio_chapters), "timedChapters": n_timings,
                   "lexicon": sum(len(o) for o in lex.values()), "plans": len(plan_index)},
        "audioBaseUrl": AUDIO_BASE_URL,
        "xrefTopN": XREF_TOP_N,
        "lexiconShard": LEXICON_SHARD,
        "bible": "Berean Bible (BSB), public domain",
        "crossRefs": "Cross-reference data from OpenBible.info, licensed CC-BY 4.0 (https://www.openbible.info/labs/cross-references/).",
        "strongs": "Strong's Hebrew and Greek lexicon data is in the public domain.",
    }
    dump(out / "meta.json", meta)
    write_file_list(out, version)
    files = [p for p in out.rglob("*") if p.is_file()]
    total = sum(p.stat().st_size for p in files)
    print(f"exported {len(files)} files, {total/1e6:.1f} MB, version {version}, search.db "
          f"{(out/'search.db').stat().st_size/1e6:.1f} MB, in {time.time()-t0:.1f}s")
    return meta


def build_search_db(src: sqlite3.Connection, path: Path, books: list[dict]) -> None:
    dst = sqlite3.connect(path)
    dst.executescript("""
        PRAGMA page_size = 4096;
        CREATE TABLE books (id INTEGER PRIMARY KEY, osis TEXT NOT NULL, name TEXT NOT NULL, testament TEXT NOT NULL);
        CREATE TABLE verses (id INTEGER PRIMARY KEY, text TEXT NOT NULL);
        CREATE TABLE lexicon (strongs TEXT PRIMARY KEY, lemma TEXT NOT NULL, translit TEXT NOT NULL, definition TEXT NOT NULL);
    """)
    dst.executemany("INSERT INTO books VALUES (?,?,?,?)", [(b["id"], b["osis"], b["name"], b["testament"]) for b in books])
    dst.executemany("INSERT INTO verses VALUES (?,?)", src.execute("SELECT id, text FROM verses ORDER BY id").fetchall())
    # Definitions are Markdown with a long tail; search only needs the gist (full text lives in lexicon shards).
    rows = []
    for r in src.execute("SELECT strongs, lemma, translit, definition FROM lexicon ORDER BY strongs"):
        d = re.sub(r"\[\[([GH]\d+)\]\]", r"\1", r["definition"]).replace("**", "")
        d = re.sub(r"\s+", " ", d).strip()
        if len(d) > 200:
            d = d[:200].rsplit(" ", 1)[0] + "…"
        rows.append((r["strongs"], r["lemma"], r["translit"], d))
    dst.executemany("INSERT INTO lexicon VALUES (?,?,?,?)", rows)
    dst.executescript("""
        CREATE VIRTUAL TABLE verses_fts USING fts5(text, content='verses', content_rowid='id', tokenize='porter unicode61 remove_diacritics 2', detail='full', columnsize=0);
        INSERT INTO verses_fts(rowid, text) SELECT id, text FROM verses;
        INSERT INTO verses_fts(verses_fts) VALUES('optimize');
        CREATE VIRTUAL TABLE lexicon_fts USING fts5(lemma, translit, definition, content='lexicon', content_rowid='rowid', tokenize='unicode61 remove_diacritics 2', columnsize=0);
        INSERT INTO lexicon_fts(rowid, lemma, translit, definition) SELECT rowid, lemma, translit, definition FROM lexicon;
        INSERT INTO lexicon_fts(lexicon_fts) VALUES('optimize');
        PRAGMA user_version = 1;
    """)
    dst.commit()
    dst.execute("VACUUM")
    dst.close()


def write_file_list(out: Path, version: str) -> None:
    """files.json: every JSON file the app needs to read the Bible offline (paths relative to content/, with byte sizes).

    Written after the version hash is taken, so it does not change the version. Excludes search.db (the search worker keeps
    its own OPFS copy; its size is listed separately) and meta.json (always fetched fresh).
    """
    files = []
    for p in sorted(out.rglob("*.json")):
        rel = p.relative_to(out).as_posix()
        if rel in ("meta.json", "files.json"):
            continue
        files.append({"p": rel, "b": p.stat().st_size})
    total = sum(f["b"] for f in files)
    search = (out / "search.db").stat().st_size
    dump(out / "files.json", {"version": version, "count": len(files), "bytes": total, "searchDbBytes": search, "files": files})


def tree_hash(out: Path) -> str:
    h = hashlib.sha256()
    for p in sorted(out.rglob("*")):
        if p.is_file():
            h.update(p.relative_to(out).as_posix().encode() + b"\0")
            h.update(hashlib.sha256(p.read_bytes()).digest())
    return h.hexdigest()[:12]


def validate(out: Path, books: list[dict], chapters: dict) -> dict:
    n_verses = sum(len(c["verses"]) for c in chapters.values())
    got = {"verses": n_verses, "books": len(books), "chapters": len(chapters)}
    for k, want in EXPECTED.items():
        if got[k] != want:
            sys.exit(f"validation failed: {k} = {got[k]}, expected {want}")
    for b in books:
        for ch in range(1, b["chapters"] + 1):
            assert (out / "chapters" / str(b["id"]) / f"{ch}.json").is_file(), (b["name"], ch)
            assert len(chapters[(b["id"], ch)]["verses"]) == b["verses"][ch - 1], (b["name"], ch)
    chk = sqlite3.connect(out / "search.db")
    (fts_n,) = chk.execute("SELECT count(*) FROM verses_fts").fetchone()
    hit = chk.execute("SELECT rowid FROM verses_fts WHERE verses_fts MATCH 'loved' AND rowid = 43003016").fetchone()
    chk.close()
    if fts_n != EXPECTED["verses"] or hit is None:
        sys.exit("validation failed: search.db fts5 index is wrong")
    print(f"validated: {got['verses']} verses, {got['books']} books, {got['chapters']} chapters, search.db fts ok")
    return got


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--db")
    ap.add_argument("--out", default=str(REPO / "web/public/content"))
    args = ap.parse_args()
    export(find_db(args.db), Path(args.out))


if __name__ == "__main__":
    main()
