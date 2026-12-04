"""Traces branding/word-icon-source.png (purple line art on black) into vectors and writes the launcher icon.

Outputs:
  branding/word-icon.svg                          single-colour traced art on transparent, cropped to the art
  <res>/drawable/ic_launcher_foreground.xml       108x108 adaptive foreground, art fitted in the central 60 units
  <res>/drawable/ic_launcher_monochrome.xml       same paths in white (Android 13 themed icon)
  <res>/drawable/ic_launcher_background.xml       solid black

Prints the IoU between the source mask and the re-rasterised SVG. Needs Pillow and potrace (~/.local/bin/potrace or PATH).
Supersedes make_icon.py ("Living Water").

Usage: python3 tools/icon/trace_icon.py app/src/main/res
"""
import os
import re
import shutil
import statistics
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
SRC = os.path.join(ROOT, "branding", "word-icon-source.png")
SVG_OUT = os.path.join(ROOT, "branding", "word-icon.svg")
THRESH = 70
POTRACE = shutil.which("potrace") or os.path.expanduser("~/.local/bin/potrace")
BOX = 60.0  # art box inside the 108 viewport (safe zone is 66)


def trace():
    im = Image.open(SRC).convert("RGB")
    mask = im.convert("L").point(lambda v: 255 if v > THRESH else 0)
    bbox = mask.getbbox()
    pad = 4
    bbox = (bbox[0] - pad, bbox[1] - pad, bbox[2] + pad, bbox[3] + pad)
    mask, crop = mask.crop(bbox), im.crop(bbox)
    # median colour of the clearly-stroke pixels
    px = [p for p, m in zip(crop.getdata(), mask.getdata()) if m and max(p) > 110]
    col = tuple(int(statistics.median(c[i] for c in px)) for i in range(3))
    hexcol = "#%02X%02X%02X" % col
    d = tempfile.mkdtemp()
    pbm = os.path.join(d, "m.pbm")
    mask.point(lambda v: 0 if v else 255).convert("1").save(pbm)  # potrace traces black
    svg = os.path.join(d, "o.svg")
    subprocess.check_call([POTRACE, pbm, "-b", "svg", "-o", svg, "-t", "4", "-a", "1.0", "-O", "0.6", "-u", "10"])
    t = open(svg).read()
    h = mask.size[1]
    paths = []
    for m in re.finditer(r'<path d="([^"]+)"', t):
        paths.append(m.group(1))
    return mask, hexcol, " ".join(paths), h


def parse(d, scale, h):
    """potrace path (relative m/l/c, 0.1 units, y up inside scale(0.1,-0.1) with translate(0,h)) -> absolute subpaths."""
    toks = re.findall(r"[MmLlCcz]|-?\d+(?:\.\d+)?", d)
    out, i, cur, start, cmd = [], 0, (0, 0), (0, 0), None
    sub = None
    f = lambda x, y: (x * 0.1, h - y * 0.1)
    while i < len(toks):
        if re.match(r"[A-Za-z]", toks[i]):
            cmd = toks[i]
            i += 1
            if cmd == "z":
                out.append(sub)
                sub = None
                cur = start
            continue
        if cmd in "mM":
            x, y = float(toks[i]), float(toks[i + 1]); i += 2
            cur = (x, y) if cmd == "M" or sub is None and not out and cur == (0, 0) else (cur[0] + x, cur[1] + y)
            start = cur
            sub = [("M", [f(*cur)])]
            cmd = "l" if cmd == "m" else "L"
        elif cmd in "lL":
            x, y = float(toks[i]), float(toks[i + 1]); i += 2
            cur = (x, y) if cmd == "L" else (cur[0] + x, cur[1] + y)
            sub.append(("L", [f(*cur)]))
        elif cmd in "cC":
            v = [float(t) for t in toks[i:i + 6]]; i += 6
            pts = [(v[j], v[j + 1]) if cmd == "C" else (cur[0] + v[j], cur[1] + v[j + 1]) for j in (0, 2, 4)]
            cur = pts[2]
            sub.append(("C", [f(*p) for p in pts]))
    return out


def emit(subs, s, ox, oy, nd=2):
    fmt = lambda p: "%s,%s" % tuple(("%.*f" % (nd, v)).rstrip("0").rstrip(".") for v in (p[0] * s + ox, p[1] * s + oy))
    parts = []
    for sub in subs:
        for c, pts in sub:
            parts.append(c + " ".join(fmt(p) for p in pts))
        parts.append("Z")
    return "".join(parts)


