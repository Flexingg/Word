"""Builds the launch-animation growth map from branding/word-icon.svg.

The map is a PNG (opaque RGB): R = reveal time 0..1 (geodesic distance along the art from the seed, normalised),
G = art coverage (antialiased), B = 0. (Opaque on purpose: an alpha channel would be premultiplied by Android's decoder
and corrupt the reveal value at antialiased edges.) The art is padded by PAD px so glows fit inside the image.

A pixel is visible when reveal <= progress. Dijkstra runs only through art pixels, starting at the seed (the lowest art
component near the horizontal centre). Art that is not connected through the mask (the seed itself, stray leaves) is
bridged across gaps at 4x cost, widening the search radius until everything is reached.

Writes app/src/main/res/drawable-nodpi/word_growth.png and web/public/launch/word-growth.png; prints the constants
(map size, seed) used by WordIntro.kt and web/src/launch/growth.ts.

Usage: python3 tools/icon/growth_map.py
"""
import heapq
import math
import os
import re
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(__file__))
import trace_icon  # noqa: E402

ROOT = trace_icon.ROOT
ART_W = 512
PAD = 24
BRIDGE_COST = 4.0
OUTS = ["app/src/main/res/drawable-nodpi/word_growth.png", "web/public/launch/word-growth.png"]


def load_subs():
    d = re.search(r' d="([^"]+)"', open(trace_icon.SVG_OUT).read()).group(1)
    subs, sub = [], None
    for cmd, args in re.findall(r"([MLCZ])([^MLCZ]*)", d):
        n = [float(v) for v in re.findall(r"-?\d+(?:\.\d+)?", args)]
        pts = [(n[i], n[i + 1]) for i in range(0, len(n), 2)]
        if cmd == "M":
            sub = [("M", pts)]
        elif cmd == "L":
            sub.append(("L", [pts[0]]))
        elif cmd == "C":
            sub.append(("C", pts))
        else:
            subs.append(sub)
    return subs


def main():
    svg = open(trace_icon.SVG_OUT).read()
    vw, vh = [float(v) for v in re.search(r'viewBox="0 0 (\S+) (\S+)"', svg).groups()]
    scale = ART_W / vw
    aw, ah = ART_W, round(vh * scale)
    W, H = aw + 2 * PAD, ah + 2 * PAD
    cov_im = Image.new("L", (W, H), 0)
    art = trace_icon.raster(load_subs(), (aw, ah), scale, 0, 0, ss=4)
    cov_im.paste(art, (PAD, PAD))
    cov = list(cov_im.getdata())
    on = [c >= 64 for c in cov]
    idx = lambda x, y: y * W + x
    N8 = [(-1, -1, 1.4142), (0, -1, 1), (1, -1, 1.4142), (-1, 0, 1), (1, 0, 1), (-1, 1, 1.4142), (0, 1, 1), (1, 1, 1.4142)]

    # Seed: lowest art pixel within the central 12% of the width.
    cx = W / 2
    seed = max(((x, y) for y in range(H) for x in range(int(cx - 0.06 * W), int(cx + 0.06 * W)) if on[idx(x, y)]),
               key=lambda p: (p[1], -abs(p[0] - cx)))
    INF = float("inf")
    dist = [INF] * (W * H)

    def run(seeds):
        heap = []
        for i, d0 in seeds:
            if d0 < dist[i]:
                dist[i] = d0
                heapq.heappush(heap, (d0, i))
        while heap:
            d, i = heapq.heappop(heap)
            if d > dist[i]:
                continue
            x, y = i % W, i // W
            for dx, dy, c in N8:
                nx, ny = x + dx, y + dy
                if 0 <= nx < W and 0 <= ny < H:
                    j = idx(nx, ny)
                    if on[j] and d + c < dist[j]:
                        dist[j] = d + c
                        heapq.heappush(heap, (d + c, j))

    # The seed's own component first, so the seed grows outward from itself even if it is a separate blob.
    run([(idx(*seed), 0.0)])
    radius = 6
    while True:
        todo = [i for i in range(W * H) if on[i] and dist[i] == INF]
        if not todo:
            break
        offs = [(dx, dy, math.hypot(dx, dy)) for dx in range(-radius, radius + 1) for dy in range(-radius, radius + 1)
                if 1 < math.hypot(dx, dy) <= radius]
        best = {}
        for i in todo:
            x, y = i % W, i // W
            for dx, dy, e in offs:
                nx, ny = x + dx, y + dy
                if 0 <= nx < W and 0 <= ny < H and dist[idx(nx, ny)] < INF:
                    v = dist[idx(nx, ny)] + BRIDGE_COST * e
                    if v < best.get(i, INF):
                        best[i] = v
        if not best:
            radius += 6
            continue
        # Only the cheapest entry per round, so components attach to their nearest neighbour first.
        m = min(best.values())
        run([(i, v) for i, v in best.items() if v <= m + 2])
    reached = [d for d in dist if d < INF]
    top = max(reached)
    print("seed", seed, "map", W, H, "max dist %.1f" % top, "bridge radius", radius)
    rev = [d / top if d < INF else None for d in dist]

    # Fill reveal into the antialiased fringe and a few px beyond, so bilinear sampling never blends in a bogus 0.
    for _ in range(5):
        nxt = list(rev)
        for y in range(H):
            for x in range(W):
                i = idx(x, y)
                if rev[i] is None:
                    vals = [rev[idx(x + dx, y + dy)] for dx, dy, _c in N8
                            if 0 <= x + dx < W and 0 <= y + dy < H and rev[idx(x + dx, y + dy)] is not None]
                    if vals:
                        nxt[i] = min(vals)
        rev = nxt
    out = Image.new("RGB", (W, H))
    out.putdata([(round((r or 0.0) * 255), c, 0) for r, c in zip(rev, cov)])
    for rel in OUTS:
        p = os.path.join(ROOT, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        out.save(p, optimize=True)
        print("wrote", rel, os.path.getsize(p), "bytes")
    print("SEED_X=%.1f SEED_Y=%.1f MAP_W=%d MAP_H=%d" % (seed[0] + 0.5, seed[1] + 0.5, W, H))


if __name__ == "__main__":
    main()
