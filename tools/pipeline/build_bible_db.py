#!/usr/bin/env python3
"""Build out/bible.db for the Word Android app from WordWideWeb + eBible USFM + OpenBible cross-refs.

Python 3.12 stdlib only. See README.md for schema and token encoding.
Usage: python3 build_bible_db.py [--src PATH_TO_WordWideWeb] [--out out/bible.db] [--min-votes 1]
"""
import unicodedata, difflib, argparse, glob, json, os, re, sqlite3, sys, urllib.request, zipfile, datetime, collections

from books import BOOKS

HERE = os.path.dirname(os.path.abspath(__file__))
CACHE = os.path.join(HERE, ".cache")
USFM_URL = "https://ebible.org/Scriptures/engbsb_usfm.zip"
XREF_URL = "https://a.openbible.info/data/cross-references.zip"
SCHEMA_USER_VERSION = 1

# para flag bits (also used by break tokens): bits 0-2 poetry level (0 = prose), 8 = paragraph start, 16 = blank line before
P_PARA, P_BLANK = 8, 16

SCHEMA = """
CREATE TABLE books (
  id INTEGER NOT NULL, osis TEXT NOT NULL, name TEXT NOT NULL, abbrev TEXT NOT NULL,
  testament TEXT NOT NULL, chapter_count INTEGER NOT NULL, aliases TEXT NOT NULL,
  PRIMARY KEY(id));
CREATE TABLE chapters (
  book INTEGER NOT NULL, chapter INTEGER NOT NULL, verse_count INTEGER NOT NULL,
  PRIMARY KEY(book, chapter));
CREATE TABLE verses (
  id INTEGER NOT NULL, book INTEGER NOT NULL, chapter INTEGER NOT NULL, verse INTEGER NOT NULL,
  text TEXT NOT NULL, tokens TEXT NOT NULL, para INTEGER NOT NULL,
  PRIMARY KEY(id));
CREATE TABLE headings (
  id INTEGER NOT NULL, verse_id INTEGER NOT NULL, level INTEGER NOT NULL, text TEXT NOT NULL,
  PRIMARY KEY(id));
CREATE INDEX index_headings_verse_id ON headings(verse_id);
CREATE TABLE footnotes (
  id INTEGER NOT NULL, verse_id INTEGER NOT NULL, marker TEXT NOT NULL, pos INTEGER NOT NULL, text TEXT NOT NULL,
  PRIMARY KEY(id));
CREATE INDEX index_footnotes_verse_id ON footnotes(verse_id);
CREATE VIRTUAL TABLE verses_fts USING fts4(text, tokenize=porter);
CREATE TABLE lexicon (
  strongs TEXT NOT NULL, lemma TEXT NOT NULL, translit TEXT NOT NULL, pronunciation TEXT NOT NULL,
  definition TEXT NOT NULL, derivation TEXT NOT NULL, see_also TEXT NOT NULL,
  PRIMARY KEY(strongs));
CREATE TABLE strongs_occ (
  strongs TEXT NOT NULL, verse_id INTEGER NOT NULL,
  PRIMARY KEY(strongs, verse_id)) WITHOUT ROWID;
CREATE TABLE cross_refs (
  from_verse INTEGER NOT NULL, to_start INTEGER NOT NULL, to_end INTEGER NOT NULL, votes INTEGER NOT NULL,
  PRIMARY KEY(from_verse, to_start, to_end)) WITHOUT ROWID;
CREATE TABLE plans (
  id TEXT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, total_days INTEGER NOT NULL,
  icon TEXT NOT NULL, json TEXT NOT NULL,
  PRIMARY KEY(id));
CREATE TABLE meta (
  key TEXT NOT NULL, value TEXT NOT NULL,
  PRIMARY KEY(key));
"""


def download(url, name):
    os.makedirs(CACHE, exist_ok=True)
    zpath = os.path.join(CACHE, name)
    if not os.path.exists(zpath):
        print(f"downloading {url}")
        req = urllib.request.Request(url, headers={"User-Agent": "word-pipeline/1.0"})
        with urllib.request.urlopen(req, timeout=120) as r, open(zpath + ".part", "wb") as f:
            f.write(r.read())
        os.replace(zpath + ".part", zpath)
    d = os.path.join(CACHE, name[:-4])
    if not os.path.isdir(d):
        with zipfile.ZipFile(zpath) as z:
            z.extractall(d)
    return d