def raster(subs, size, s=1.0, ox=0.0, oy=0.0, ss=1):
    """Rasterise the subpaths (even-odd) with PIL by flattening beziers; returns an "L" mask of `size`."""
    from PIL import ImageChops
    big = (size[0] * ss, size[1] * ss)
    img = Image.new("1", big, 0)
    tf = lambda p: ((p[0] * s + ox) * ss, (p[1] * s + oy) * ss)
    for sub in subs:
        poly, cur = [], None
        for c, pts in sub:
            if c in "ML":
                poly.append(tf(pts[0])); cur = pts[0]
            else:
                p0, p1, p2, p3 = cur, *pts
                for k in range(1, 13):
                    u = k / 12
                    a, b, cc, dd = (1 - u) ** 3, 3 * u * (1 - u) ** 2, 3 * u * u * (1 - u), u ** 3
                    poly.append(tf((a * p0[0] + b * p1[0] + cc * p2[0] + dd * p3[0], a * p0[1] + b * p1[1] + cc * p2[1] + dd * p3[1])))
                cur = p3
        layer = Image.new("1", big, 0)
        ImageDraw.Draw(layer).polygon(poly, fill=1)
        img = ImageChops.logical_xor(img, layer)
    out = img.convert("L").point(lambda v: 255 if v else 0)
    return out.resize(size, Image.LANCZOS) if ss > 1 else out


def art_on_black(subs, w, h, col, size, frac, bg=(0, 0, 0)):
    s = size * frac / max(w, h)
    m = raster(subs, (size, size), s, size / s / 2 * s - w * s / 2, size / 2 - h * s / 2, ss=4)
    img = Image.new("RGB", (size, size), bg)
    img.paste(Image.new("RGB", (size, size), tuple(int(col[i:i + 2], 16) for i in (1, 3, 5))), mask=m)
    return img


def render_assets(subs, w, h, col):
    """Play Store, web and preview PNGs (set ICON_RENDER=1)."""
    def save(img, rel):
        path = os.path.join(ROOT, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        img.convert("RGBA").save(path)
    save(art_on_black(subs, w, h, col, 512, 0.80), "branding/play-store-icon-512.png")
    save(art_on_black(subs, w, h, col, 512, 0.80), "web/public/icon-512.png")
    save(art_on_black(subs, w, h, col, 192, 0.80), "web/public/icon-192.png")
    save(art_on_black(subs, w, h, col, 512, 0.58), "web/public/icon-maskable-512.png")  # inside the 80% maskable safe zone
    save(art_on_black(subs, w, h, col, 48, 0.92), "web/public/favicon.png")
    shutil.copyfile(SVG_OUT, os.path.join(ROOT, "web/public/favicon.svg"))
    fg = art_on_black(subs, w, h, col, 432, 60 / 108)
    for name, rad in (("circle", 216), ("squircle", 86)):
        m = Image.new("L", (1728, 1728), 0)
        ImageDraw.Draw(m).rounded_rectangle((0, 0, 1727, 1727), rad * 4, fill=255)
        m = m.resize((432, 432), Image.LANCZOS)
        out = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
        out.paste(fg.convert("RGBA"), mask=m)
        save(out, "branding/previews/adaptive-%s.png" % name)


def main():
    res = sys.argv[1] if len(sys.argv) > 1 else None
    mask, col, d, h = trace()
    w = mask.size[0]
    subs = parse(d, 1, h)
    svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d"><path fill="%s" fill-rule="evenodd" d="%s"/></svg>\n' % (
        w, h, w, h, col, emit(subs, 1, 0, 0, 1))
    open(SVG_OUT, "w").write(svg)
    r = raster(subs, mask.size)
    m = mask.convert("1")
    inter = sum(1 for a, b in zip(r.getdata(), m.getdata()) if a and b)
    union = sum(1 for a, b in zip(r.getdata(), m.getdata()) if a or b)
    print("IoU %.4f  colour %s  svg %d bytes  size %dx%d" % (inter / union, col, len(svg), w, h))
    if os.environ.get("ICON_RENDER"):
        render_assets(subs, w, h, col)
    if not res:
        return
    s = BOX / max(w, h)
    ox, oy = 54 - w * s / 2, 54 - h * s / 2
    pd = emit(subs, s, ox, oy, 2)
    dr = os.path.join(res, "drawable")
    os.makedirs(dr, exist_ok=True)

    def vec(fill, note):
        return ('<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
                '    android:width="108dp" android:height="108dp"\n'
                '    android:viewportWidth="108" android:viewportHeight="108">\n'
                '    <!-- %s Generated by tools/icon/trace_icon.py; do not edit by hand. -->\n'
                '    <path android:fillColor="%s" android:fillType="evenOdd"\n'
                '        android:pathData="%s" />\n</vector>\n') % (note, fill, pd)

    open(os.path.join(dr, "ic_launcher_foreground.xml"), "w").write(vec(col, "Traced art, fitted in the 66-unit safe zone."))
    open(os.path.join(dr, "ic_launcher_monochrome.xml"), "w").write(vec("#FFFFFF", "Themed icon (Android 13)."))
    open(os.path.join(dr, "ic_launcher_background.xml"), "w").write(
        '<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">\n'
        '    <solid android:color="#000000" />\n</shape>\n')
    print("path data %d bytes" % len(pd))


if __name__ == "__main__":
    main()
