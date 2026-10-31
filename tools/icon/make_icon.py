"""Generates the launcher icon, themed icon, splash and word-mark vectors ("Living Water").

The mark is one flowing stroke that reads as a W and as a wave, gold into parchment, inside a frosted glass orb on
deep teal. Everything is drawn in the 108-unit adaptive-icon viewport; the orb (r 30) sits inside both the 66dp safe
zone and the splash screen's 2/3 icon circle.

Usage: python3 tools/icon/make_icon.py app/src/main/res
"""
import os
import sys

RES = sys.argv[1]

PARCH, GOLD, GOLD_LIGHT, AQUA = "#FBF8F1", "#E0A526", "#F7CB5E", "#BFEFF1"
SPLASH_BG = "#0B464B"  # the splash and intro background (also the middle of the icon's gradient)

# One continuous W: rounded valleys and a soft middle crest, so it also reads as moving water.
FLOW = ("M32,45 C35.5,45 37,48.5 38.5,53 L43,66 Q45,71 47,66 L51.8,52.5 Q54,47 56.2,52.5 "
        "L61,66 Q63,71 65,66 L69.5,53 C71,48.5 72.5,45 76,45")
ORB = "M54,24 A30,30 0 1,1 54,84 A30,30 0 1,1 54,24 Z"
RING = "M54,24.6 A29.4,29.4 0 1,1 54,83.4 A29.4,29.4 0 1,1 54,24.6 Z"

AAPT = 'xmlns:aapt="http://schemas.android.com/aapt"'
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'


def write(name, body):
    with open(os.path.join(RES, "drawable", name), "w") as f:
        f.write(body)


def stroke_gradient():
    return f'''<aapt:attr name="android:strokeColor">
                <gradient android:type="linear" android:startX="32" android:startY="0" android:endX="76" android:endY="0">
                    <item android:offset="0" android:color="{GOLD_LIGHT}" />
                    <item android:offset="0.55" android:color="{PARCH}" />
                    <item android:offset="1" android:color="{AQUA}" />
                </gradient>
            </aapt:attr>'''


def glass_fill():
    return '''<aapt:attr name="android:fillColor">
                <gradient android:type="radial" android:centerX="46" android:centerY="42" android:gradientRadius="48">
                    <item android:offset="0" android:color="#38FFFFFF" />
                    <item android:offset="1" android:color="#0AFFFFFF" />
                </gradient>
            </aapt:attr>'''


def ring_stroke():
    # Contour glow: bright at the top edge, fading, with a cool tint at the bottom.
    return '''<aapt:attr name="android:strokeColor">
                <gradient android:type="linear" android:startX="54" android:startY="24" android:endX="64" android:endY="84">
                    <item android:offset="0" android:color="#F2FFFFFF" />
                    <item android:offset="0.5" android:color="#33FFFFFF" />
                    <item android:offset="1" android:color="#999FE3E6" />
                </gradient>
            </aapt:attr>'''


def mark(names=False, trim="1", fill_alpha="1", stroke_alpha="1"):
    """The orb, its contour, the gold glow under the stroke, and the stroke. [names] adds animation targets."""
    n = (lambda s: f' android:name="{s}"') if names else (lambda s: "")
    return f'''    <group{n("orb")} android:pivotX="54" android:pivotY="54"{' android:scaleX="1.35" android:scaleY="1.35"' if names else ""}>
        <path{n("glass")} android:pathData="{ORB}" android:fillAlpha="{fill_alpha}">
            {glass_fill()}
        </path>
        <path{n("ring")} android:pathData="{RING}" android:strokeWidth="1.2" android:strokeAlpha="{stroke_alpha}">
            {ring_stroke()}
        </path>
    </group>
    <!-- Soft gold glow under the stroke. Vectors cannot blur, so three faint bands step the light down; any stronger
         and the edge reads as an outline rather than a glow. -->
    <path{n("glowWide")} android:pathData="{FLOW}" android:strokeColor="{GOLD_LIGHT}" android:strokeAlpha="0.06"
        android:strokeWidth="14" android:strokeLineCap="round" android:strokeLineJoin="round" android:trimPathEnd="{trim}" />
    <path{n("glowMid")} android:pathData="{FLOW}" android:strokeColor="{GOLD_LIGHT}" android:strokeAlpha="0.10"
        android:strokeWidth="11" android:strokeLineCap="round" android:strokeLineJoin="round" android:trimPathEnd="{trim}" />
    <path{n("glow")} android:pathData="{FLOW}" android:strokeColor="{GOLD_LIGHT}" android:strokeAlpha="0.16"
        android:strokeWidth="8.5" android:strokeLineCap="round" android:strokeLineJoin="round" android:trimPathEnd="{trim}" />
    <path{n("flow")} android:pathData="{FLOW}" android:strokeWidth="6" android:strokeLineCap="round"
        android:strokeLineJoin="round" android:trimPathEnd="{trim}">
            {stroke_gradient()}
    </path>
'''


write("ic_launcher_background.xml", f'''<vector {NS} {AAPT}
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <!-- Deep teal, lit from just above the centre. -->
    <path android:pathData="M0,0 H108 V108 H0 Z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="radial" android:centerX="54" android:centerY="43" android:gradientRadius="97">
                <item android:offset="0" android:color="#16666D" />
                <item android:offset="0.6" android:color="{SPLASH_BG}" />
                <item android:offset="1" android:color="#052A2C" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
''')