# ---------------------------------------------------------------- WordWideWeb text
TAG_RE = re.compile(r"\[\[([HG]\d+[a-z]?)\]\]")


def norm_ws(s):
    return re.sub(r"\s+", " ", s)


def parse_verse_line(line):
    """Return list of [text, strongs|None, supplied(bool)] pieces (un-normalised spacing)."""
    pieces = []
    seg = []          # pieces since previous tag
    supplied = False
    buf = ""
    def flush():
        nonlocal buf
        if buf:
            seg.append([buf, None, supplied])
            buf = ""
    pos = 0
    for m in TAG_RE.finditer(line):
        for ch in line[pos:m.start()]:
            if ch == "[":
                flush(); supplied = True
            elif ch == "]":
                flush(); supplied = False
            elif ch in "{}":
                pass
            else:
                buf += ch
        flush()
        pos = m.end()
        seg = [p for p in seg if p[0].strip() or p[0]]  # keep whitespace-only for spacing
        if seg:
            # tag goes to the last non-supplied piece that has real text, else the last piece with text
            real = [p for p in seg if p[0].strip()]
            if real:
                target = next((p for p in reversed(real) if not p[2]), real[-1])
                target[1] = m.group(1)
            pieces.extend(seg)
        seg = []
    for ch in line[pos:]:
        if ch == "[":
            flush(); supplied = True
        elif ch == "]":
            flush(); supplied = False
        elif ch in "{}":
            pass
        else:
            buf += ch
    flush()
    pieces.extend(seg)
    return pieces


def normalise_pieces(pieces):
    """Collapse whitespace, move whitespace to the leading edge of the next piece, merge duplicates."""
    out = []
    carry = False
    for text, s, sup in pieces:
        t = norm_ws(text)
        if not t.strip():
            if t:
                carry = True
            continue
        lead = t.startswith(" ") or carry
        trail = t.endswith(" ")
        t = t.strip()
        if lead and out:
            t = " " + t
        carry = trail
        # merge with previous when identical attributes and previous has no tag (plain)
        if out and out[-1][1] is None and s is None and out[-1][2] == sup:
            out[-1][0] += t
        else:
            out.append([t, s, sup])
    return out


def load_www(src):
    """-> {(book_id, chapter, verse): pieces}, chapter list"""
    bible = {}
    bsb = os.path.join(src, "bibles", "BSB")
    names = {b[2]: i + 1 for i, b in enumerate(BOOKS)}
    for d in sorted(os.listdir(bsb)):
        if not d.startswith("BER-"):
            continue
        bname = d[4:]
        bid = names[bname]
        for f in glob.glob(os.path.join(bsb, d, "*.md")):
            m = re.fullmatch(re.escape(bname) + r" (\d+)\.md", os.path.basename(f))
            if not m:
                continue  # per-book index page
            ch = int(m.group(1))
            body = open(f, encoding="utf8").read()
            parts = re.split(r"^###### (\d+)[ \t]*$", body, flags=re.M)
            for i in range(1, len(parts), 2):
                v = int(parts[i])
                line = " ".join(l.strip() for l in parts[i + 1].strip().splitlines() if l.strip())
                if (bid, ch, v) in bible:
                    print(f"WARN duplicate verse {bname} {ch}:{v}")
                bible[(bid, ch, v)] = line
    return bible


# ---------------------------------------------------------------- USFM
INLINE_W = re.compile(r"\\\+?w ([^|\\]*?)(?:\|[^\\]*?)?\\\+?w\*")
FN_RE = re.compile(r"\\f\s.*?\\f\*", re.S)
VERSE_SPLIT = re.compile(r"(\\v \d+[-\d]*[a-z]?\s?|\x00\d+\x00)")


W_STRONG = re.compile(r'\\\+?w ([^|\\]*?)\|[^\\]*?strong="([HG]\d+)[^"]*"[^\\]*?\\\+?w\*')


