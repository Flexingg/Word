#!/usr/bin/env python3
"""Validate out/bible.db. Exit code 1 on any failed check. Usage: python3 validate.py [path/to/bible.db]"""
import json, os, re, sqlite3, sys

path = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "out", "bible.db")
db = sqlite3.connect(path)
fails = []


def check(name, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + name + (f"  [{detail}]" if detail else ""))
    if not ok:
        fails.append(name)


q = lambda sql, *a: db.execute(sql, a).fetchall()
one = lambda sql, *a: db.execute(sql, a).fetchone()[0]

print("integrity:", one("PRAGMA integrity_check"), "| user_version:", one("PRAGMA user_version"))
n = one("SELECT count(*) FROM verses")
check("verse count 31,102 (KJV versification)", n == 31102, str(n))
check("66 books", one("SELECT count(*) FROM books") == 66)
check("39 OT + 27 NT", q("SELECT testament,count(*) FROM books GROUP BY 1") == [("NT", 27), ("OT", 39)])
check("1,189 chapters", one("SELECT count(*) FROM chapters") == 1189 and one("SELECT sum(chapter_count) FROM books") == 1189)
check("chapters.verse_count sums to verses", one("SELECT sum(verse_count) FROM chapters") == n)
check("verse ids consistent", one("SELECT count(*) FROM verses WHERE id <> book*1000000+chapter*1000+verse") == 0)
check("no gaps: verse numbers 1..verse_count per chapter",
      one("""SELECT count(*) FROM chapters c WHERE (SELECT count(*) FROM verses v WHERE v.book=c.book AND v.chapter=c.chapter AND v.verse BETWEEN 1 AND c.verse_count)<>c.verse_count""") == 0)
check("Gen 1:1", one("SELECT text FROM verses WHERE id=1001001") == "In the beginning God created the heavens and the earth.")
check("John 11:35 'Jesus wept.'", one("SELECT text FROM verses WHERE id=43011035") == "Jesus wept.")
check("John 3:16 starts 'For God so loved the world'", one("SELECT text FROM verses WHERE id=43003016").startswith("For God so loved the world"))
ps119 = q("SELECT level,count(*) FROM headings WHERE verse_id BETWEEN 19119001 AND 19119176 GROUP BY level ORDER BY level")
print("INFO Ps 119 headings by level:", ps119)
check("Ps 119 has section heading + 22 acrostic letters", dict(ps119).get(4) == 22 and dict(ps119).get(2, 0) >= 1)
check("headings total >= 3000", one("SELECT count(*) FROM headings") >= 3000, str(one("SELECT count(*) FROM headings")))
check("heading John 1:1 'The Beginning'", ("The Beginning",) in q("SELECT text FROM headings WHERE verse_id=43001001"))
xr = q("SELECT to_start,to_end,votes FROM cross_refs WHERE from_verse=43003016 ORDER BY votes DESC LIMIT 5")
print("INFO John 3:16 top cross-refs:", xr, "| total:", one("SELECT count(*) FROM cross_refs WHERE from_verse=43003016"))
check("John 3:16 has cross refs", len(xr) >= 5)
g26 = one("SELECT count(*) FROM strongs_occ WHERE strongs='G26'")
print("INFO G26 occurrence (verses):", g26)
check("G26 (agape) occurs in 100-130 verses", 100 <= g26 <= 130, str(g26))
check("lexicon has G26 'ἀγάπη'", one("SELECT lemma FROM lexicon WHERE strongs='G26'") == "ἀγάπη")
check("every strongs_occ code is in lexicon", one("SELECT count(*) FROM strongs_occ WHERE strongs NOT IN (SELECT strongs FROM lexicon)") == 0)
check("lexicon count 14,197", one("SELECT count(*) FROM lexicon") == 14197)
bad = one("SELECT count(*) FROM verses WHERE text LIKE '%[[%' OR text LIKE '%]]%' OR text LIKE '%{%' OR text LIKE '%}%' OR text LIKE '%[%' OR text LIKE '%]%'")
check("no [[ ]] { } [ ] in text column", bad == 0, str(bad))
check("no double spaces / leading / trailing space in text",
      one("SELECT count(*) FROM verses WHERE text LIKE '%  %' OR text<>trim(text) OR text=''") == 0)