write("ic_launcher_foreground.xml", f'''<vector {NS} {AAPT}
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <!-- Living Water: a glass orb holding one flowing stroke that reads as a W. Generated by tools/icon/make_icon.py. -->
{mark()}</vector>
''')

write("ic_launcher_monochrome.xml", f'''<vector {NS}
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <!-- Themed icon: the orb's outline and the stroke. -->
    <path android:pathData="M54,25 A29,29 0 1,1 54,83 A29,29 0 1,1 54,25 Z" android:strokeColor="#FFFFFFFF" android:strokeWidth="2.2" />
    <path android:pathData="{FLOW}" android:strokeColor="#FFFFFFFF" android:strokeWidth="7"
        android:strokeLineCap="round" android:strokeLineJoin="round" />
</vector>
''')

# Splash: 288dp icon area without an icon background; the orb stays inside the 192dp circle. Starts empty: the stroke
# draws itself, then the orb condenses around it and a ripple runs outward (see splash_icon_animated.xml).
write("splash_icon.xml", f'''<vector {NS} {AAPT}
    android:width="288dp" android:height="288dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <group android:name="ripple" android:pivotX="54" android:pivotY="54">
        <path android:name="rippleRing" android:pathData="{ORB}" android:strokeColor="{AQUA}" android:strokeWidth="0.8"
            android:strokeAlpha="0" />
    </group>
{mark(names=True, trim="0", fill_alpha="0", stroke_alpha="0")}</vector>
''')

write("word_mark.xml", f'''<vector {NS} {AAPT}
    android:width="288dp" android:height="288dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <!-- The splash icon's final frame, used by the in-app intro so the hand-off is seamless. -->
{mark()}</vector>
''')

write("splash_icon_animated.xml", '''<?xml version="1.0" encoding="utf-8"?>
<!-- Splash: the stroke draws itself with its glow trailing, the glass orb condenses around it with a small overshoot,
     and one ripple runs outward. Generated by tools/icon/make_icon.py. -->
<animated-vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:drawable="@drawable/splash_icon">
    <target android:name="flow">
        <aapt:attr name="android:animation">
            <objectAnimator android:propertyName="trimPathEnd" android:valueFrom="0" android:valueTo="1"
                android:duration="560" android:interpolator="@android:interpolator/fast_out_slow_in" />
        </aapt:attr>
    </target>
    <target android:name="glow">
        <aapt:attr name="android:animation">
            <objectAnimator android:propertyName="trimPathEnd" android:valueFrom="0" android:valueTo="1"
                android:startOffset="60" android:duration="560" android:interpolator="@android:interpolator/fast_out_slow_in" />
        </aapt:attr>
    </target>
    <target android:name="glowMid">
        <aapt:attr name="android:animation">
            <objectAnimator android:propertyName="trimPathEnd" android:valueFrom="0" android:valueTo="1"
                android:startOffset="90" android:duration="560" android:interpolator="@android:interpolator/fast_out_slow_in" />
        </aapt:attr>
    </target>
    <target android:name="glowWide">
        <aapt:attr name="android:animation">
            <objectAnimator android:propertyName="trimPathEnd" android:valueFrom="0" android:valueTo="1"
                android:startOffset="120" android:duration="560" android:interpolator="@android:interpolator/fast_out_slow_in" />
        </aapt:attr>
    </target>
    <target android:name="orb">
        <aapt:attr name="android:animation">
            <set>
                <objectAnimator android:propertyName="scaleX" android:valueFrom="1.35" android:valueTo="1"
                    android:startOffset="380" android:duration="460" android:interpolator="@interpolator/word_bounce" />
                <objectAnimator android:propertyName="scaleY" android:valueFrom="1.35" android:valueTo="1"
                    android:startOffset="380" android:duration="460" android:interpolator="@interpolator/word_bounce" />
            </set>
        </aapt:attr>
    </target>
    <target android:name="glass">
        <aapt:attr name="android:animation">
            <objectAnimator android:propertyName="fillAlpha" android:valueFrom="0" android:valueTo="1"
                android:startOffset="380" android:duration="300" />
        </aapt:attr>
    </target>
    <target android:name="ring">
        <aapt:attr name="android:animation">
            <objectAnimator android:propertyName="strokeAlpha" android:valueFrom="0" android:valueTo="1"
                android:startOffset="380" android:duration="300" />
        </aapt:attr>
    </target>
    <target android:name="ripple">
        <aapt:attr name="android:animation">
            <set>
                <objectAnimator android:propertyName="scaleX" android:valueFrom="1" android:valueTo="1.5"
                    android:startOffset="620" android:duration="420" android:interpolator="@android:interpolator/decelerate_cubic" />
                <objectAnimator android:propertyName="scaleY" android:valueFrom="1" android:valueTo="1.5"
                    android:startOffset="620" android:duration="420" android:interpolator="@android:interpolator/decelerate_cubic" />
            </set>
        </aapt:attr>
    </target>
    <target android:name="rippleRing">
        <aapt:attr name="android:animation">
            <set android:ordering="sequentially">
                <objectAnimator android:propertyName="strokeAlpha" android:valueFrom="0" android:valueTo="0.8"
                    android:startOffset="620" android:duration="60" />
                <objectAnimator android:propertyName="strokeAlpha" android:valueFrom="0.8" android:valueTo="0"
                    android:duration="360" />
            </set>
        </aapt:attr>
    </target>
</animated-vector>
''')
