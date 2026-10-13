"""Generates the launcher icon, themed icon, splash and word-mark vectors from Source Serif 4.

Usage: python3 tools/icon/make_icon.py <dir containing fontTools> core/designsystem/src/main/res/font/source_serif_4_semibold.ttf app/src/main/res <scratch dir>
"""
import sys, math, os
sys.path.insert(0, sys.argv[1])
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
FONT, RES = sys.argv[2], sys.argv[3]
TEAL, PARCH, GOLD = "#0F5C62", "#FBF8F1", "#E0A526"

def w_path(cx, cy, width):
    f = TTFont(FONT); gs = f.getGlyphSet(); g = gs[f.getBestCmap()[ord('W')]]
    x0, y0, x1, y1 = 12, -5, 965, 664
    s = width / (x1 - x0)
    h = (y1 - y0) * s
    pen = SVGPathPen(gs, ntos=lambda v: ("%.2f" % v).rstrip('0').rstrip('.'))
    # font y-up -> view y-down, centred on (cx, cy)
    g.draw(TransformPen(pen, (s, 0, 0, -s, cx - (x0 + x1) / 2 * s, cy + (y0 + y1) / 2 * s)))
    return pen.getCommands()

def cookie(cx, cy, r, lobes=9, depth=0.075, n=216):
    # soft scalloped "cookie" (Material 3 Expressive shape family)
    pts = []
    for i in range(n):
        t = 2 * math.pi * i / n
        rr = r * (1 - depth + depth * math.cos(lobes * t))
        pts.append((cx + rr * math.sin(t), cy - rr * math.cos(t)))
    return "M" + " L".join("%.2f,%.2f" % p for p in pts) + " Z"

C = cookie(54, 54, 33, lobes=10, depth=0.05)
W = w_path(54, 55, 36)
open(os.path.join(sys.argv[4], "paths.txt"), "w").write(C + "\n" + W)

def write(name, body):
    open(os.path.join(RES, "drawable", name), "w").write(body)

write("ic_launcher_foreground.xml", f'''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <!-- parchment "cookie" (Material Expressive shape) with a serif W from Source Serif 4, inside the 66dp safe zone -->
    <path android:fillColor="{PARCH}" android:pathData="{C}" />
    <path android:fillColor="{TEAL}" android:pathData="{W}" />
    <!-- gold bookmark ribbon -->
    <path android:fillColor="{GOLD}" android:pathData="M65,21 L71.5,21 L71.5,33 L68.25,30.25 L65,33 Z" />
</vector>
''')

write("ic_launcher_monochrome.xml", f'''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <!-- themed icon: the cookie with the W cut out -->
    <path android:fillColor="#FFFFFFFF" android:fillType="evenOdd" android:pathData="{C} {W}" />
</vector>
''')

# Splash: 288dp icon area without an icon background; content stays inside the 192dp circle.
write("splash_icon.xml", f'''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="288dp" android:height="288dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <group android:name="cookie" android:pivotX="54" android:pivotY="54" android:scaleX="0" android:scaleY="0">
        <path android:fillColor="{TEAL}" android:pathData="{C}" />
    </group>
    <group android:name="ribbon" android:pivotX="68.25" android:pivotY="21" android:scaleY="0">
        <path android:fillColor="{GOLD}" android:pathData="M65,21 L71.5,21 L71.5,33 L68.25,30.25 L65,33 Z" />
    </group>
    <group android:name="letter" android:pivotX="54" android:pivotY="55" android:scaleX="0.2" android:scaleY="0.2">
        <path android:name="w" android:fillColor="{PARCH}" android:fillAlpha="0" android:pathData="{W}" />
    </group>
</vector>
''')

write("word_mark.xml", f'''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="288dp" android:height="288dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <!-- The splash icon's final frame, used by the in-app intro so the hand-off is seamless. -->
    <path android:fillColor="{TEAL}" android:pathData="{C}" />
    <path android:fillColor="{GOLD}" android:pathData="M65,21 L71.5,21 L71.5,33 L68.25,30.25 L65,33 Z" />
    <path android:fillColor="{PARCH}" android:pathData="{W}" />
</vector>
''')