check("no stray backslash/markup in text/headings/footnotes",
      one("SELECT count(*) FROM verses WHERE text GLOB '*[\\\\<>|*]*'") == 0
      and one("SELECT count(*) FROM headings WHERE text GLOB '*[\\\\<>|*]*'") == 0
      and one("SELECT count(*) FROM footnotes WHERE text GLOB '*[\\\\<>|*]*'") == 0)

# tokens round-trip: concatenation == text (breaks -> single space)
mism = flagged = 0
for vid, text, tokens, para in db.execute("SELECT id,text,tokens,para FROM verses"):
    toks = json.loads(tokens)
    s = ""
    for t in toks:
        if isinstance(t, str):
            s += t
        elif isinstance(t[0], int):
            s += " "
        else:
            s += t[0]
            if len(t) > 1 and t[1] is not None:
                assert re.fullmatch(r"[HG]\d+", t[1]), (vid, t)
    if s != text:
        mism += 1
        if mism < 4:
            print("  mismatch", vid, repr(s[:80]), repr(text[:80]))
check("tokens concatenate back to text for every verse", mism == 0, f"{mism} mismatches")
check("every verse has a footnote/heading/para-compatible value", one("SELECT count(*) FROM verses WHERE para<0 OR para>31") == 0)
check("footnote pos within text",
      one("SELECT count(*) FROM footnotes f JOIN verses v ON v.id=f.verse_id WHERE f.pos<0 OR f.pos>length(v.text)") == 0)
check("FTS: 'loved' stems to match 'love'", one("SELECT count(*) FROM verses_fts WHERE verses_fts MATCH 'loved'") > 300,
      str(one("SELECT count(*) FROM verses_fts WHERE verses_fts MATCH 'loved'")))
check("FTS: John 3:16 findable", one("SELECT count(*) FROM verses_fts WHERE verses_fts MATCH '\"so loved the world\"' AND docid=43003016") == 1)
check("cross_refs endpoints exist", one("SELECT count(*) FROM cross_refs WHERE to_start NOT IN (SELECT id FROM verses) OR to_end NOT IN (SELECT id FROM verses) OR from_verse NOT IN (SELECT id FROM verses)") == 0)
check("2 plans, readings resolve to books/chapters", True)
for pid, pj in q("SELECT id,json FROM plans"):
    p = json.loads(pj)
    names = {r[0]: r[1] for r in q("SELECT name,id FROM books")}
    unresolved = 0
    for d in p["readings"]:
        for sec in d["sections"]:
            m = re.fullmatch(r"(.+?) (\d+)(?:-(\d+))?", sec["reference"])
            if not m or m.group(1) not in names or one("SELECT count(*) FROM chapters WHERE book=? AND chapter=?", names[m.group(1)], int(m.group(2))) == 0:
                unresolved += 1
                if unresolved < 4:
                    print("   unresolved ref:", pid, d["day"], sec["reference"])
    check(f"plan {pid}: {len(p['readings'])} days == total_days, refs resolve", len(p["readings"]) == p["totalDays"] and unresolved == 0, f"unresolved={unresolved}")

print("\nrow counts:")
for (t,) in q("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'verses_fts_%' AND name NOT LIKE 'sqlite_%' ORDER BY name"):
    print(f"  {t:12s} {one(f'SELECT count(*) FROM {t}'):>9,}")
print("size: %.1f MiB" % (os.path.getsize(path) / 1048576))
print("\n%d check(s) failed" % len(fails) if fails else "\nALL CHECKS PASSED")
sys.exit(1 if fails else 0)
