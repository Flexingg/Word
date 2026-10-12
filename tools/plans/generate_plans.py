#!/usr/bin/env python3
"""Generates Word's bundled reading plans (WordWideWeb plan JSON format) from tools/pipeline/out/bible.db.

Usage:  python3 tools/plans/generate_plans.py [--db tools/pipeline/out/bible.db] [--out core/data/src/main/assets/plans]

Plans written (stdlib only, deterministic):
  chronological       Chronological, 365 days, balanced by verse count.
  gospels-30          Matthew, Mark, Luke, John in 30 days.
  psalms-proverbs-31  Psalms and Proverbs monthly: 31 days (Proverbs = the day of the month, 5 psalms a day).
  nt-5x5x5            New Testament, one chapter a day, 5 days a week (days 6 and 7 of each week are rest days),
                      260 readings over 52 weeks.

Every plan is validated: each chapter it covers appears exactly once, in a known book.

ABOUT THE CHRONOLOGICAL ORDER. There is no single authoritative chronological order of the Bible. This one is a
well-known, conventional arrangement that follows the broad consensus found in public chronological reading plans
(Job in the patriarchal age, Psalms with the events named in their titles, Solomon's books with Solomon, the
prophets beside the kings they served, the exile and return in order, the epistles inside Acts). Where scholars
differ, or where chapter-level granularity forces a choice, it stays simple:
  * The four Gospels are read one after another (after Luke 1, Matthew 1, Luke 2, Matthew 2 and John 1 for the
    infancy and the prologue), not as a verse-level harmony.
  * Jeremiah is read in its canonical order, which is not strictly chronological.
  * The Psalms whose titles name an event of David's life are placed at that event; Psalm 90 follows Moses. The
    remaining 140 psalms are woven in evenly through the narrative from Joshua to Malachi, so no day is all psalms.
The order is a reading aid, not a scholarly claim.
"""
import argparse
import json
import math
import os
import sqlite3
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))


def load(db_path):
    con = sqlite3.connect(db_path)
    books = {}
    for bid, name, count in con.execute("SELECT id, name, chapter_count FROM books ORDER BY id"):
        books[name] = (bid, count)
    verses = {}
    for b, c, n in con.execute("SELECT book, chapter, COUNT(*) FROM verses GROUP BY book, chapter"):
        verses[(b, c)] = n
    con.close()
    return books, verses


class Bible:
    def __init__(self, books, verses):
        self.books = books
        self.verses = verses
        self.names = {bid: name for name, (bid, _) in books.items()}

    def seg(self, name, a=None, b=None):
        """Chapters name a..b (inclusive); a whole book when a is None."""
        bid, count = self.books[name]
        if a is None:
            a, b = 1, count
        elif b is None:
            b = a
        assert 1 <= a <= b <= count, (name, a, b, count)
        return [(bid, c) for c in range(a, b + 1)]


def split(chapters, days, weight):
    """Same algorithm as PlanSplitter.split in core:model: cut where the running total is nearest each ideal share."""
    n = len(chapters)
    d = min(days, n)
    w = [max(weight(c), 1e-9) for c in chapters]
    prefix = [0.0]
    for x in w:
        prefix.append(prefix[-1] + x)
    total = prefix[-1]
    cuts = [0] * (d + 1)
    cuts[d] = n
    for k in range(1, d):
        target = total * k / d
        lo = cuts[k - 1] + 1
        hi = n - (d - k)
        best, err = lo, math.inf
        for c in range(lo, hi + 1):
            e = abs(prefix[c] - target)
            if e < err - 1e-9:
                best, err = c, e
        cuts[k] = best
    return [chapters[cuts[i]:cuts[i + 1]] for i in range(d)]


def sections(bible, chapters):
    """Runs of consecutive chapters of one book -> [{'label', 'reference'}]."""
    out = []
    i = 0
    while i < len(chapters):
        j = i
        while j + 1 < len(chapters) and chapters[j + 1][0] == chapters[i][0] and chapters[j + 1][1] == chapters[j][1] + 1:
            j += 1
        name = bible.names[chapters[i][0]]
        ref = f"{name} {chapters[i][1]}" if i == j else f"{name} {chapters[i][1]}-{chapters[j][1]}"
        out.append({"label": name, "reference": ref})
        i = j + 1
    return out


def plan_json(pid, name, description, icon, days, extra=None):
    plan = {"id": pid, "name": name, "description": description, "totalDays": len(days),
            "startMode": "subscription", "icon": icon}
    if extra:
        plan.update(extra)
    plan["readings"] = [{"day": i + 1, "sections": s} for i, s in enumerate(days)]
    return plan


