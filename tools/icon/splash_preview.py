"""Renders docs/icon/splash-0..5.png: the launch animation at progress 0, .2, .4, .6, .8, 1 on a 360x780 black phone.

This is the reference implementation of the maths shared by WordIntro.kt (AGSL shader) and web/src/launch/growth.ts.
Keep the three in step. P is animation progress 0..1 over the first 1.9 s (the last 0.3 s is a plain fade-out of the
finished icon, not shown here).

  f      = grow((P - 0.05) / 0.77)            growth front, 0..1       grow(u) = 0.5 u + 0.5 smoothstep(u)
  fp     = f * (1 + W) + 0.5 W * pop          pop = smoothstep(0, .06, P): the seed shows before growth starts
  a      = clamp((fp - reveal) / W)           0 ahead of the front, 1 well behind it     W = 0.07
  vis    = coverage * smoothstep(0, .35, a)
  colour = mix(#AE73E7, #E3C8FF, (1 - a)^1.5)
  glow   = .6 * mean(vis at 8 taps, r=4 map px) + .4 * mean(vis at 8 taps, r=10)
  amt    = .35 + .9 * sin(pi * clamp((P - .74) / .26))       gentle pulse once the art is complete
  seed   = exp(-(d/10)^2) * smoothstep(0, .06, P) * (1 - .5 smoothstep(.08, .4, P)),  d = map px from the seed
  g      = clamp(glow * amt * .9 + seed * .8);  out = colour*vis + #B98AF0 * g * (1 - vis)
  camera = art rises dy = .8 H - (H/2 + (SEED_Y - MAP_H/2) s) while growing: dy * (1 - smoothstep((P - .05) / .8))

Usage: python3 tools/icon/splash_preview.py
"""
import math
import os

from PIL import Image

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
MAP = os.path.join(ROOT, "web/public/launch/word-growth.png")
SEED = (280.5, 359.5)
PW, PH = 360, 780
ART_FRAC = 0.83
ART_MAP_W = 512
WF = 0.07
PURPLE, FRONT, GLOW = (0xAE, 0x73, 0xE7), (0xE3, 0xC8, 0xFF), (0xB9, 0x8A, 0xF0)
TAPS = [(math.cos(k * math.pi / 4), math.sin(k * math.pi / 4)) for k in range(8)]


def clamp(v, lo=0.0, hi=1.0):
    return lo if v < lo else hi if v > hi else v


def smooth(lo, hi, v):
    t = clamp((v - lo) / (hi - lo))
    return t * t * (3 - 2 * t)


def grow(u):
    u = clamp(u)
    return 0.5 * u + 0.5 * u * u * (3 - 2 * u)


def render(P, rev, cov, w, h):
    f = grow((P - 0.05) / 0.77)
    pop = smooth(0, 0.06, P)
    fp = f * (1 + WF) + 0.5 * WF * pop
    amt = 0.35 + 0.9 * math.sin(math.pi * clamp((P - 0.74) / 0.26))
    seed_k = pop * (1 - 0.5 * smooth(0.08, 0.4, P))
    a_of = [clamp((fp - r) / WF) for r in rev]
    vis = [c * smooth(0, 0.35, a) for c, a in zip(cov, a_of)]
    out = Image.new("RGB", (w, h))
    px = []
    for y in range(h):
        for x in range(w):
            i = y * w + x
            v, a = vis[i], a_of[i]
            glow = 0.0
            for rad, wt in ((4, 0.6), (10, 0.4)):
                s = 0.0
                for dx, dy in TAPS:
                    tx, ty = int(math.floor(x + 0.5 + dx * rad)), int(math.floor(y + 0.5 + dy * rad))
                    if 0 <= tx < w and 0 <= ty < h:
                        s += vis[ty * w + tx]
                glow += wt * s / 8
            d2 = ((x + 0.5 - SEED[0]) ** 2 + (y + 0.5 - SEED[1]) ** 2) / 100.0
            sg = math.exp(-d2) * seed_k
            g = clamp(glow * amt * 0.9 + sg * 0.8)
            m = (1 - a) ** 1.5
            px.append(tuple(
                int(round(255 * clamp((PURPLE[k] + (FRONT[k] - PURPLE[k]) * m) / 255 * v + GLOW[k] / 255 * g * (1 - v))))
                for k in range(3)))
    out.putdata(px)
    return out


def main():
    im = Image.open(MAP).convert("RGB")
    w, h = im.size
    rev = [p[0] / 255 for p in im.getdata()]
    cov = [p[1] / 255 for p in im.getdata()]
    s = PW * ART_FRAC / ART_MAP_W
    dy = 0.8 * PH - (PH / 2 + (SEED[1] - h / 2) * s)
    outdir = os.path.join(ROOT, "docs/icon")
    os.makedirs(outdir, exist_ok=True)
    for n in range(6):
        P = n / 5
        frame = render(P, rev, cov, w, h)
        frame = frame.resize((round(w * s), round(h * s)), Image.LANCZOS)
        cam = dy * (1 - smooth(0, 1, (P - 0.05) / 0.8))
        canvas = Image.new("RGB", (PW, PH), (0, 0, 0))
        canvas.paste(frame, (round(PW / 2 - w * s / 2), round(PH / 2 - h * s / 2 + cam)))
        canvas.save(os.path.join(outdir, "splash-%d.png" % n))
        print("splash-%d.png P=%.1f camera dy=%.0f" % (n, P, cam))


if __name__ == "__main__":
    main()