def tagged_inline(s):
    """USFM text -> WordWideWeb-style 'word [[G1]]' text (fallback for corrupted WWW lines)."""
    s = W_STRONG.sub(lambda m: f"{m.group(1)}[[{m.group(2)}]]", s)
    s = re.sub(r"\x00\d+\x00", "", s)
    return clean_inline(s)


def clean_inline(s):
    s = INLINE_W.sub(r"\1", s)
    s = re.sub(r"\\\+?[a-z][a-z0-9]*\*?\s?", "", s)  # leftover inline markers
    return s


def parse_usfm(path, bid, stats):
    """Return dict verse(int) -> {events, para, headings}; chapter-keyed: {(ch, v): ...}"""
    out = {}
    ch = 0
    cur = None
    pend_flags = 0
    pend_level = None  # None = no marker pending
    pend_headings = []
    prepend = []
    fnotes = []
    for raw in open(path, encoding="utf8").read().splitlines():
        line = raw.rstrip()
        m = re.match(r"\\([a-z]+\d?)\*?(?:\s+(.*))?$", line)
        if not m:
            continue
        mk, rest = m.group(1), (m.group(2) or "")
        # footnotes -> sentinels
        def fn_sub(mm):
            body = mm.group(0)
            ft = re.search(r"\\fr\s+([^\\]*)", body)
            txt = re.sub(r"^\\f\s+\S+\s*", "", body)[:-3]
            txt = re.sub(r"\\fr\s+[^\\]*", "", txt)
            txt = clean_inline(txt)
            txt = norm_ws(txt).strip()
            fnotes.append(txt)
            return f"\x00{len(fnotes) - 1}\x00"
        rest = FN_RE.sub(fn_sub, rest)
        if mk == "c":
            ch = int(rest.split()[0]); cur = None
            pend_flags = 0; pend_level = None
            continue
        if mk in ("ms1", "ms2", "s1", "s2", "qa", "ms", "s"):
            lvl = {"ms1": 1, "ms": 1, "ms2": 1, "s1": 2, "s": 2, "s2": 3, "qa": 4}[mk]
            pend_headings.append((lvl, norm_ws(clean_inline(rest)).strip()))
            continue
        if mk == "d":
            prepend.append(("t", clean_inline(rest)))
            continue
        if mk in ("r", "mr", "sr", "h", "id", "toc1", "toc2", "toc3", "mt1", "mt2", "mt", "rem", "sp", "cl", "cp"):
            continue
        if mk in ("p", "m", "pmo", "pc", "pm", "pmc", "pmr", "mi", "pi", "pi1", "pi2", "cls", "pr", "po", "nb", "ph", "ph1"):
            pend_flags = (pend_flags & P_BLANK) | (0 if mk == "nb" else P_PARA)
            pend_level = 0
        elif mk == "b":
            pend_flags |= P_BLANK
            pend_level = pend_level if pend_level is not None else 0
        elif re.fullmatch(r"(q|li|qm|lim)\d?", mk) or mk in ("qr", "qc"):
            lv = int(mk[-1]) if mk[-1].isdigit() else 1
            pend_flags = pend_flags & P_BLANK
            pend_level = min(lv, 7)
        elif mk == "v":
            rest = "\\v " + rest
        else:
            stats["unknown_markers"][mk] += 1
            continue
        if not rest.strip():
            continue
        for piece in VERSE_SPLIT.split(rest):
            if not piece:
                continue
            if piece.startswith("\\v "):
                vn = int(re.match(r"\\v (\d+)", piece).group(1))
                if re.match(r"\\v \d+[-]", piece):
                    stats["bridges"].append((bid, ch, piece.strip()))
                flags = (pend_level or 0) | pend_flags
                if not (flags & 7):
                    flags &= ~P_BLANK  # blank line only matters between poetry stanzas
                cur = {"events": [], "para": flags, "headings": pend_headings}
                if prepend:
                    cur["events"].extend(prepend)
                    cur["has_d"] = True
                cur["events"] = list(cur["events"])
                pend_headings = []; prepend = []
                pend_flags = 0; pend_level = None
                if (ch, vn) in out:
                    stats["dup_usfm"].append((bid, ch, vn))
                out[(ch, vn)] = cur
            elif piece.startswith("\x00"):
                if cur is not None:
                    cur["events"].append(("fn", fnotes[int(piece.strip("\x00"))]))
            else:
                txt = clean_inline(piece)
                if cur is not None:
                    cur.setdefault("raw", []).append(tagged_inline(piece))
                if cur is None:
                    if txt.strip():
                        prepend.append(("t", txt))
                    continue
                if pend_level is not None and txt.strip():
                    bf = (pend_level or 0) | pend_flags
                    if not (bf & 7):
                        bf &= ~P_BLANK
                    cur["events"].append(("br", bf))
                    pend_flags = 0; pend_level = None
                cur["events"].append(("t", txt))
    return out