def write(plan, out_dir):
    """Header on a few lines, one reading per line (like WordWideWeb's files)."""
    head = {k: v for k, v in plan.items() if k != "readings"}
    lines = ["{"]
    for k, v in head.items():
        lines.append(f"  {json.dumps(k)}: {json.dumps(v, ensure_ascii=False)},")
    lines.append('  "readings": [')
    rs = plan["readings"]
    for i, r in enumerate(rs):
        lines.append("    " + json.dumps(r, ensure_ascii=False) + ("," if i < len(rs) - 1 else ""))
    lines.append("  ]")
    lines.append("}")
    with open(os.path.join(out_dir, plan["id"] + ".json"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


def validate(bible, plan, expected):
    seen = []
    for r in plan["readings"]:
        for s in r["sections"]:
            ref = s["reference"]
            name, _, rest = ref.rpartition(" ")
            a, _, b = rest.partition("-")
            a = int(a)
            b = int(b) if b else a
            seen += [(bible.books[name][0], c) for c in range(a, b + 1)]
    assert len(seen) == len(set(seen)), f"{plan['id']}: duplicate chapters"
    assert sorted(seen) == sorted(expected), f"{plan['id']}: chapter set differs ({len(seen)} vs {len(expected)})"


def chronological(bible):
    S = bible.seg
    spine = []
    pre = (
        S("Genesis", 1, 11) + S("Job") + S("Genesis", 12, 50) + S("Exodus") + S("Leviticus") + S("Numbers")
        + S("Psalms", 90) + S("Deuteronomy")
    )
    body = (
        S("Joshua") + S("Judges") + S("Ruth")
        + S("1 Samuel", 1, 19) + S("Psalms", 59) + S("1 Samuel", 20, 21) + S("Psalms", 34) + S("Psalms", 56)
        + S("1 Samuel", 22) + S("Psalms", 52) + S("Psalms", 57) + S("Psalms", 142)
        + S("1 Samuel", 23) + S("Psalms", 54) + S("1 Samuel", 24, 31)
        + S("1 Chronicles", 1, 10) + S("2 Samuel", 1, 4) + S("2 Samuel", 5) + S("1 Chronicles", 11, 12)
        + S("2 Samuel", 6) + S("1 Chronicles", 13, 16) + S("2 Samuel", 7) + S("1 Chronicles", 17)
        + S("2 Samuel", 8, 10) + S("1 Chronicles", 18, 19) + S("2 Samuel", 11) + S("Psalms", 51)
        + S("2 Samuel", 12, 15) + S("Psalms", 3) + S("2 Samuel", 16, 24) + S("1 Chronicles", 20, 29)
        + S("1 Kings", 1, 4) + S("2 Chronicles", 1) + S("Song of Solomon") + S("Proverbs", 1, 24) + S("Ecclesiastes")
        + S("1 Kings", 5, 8) + S("2 Chronicles", 2, 7) + S("1 Kings", 9, 11) + S("2 Chronicles", 8, 9)
        + S("1 Kings", 12, 14) + S("2 Chronicles", 10, 12) + S("1 Kings", 15, 16) + S("2 Chronicles", 13, 16)
        + S("1 Kings", 17, 22) + S("2 Chronicles", 17, 20)
        + S("2 Kings", 1, 8) + S("2 Chronicles", 21, 22) + S("2 Kings", 9, 11) + S("Joel") + S("2 Kings", 12, 13)
        + S("2 Chronicles", 23, 25) + S("2 Kings", 14) + S("Jonah") + S("Amos") + S("Hosea")
        + S("2 Kings", 15) + S("2 Chronicles", 26, 27) + S("Isaiah", 1, 39) + S("Micah")
        + S("2 Kings", 16, 17) + S("2 Chronicles", 28) + S("2 Kings", 18, 19) + S("2 Chronicles", 29, 32)
        + S("Proverbs", 25, 31) + S("Isaiah", 40, 66)
        + S("2 Kings", 20, 21) + S("2 Chronicles", 33) + S("Nahum") + S("2 Kings", 22, 23) + S("2 Chronicles", 34, 35)
        + S("Zephaniah") + S("Habakkuk") + S("Jeremiah", 1, 29) + S("2 Kings", 24) + S("2 Chronicles", 36)
        + S("Jeremiah", 30, 52) + S("Lamentations") + S("2 Kings", 25) + S("Obadiah")
        + S("Ezekiel") + S("Daniel")
        + S("Ezra", 1, 6) + S("Haggai") + S("Zechariah") + S("Esther") + S("Ezra", 7, 10) + S("Nehemiah") + S("Malachi")
    )
    placed = {c for c in body if c[0] == bible.books["Psalms"][0]} | {c for c in pre if c[0] == bible.books["Psalms"][0]}
    psalms_left = [c for c in S("Psalms") if c not in placed]
    # Weave the remaining psalms evenly through the narrative.
    L = len(body)
    k = len(psalms_left)
    inserts = {}
    for i, p in enumerate(psalms_left):
        pos = int((i + 0.5) * L / k)
        inserts.setdefault(pos, []).append(p)
    woven = []
    for i, c in enumerate(body):
        woven += inserts.get(i, [])
        woven.append(c)
    nt = (
        S("Luke", 1) + S("Matthew", 1) + S("Luke", 2) + S("Matthew", 2) + S("John", 1)
        + S("Matthew", 3, 28) + S("Mark") + S("Luke", 3, 24) + S("John", 2, 21)
        + S("Acts", 1, 12) + S("James") + S("Acts", 13, 14) + S("Galatians") + S("Acts", 15, 17)
        + S("1 Thessalonians") + S("2 Thessalonians") + S("Acts", 18) + S("1 Corinthians") + S("Acts", 19)
        + S("2 Corinthians") + S("Romans") + S("Acts", 20, 28) + S("Ephesians") + S("Philippians") + S("Colossians")
        + S("Philemon") + S("1 Timothy") + S("Titus") + S("1 Peter") + S("Hebrews") + S("2 Timothy") + S("2 Peter")
        + S("Jude") + S("1 John") + S("2 John") + S("3 John") + S("Revelation")
    )
    return pre + woven + nt


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--db", default=os.path.join(ROOT, "tools/pipeline/out/bible.db"))
    ap.add_argument("--out", default=os.path.join(ROOT, "core/data/src/main/assets/plans"))
    args = ap.parse_args()
    books, verses = load(args.db)
    bible = Bible(books, verses)
    os.makedirs(args.out, exist_ok=True)
    vw = lambda c: verses[c]
    all_chapters = [(bid, c) for name, (bid, n) in sorted(books.items(), key=lambda kv: kv[1][0]) for c in range(1, n + 1)]
    assert len(all_chapters) == 1189

    # 1. chronological
    chrono = chronological(bible)
    assert sorted(chrono) == sorted(all_chapters), "chronological order must contain every chapter exactly once"
    days = [sections(bible, g) for g in split(chrono, 365, vw)]
    p = plan_json(
        "chronological", "Chronological Bible in a Year",
        "The whole Bible in about the order events happened, in 365 days. Job in the patriarchal age, psalms beside "
        "David's story, the prophets beside their kings, the epistles inside Acts.", "timeline", days)
    validate(bible, p, all_chapters); write(p, args.out)

    # 2. Gospels in 30 days
    gospels = [c for c in all_chapters if bible.names[c[0]] in ("Matthew", "Mark", "Luke", "John")]
    days = [sections(bible, g) for g in split(gospels, 30, vw)]
    p = plan_json("gospels-30", "The Gospels in 30 Days",
                  "Matthew, Mark, Luke and John in a month: about three chapters a day.", "auto_stories", days)
    validate(bible, p, gospels); write(p, args.out)

    # 3. Psalms and Proverbs monthly
    ps = bible.books["Psalms"][0]
    pr = bible.books["Proverbs"][0]
    days = []
    expected = []
    for d in range(1, 32):
        chs = ([(ps, d + 30 * k) for k in range(5)] if d <= 30 else []) + [(pr, d)]
        expected += chs
        days.append(sections(bible, chs))
    p = plan_json("psalms-proverbs-31", "Psalms & Proverbs, Monthly",
                  "Five psalms (days 1-30) and the Proverb of the day of the month: a short, repeatable 31-day rhythm. "
                  "Start it again whenever you finish.", "library_music", days)
    validate(bible, p, expected); write(p, args.out)

    # 4. NT 5x5x5: one chapter a day, five days a week; the other two days are rest days.
    nt = [c for c in all_chapters if c[0] >= bible.books["Matthew"][0]]
    assert len(nt) == 260
    days = []
    it = iter(nt)
    for week in range(52):
        for dow in range(7):
            days.append(sections(bible, [next(it)]) if dow < 5 else [])
    p = plan_json("nt-5x5x5", "New Testament 5x5x5",
                  "Five days a week, about five minutes a day, one New Testament chapter at a time: 260 readings "
                  "over 52 weeks. Days 6 and 7 of each week are rest days.", "event_repeat", days,
                  {"readingDays": 260})
    validate(bible, p, nt); write(p, args.out)

    for f in sorted(os.listdir(args.out)):
        print(f, os.path.getsize(os.path.join(args.out, f)), "bytes")


if __name__ == "__main__":
    sys.exit(main())