WORD = re.compile(r"\w+")
CORRUPT = re.compile(r"[\u0590-\u05ff\u0370-\u03ff\u1f00-\u1fff]|OpenBible\.com|Strong's \d")


def words_of(s):
    return [w.lower() for w in WORD.findall(s)]


# ---------------------------------------------------------------- tokens
def build_tokens(pieces, breaks):
    """pieces: normalised [text, strongs, sup]; breaks: list of (char_offset, flags) in concatenated text.
    Returns token list (JSON-ready) and the clean text."""
    toks = [list(p) for p in pieces]
    if toks:
        toks[0][0] = toks[0][0].lstrip()
    # insert breaks from last to first so offsets stay valid
    items = toks
    for off, flags in sorted(breaks, reverse=True):
        pos = 0
        for i, t in enumerate(items):
            if isinstance(t, int):
                continue
            L = len(t[0])
            if pos <= off <= pos + L:
                rel = off - pos
                left, right = t[0][:rel], t[0][rel:]
                new = []
                if left.strip():
                    new.append([left.rstrip(), t[1], t[2]])
                new.append(flags)
                if right.strip():
                    new.append([right.lstrip(), t[1], t[2]])
                items[i:i + 1] = new
                break
            pos += L
        # (offsets inside an earlier-handled break aren't an issue: we go backwards)
    # drop breaks at very start/end or duplicates in a row
    cleaned = []
    for t in items:
        if isinstance(t, int):
            if not cleaned or isinstance(cleaned[-1], int):
                continue
        cleaned.append(t)
    while cleaned and isinstance(cleaned[-1], int):
        cleaned.pop()
    # strip whitespace around breaks
    for i, t in enumerate(cleaned):
        if isinstance(t, int):
            if i > 0 and not isinstance(cleaned[i - 1], int):
                cleaned[i - 1][0] = cleaned[i - 1][0].rstrip()
            if i + 1 < len(cleaned) and not isinstance(cleaned[i + 1], int):
                cleaned[i + 1][0] = cleaned[i + 1][0].lstrip()
    text = "".join(" " if isinstance(t, int) else t[0] for t in cleaned)
    assert "  " not in text, text
    return cleaned, text


def encode_tokens(items):
    out = []
    for t in items:
        if isinstance(t, int):
            out.append([t])
        else:
            text, s, sup = t
            if s is None and not sup:
                out.append(text)
            elif not sup:
                out.append([text, s])
            else:
                out.append([text, s, 1])
    return json.dumps(out, ensure_ascii=False, separators=(",", ":"))


def char_offsets_for_words(text):
    return [(m.start(), m.end()) for m in WORD.finditer(text)]


# ---------------------------------------------------------------- lexicon
DERIV_RE = re.compile(r"^(from|a primitive|a prim|of uncertain|of foreign|of unknown|probably|apparently|a root|contracted|prolonged|a prolonged|a form|a collateral|middle|a variation|a variant|an? (?:intensive|primary|derivative|compound)|corresponding|the same as|(?:feminine|masculine|plural|dual|passive|active)[ a-z]* of|by (?:implication|extension)|for )\b", re.I)


def parse_lexicon(path):
    t = unicodedata.normalize("NFC", open(path, encoding="utf8").read())
    sid = re.match(r"# ([HG]\d+) ?(.*)", t)
    strongs, lemma = sid.group(1), sid.group(2).strip()
    tr = re.search(r"^## (.*)$", t, re.M)
    pr = re.search(r"^_\((.*)\)_\s*$", t, re.M)
    def section(name):
        m = re.search(r"^### " + name + r"\s*\n(.*?)(?=^### |\Z)", t, re.M | re.S)
        return m.group(1).strip() if m else ""
    d = section("Definition")
    note = section("Note")
    see = section("See also")
    fix = lambda s: re.sub(r"\[\[[^\]|]*\|([^\]]*)\]\]", r"\1", s)
    d = fix(d)
    if note:
        d += "\n\n**Note:** " + fix(note)
    first = d.split("\n", 1)[0]
    deriv = ""
    seg = first.split(";", 1)[0].strip()
    if DERIV_RE.match(seg):
        deriv = seg
    see_ids = re.findall(r"[HG]\d+", see)
    return (strongs, lemma, tr.group(1).strip() if tr else "", pr.group(1).strip() if pr else "", d, deriv, ",".join(see_ids))


# ---------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--src", default="/home/server1/Desktop/WordWideWeb")
    ap.add_argument("--out", default=os.path.join(HERE, "out", "bible.db"))
    ap.add_argument("--min-votes", type=int, default=1)
    a = ap.parse_args()

    usfm_dir = download(USFM_URL, "engbsb_usfm.zip")
    xref_dir = download(XREF_URL, "cross-references.zip")

    www = load_www(a.src)
    print(f"WordWideWeb verses: {len(www)}")

    report = collections.OrderedDict()
    stats = {"unknown_markers": collections.Counter(), "bridges": [], "dup_usfm": []}

    usfm_files = {}
    for f in glob.glob(os.path.join(usfm_dir, "*engbsb.usfm")):
        usfm_files[re.match(r"\d+-(\w{3})engbsb", os.path.basename(f)).group(1)] = f

    verse_rows, heading_rows, fn_rows, fts_rows, occ = [], [], [], [], set()
    align_ok = align_fail = align_fuzzy = 0
    fail_examples = []
    usfm_only, www_only = [], []
    chapters = collections.defaultdict(int)
    hid = fid = 0
    nbreaks = 0
    corrupt = []

    for bid, (osis, ucode, name, *_rest) in enumerate(BOOKS, 1):
        us = parse_usfm(usfm_files[ucode], bid, stats)
        www_keys = {(c, v) for (b, c, v) in www if b == bid}
        for k in us:
            if k not in www_keys:
                usfm_only.append((bid,) + k)
        for k in sorted(www_keys):
            c, v = k
            vid = bid * 1000000 + c * 1000 + v
            chapters[(bid, c)] += 1
            line = www[(bid, c, v)]
            u = us.get(k)
            if CORRUPT.search(line) or len(line) > 1500:
                corrupt.append((osis, c, v))
                if u and u.get("raw"):
                    line = norm_ws(" ".join(u["raw"])).strip()
                    stats.setdefault("usfm_fallback", []).append((osis, c, v))
                else:
                    line = CORRUPT.split(line)[0]
            pieces = normalise_pieces(parse_verse_line(line))
            plain = "".join(p[0] for p in pieces).lstrip()
            breaks, fns, para = [], [], 0
            if u is None:
                www_only.append((bid, c, v))
            else:
                para = u["para"]
                www_words = words_of(plain)
                uw, evpos = [], []   # evpos: (kind, payload, number of USFM words before it)
                for e in u["events"]:
                    if e[0] == "t":
                        uw.extend(words_of(e[1]))
                    else:
                        evpos.append((e[0], e[1], len(uw)))
                spans = char_offsets_for_words(plain)
                if uw == www_words:
                    align_ok += 1
                    mapped = list(range(len(uw) + 1))
                else:
                    sm = difflib.SequenceMatcher(None, uw, www_words, autojunk=False)
                    if sm.ratio() >= 0.6:
                        align_fuzzy += 1
                        mapped = [0] * (len(uw) + 1)
                        for tag, i1, i2, j1, j2 in sm.get_opcodes():
                            for n in range(i1, i2 + 1):
                                if tag == "equal":
                                    mapped[n] = j1 + (n - i1)
                                else:
                                    mapped[n] = j1 + round((n - i1) / max(i2 - i1, 1) * (j2 - j1)) if i2 > i1 else j1
                        mapped[len(uw)] = len(www_words)
                    else:
                        align_fail += 1
                        mapped = None
                        if len(fail_examples) < 8:
                            fail_examples.append((osis, c, v, round(sm.ratio(), 2), " ".join(uw)[:80], " ".join(www_words)[:80]))
                for kind, payload, n in evpos:
                    j = mapped[n] if mapped is not None else (len(spans) if kind == "fn" else 0)
                    j = max(0, min(j, len(spans)))
                    if kind == "br":
                        if 0 < j < len(spans):
                            breaks.append((spans[j][0], payload))
                    else:
                        fns.append((j, payload))
            items, text = build_tokens(pieces, breaks)
            nbreaks += len(set(b[0] for b in breaks))
            tok_json = encode_tokens(items)
            verse_rows.append((vid, bid, c, v, text, tok_json, para))
            fts_rows.append((vid, re.sub(r"[^\w]|_", " ", text)))
            for t in items:
                if not isinstance(t, int) and t[1]:
                    occ.add((t[1], vid))
            if u:
                for lvl, htxt in u["headings"]:
                    if htxt:
                        hid += 1
                        heading_rows.append((hid, vid, lvl, htxt))
                if fns:
                    wsp = char_offsets_for_words(text)
                    for idx, (n, ftxt) in enumerate(fns):
                        pos = wsp[n - 1][1] if 0 < n <= len(wsp) else (0 if n == 0 else len(text))
                        fid += 1
                        fn_rows.append((fid, vid, chr(ord("a") + idx) if idx < 26 else str(idx + 1), pos, ftxt))
    text_by_id = {r[0]: r[4] for r in verse_rows}
    unaligned_fn = 0

    print(f"alignment: {align_ok} exact, {align_fuzzy} fuzzy (BSB versions differ), {align_fail} not aligned (layout start only)")
    for ex in fail_examples:
        print("  ", ex)
    print(f"USFM-only verses: {len(usfm_only)} {usfm_only[:10]}; WWW-only: {len(www_only)} {www_only[:20]}")
    print(f"corrupted WWW verse lines (junk appended): {corrupt}; rebuilt from USFM: {stats.get('usfm_fallback')}")
    print(f"USFM verse bridges: {stats['bridges'][:10]}; unknown markers: {dict(stats['unknown_markers'])}")

    # ---------------- lexicon
    lex_rows = [parse_lexicon(f) for f in sorted(glob.glob(os.path.join(a.src, "lexicon", "*.md")))]
    lex_ids = {r[0] for r in lex_rows}
    missing_lex = sorted({s for s, _ in occ if s not in lex_ids})
    print(f"lexicon entries {len(lex_rows)}; strongs in text without lexicon entry: {len(missing_lex)} {missing_lex[:10]}")

    # ---------------- plans
    plan_rows = []
    pdir = os.path.join(a.src, "plans")
    for f in sorted(glob.glob(os.path.join(pdir, "*.json"))):
        if os.path.basename(f) == "index.json":
            continue
        p = json.load(open(f, encoding="utf8"))
        plan_rows.append((p["id"], p["name"], p.get("description", ""), p["totalDays"], p.get("icon", ""),
                          json.dumps(p, ensure_ascii=False, separators=(",", ":"))))

    # ---------------- cross refs
    osis_to_id = {b[0]: i + 1 for i, b in enumerate(BOOKS)}
    def ref(s):
        bk, c, v = s.split(".")
        return osis_to_id[bk] * 1000000 + int(c) * 1000 + int(v)
    valid = set(text_by_id)
    xrefs = {}
    seen = kept = dropped_votes = dropped_missing = 0
    for line in open(os.path.join(xref_dir, "cross_references.txt"), encoding="utf8").read().splitlines()[1:]:
        if not line.strip():
            continue
        f, t, votes = line.split("\t")[:3]
        seen += 1
        votes = int(votes)
        if votes < a.min_votes:
            dropped_votes += 1
            continue
        fv = ref(f)
        if "-" in t:
            s, e = t.split("-"); ts, te = ref(s), ref(e)
        else:
            ts = te = ref(t)
        if fv not in valid or ts not in valid or te not in valid or te < ts:
            dropped_missing += 1
            continue
        key = (fv, ts, te)
        if key not in xrefs or xrefs[key] < votes:
            xrefs[key] = votes
    kept = len(xrefs)
    print(f"cross refs: {seen} read, {dropped_votes} below min votes ({a.min_votes}), {dropped_missing} unresolvable, {kept} kept")

    # ---------------- write db
    os.makedirs(os.path.dirname(a.out), exist_ok=True)
    if os.path.exists(a.out):
        os.remove(a.out)
    db = sqlite3.connect(a.out)
    db.executescript(SCHEMA)
    ch_count = collections.Counter(b for (b, c) in chapters)
    db.executemany("INSERT INTO books VALUES (?,?,?,?,?,?,?)", [
        (i + 1, b[0], b[2], b[3], "OT" if i < 39 else "NT", ch_count[i + 1],
         ",".join(dict.fromkeys([b[0], b[3], b[2], b[2].replace(" ", "")] + b[4].split(","))))
        for i, b in enumerate(BOOKS)])
    db.executemany("INSERT INTO chapters VALUES (?,?,?)", [(b, c, n) for (b, c), n in sorted(chapters.items())])
    db.executemany("INSERT INTO verses VALUES (?,?,?,?,?,?,?)", verse_rows)
    db.executemany("INSERT INTO headings VALUES (?,?,?,?)", heading_rows)
    db.executemany("INSERT INTO footnotes VALUES (?,?,?,?,?)", fn_rows)
    db.executemany("INSERT INTO verses_fts(docid, text) VALUES (?,?)", fts_rows)
    db.executemany("INSERT INTO lexicon VALUES (?,?,?,?,?,?,?)", lex_rows)
    db.executemany("INSERT INTO strongs_occ VALUES (?,?)", sorted(occ))
    db.executemany("INSERT INTO cross_refs VALUES (?,?,?,?)", [(k[0], k[1], k[2], v) for k, v in sorted(xrefs.items())])
    db.executemany("INSERT INTO plans VALUES (?,?,?,?,?,?)", plan_rows)
    meta = {
        "schema_version": str(SCHEMA_USER_VERSION),
        "built_at": datetime.datetime.now(datetime.UTC).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "bible_name": "Berean Bible (BSB)",
        "bible_license": "The Berean Bible (BSB) is dedicated to the public domain (30 April 2023). Text: Berean Study Bible wording via WordWideWeb; headings/footnotes: Berean Standard Bible 2023.",
        "text_source": "WordWideWeb (github.com/Flexingg/WordWideWeb) bibles/BSB: text with Strong's tags",
        "headings_source": "eBible.org engbsb USFM (https://ebible.org/Scriptures/engbsb_usfm.zip): section headings, paragraph/poetry layout, footnotes",
        "strongs_license": "Strong's Hebrew and Greek lexicon data is in the public domain.",
        "crossrefs_source": "OpenBible.info cross-references (https://www.openbible.info/labs/cross-references/)",
        "crossrefs_license": "Cross-reference data from OpenBible.info, licensed CC-BY 4.0 (https://creativecommons.org/licenses/by/4.0/). Attribution: OpenBible.info.",
        "crossrefs_min_votes": str(a.min_votes),
        "para_flags": "bits0-2 poetry level (0 prose), 8 paragraph start, 16 blank line before",
        "token_format": "see README.md",
    }
    db.executemany("INSERT INTO meta VALUES (?,?)", sorted(meta.items()))
    db.execute("INSERT INTO verses_fts(verses_fts) VALUES('optimize')")
    db.commit()
    db.execute(f"PRAGMA user_version = {SCHEMA_USER_VERSION}")
    db.commit()
    db.execute("VACUUM")
    db.close()
    size = os.path.getsize(a.out)
    print(f"wrote {a.out}: {size:,} bytes ({size / 1048576:.1f} MiB)")
    print(f"rows: verses={len(verse_rows)} headings={len(heading_rows)} footnotes={len(fn_rows)} (unaligned {unaligned_fn}) breaks={nbreaks}")


if __name__ == "__main__":
    main()
