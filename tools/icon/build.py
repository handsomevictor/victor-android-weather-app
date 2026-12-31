#!/usr/bin/env python3
"""Draws the launcher icon: a sun behind a cloud, with rain on one side and snow on the other.

Usage: build.py [--preview sheet.svg]

Writes the vector drawables of the app. The colours are in theme_tokens.xml. Everything stays inside the safe zone of Android: a circle
with a radius of 33 around the middle of a picture of 108 x 108. Only the glow of the sun is larger.
"""
import argparse
import math
import re
from pathlib import Path

RES = Path(__file__).resolve().parents[2] / "app/src/main/res"
# x, y, radius. The three circles of the cloud, from the left to the right, and its lower edge.
CIRCLES, BOTTOM = [(39.1, 56.3, 10.4), (53.0, 48.2, 15.1), (66.9, 55.7, 11.0)], 66.7
SUN = (66.5, 38.0, 12.0)
# Few and large, because the icon is small on a home screen.
DROPS, DROP, DROP_WIDTH = [(43.4, 72.0), (53.0, 72.0)], (-2.6, 6.6), 3.4
FLAKES, FLAKE, FLAKE_WIDTH = [(65.4, 76.0)], 5.6, 2.5
# Between the sun and the cloud when both have the same colour.
GAP = 2.6


def crossing(a, b, above=True):
    """Where two circles meet: the upper one of the two points, or the lower one."""
    (ax, ay, ar), (bx, by, br) = a, b
    apart = math.hypot(bx - ax, by - ay)
    along = (ar ** 2 - br ** 2 + apart ** 2) / (2 * apart)
    aside = math.sqrt(ar ** 2 - along ** 2)
    ux, uy = (bx - ax) / apart, (by - ay) / apart
    points = [(ax + along * ux + s * aside * uy, ay + along * uy - s * aside * ux) for s in (1, -1)]
    return sorted(points, key=lambda p: p[1])[0 if above else 1]


def n(*values):
    return " ".join(("%.2f" % v).rstrip("0").rstrip(".") for v in values)


def arc(radius, to, large=False, clockwise=True):
    return "A%s 0 %d %d %s" % (n(radius, radius), large, clockwise, n(*to))


def cloud():
    left, middle, right = CIRCLES
    # The outer circles touch the lower edge.
    first, last = (left[0], left[1] + left[2]), (right[0], right[1] + right[2])
    assert abs(first[1] - BOTTOM) < 0.01 and abs(last[1] - BOTTOM) < 0.01
    return "M%s%s%s%sZ" % (n(*first), arc(left[2], crossing(left, middle)), arc(middle[2], crossing(middle, right)), arc(right[2], last, large=True))


def round_sun():
    x, y, r = SUN
    return "M%s%s%sZ" % (n(x - r, y), arc(r, (x + r, y)), arc(r, (x - r, y)))


def cut_sun():
    """Without the part that the cloud and the gap around it cover."""
    middle, right = [(x, y, r + GAP) for x, y, r in CIRCLES[1:]]
    start, corner = crossing(SUN, middle), crossing(middle, right)
    end = max((p for above in (True, False) for p in [crossing(SUN, right, above)]), key=lambda p: p[0])
    return "M%s%s%s%sZ" % (n(*start), arc(SUN[2], end, large=True), arc(right[2], corner, clockwise=False), arc(middle[2], start, clockwise=False))


def drops():
    return "".join("M%sl%s" % (n(*d), n(*DROP)) for d in DROPS)


def flakes():
    turns = [math.radians(a) for a in (90, 30, -30)]
    return "".join("M%sL%s" % (n(x - FLAKE * math.cos(a), y - FLAKE * math.sin(a)), n(x + FLAKE * math.cos(a), y + FLAKE * math.sin(a)))
                   for x, y in FLAKES for a in turns)


def gradient(kind, stops, **where):
    places = "".join(' android:%s="%s"' % (name, n(value)) for name, value in where.items())
    items = "".join('\n                <item android:color="%s" android:offset="%s" />' % (color, n(offset)) for offset, color in stops)
    return ('\n        <aapt:attr name="android:fillColor">\n            <gradient android:type="%s"%s>%s\n            </gradient>\n        </aapt:attr>'
            % (kind, places, items))


def filled(path, color=None, inside=""):
    fill = '\n        android:fillColor="%s"' % color if color else ""
    end = ">%s\n    </path>" % inside if inside else " />"
    return '\n    <path%s\n        android:pathData="%s"%s' % (fill, path, end)


def drawn(path, color, width):
    return ('\n    <path\n        android:pathData="%s"\n        android:strokeWidth="%s"\n        android:strokeColor="%s"\n        android:strokeLineCap="round" />'
            % (path, n(width), color))


def vector(content, comment):
    aapt = '\n    xmlns:aapt="http://schemas.android.com/aapt"' if "aapt:" in content else ""
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- %s Made by tools/icon/build.py. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"%s\n    android:width="108dp"\n    android:height="108dp"\n'
            '    android:viewportWidth="108"\n    android:viewportHeight="108">%s\n</vector>\n' % (comment, aapt, content))


def circle(x, y, r):
    return "M%s%s%sZ" % (n(x - r, y), arc(r, (x + r, y)), arc(r, (x - r, y)))


def drawables():
    x, y, r = SUN
    top = CIRCLES[1][1] - CIRCLES[1][2]
    white = "@android:color/white"
    return {
        "background": vector(filled("M0 0H108V108H0Z", inside=gradient(
            "linear", [(0, "@color/launcher_sky_top"), (1, "@color/launcher_sky_bottom")], startX=0, startY=18, endX=0, endY=90)), "The sky behind the icon."),
        "foreground": vector(
            filled(circle(x, y, 2 * r), inside=gradient("radial", [(0.45, "@color/launcher_glow"), (1, "@color/launcher_glow_end")], centerX=x, centerY=y, gradientRadius=2 * r))
            + filled(round_sun(), inside=gradient("radial", [(0, "@color/launcher_sun_light"), (1, "@color/launcher_sun")], centerX=x - 0.2 * r, centerY=y - 0.3 * r, gradientRadius=1.5 * r))
            + filled(cloud(), inside=gradient("linear", [(0, "@android:color/white"), (1, "@color/launcher_cloud_shade")], startX=0, startY=top, endX=0, endY=BOTTOM))
            + drawn(drops(), "@color/launcher_rain", DROP_WIDTH) + drawn(flakes(), white, FLAKE_WIDTH),
            "A sun behind a cloud, with rain and snow."),
        "monochrome": vector(
            filled(cut_sun(), white) + filled(cloud(), white) + drawn(drops(), white, DROP_WIDTH) + drawn(flakes(), white, FLAKE_WIDTH),
            "The same in one colour, for the themed icons of Android."),
    }


def as_svg(text, number, colors):
    """Only what this script writes, to look at it without a phone."""
    defs, body = [], []
    for part in re.findall(r"<path[^>]*/>|<path.*?</path>", text, re.S):
        get = lambda name: (re.search(r'android:%s="([^"]*)"' % name, part) or [None, None])[1]
        real = lambda name: colors(name.split("/")[1]) if name else None
        paint = 'fill="none" stroke="%s" stroke-width="%s" stroke-linecap="round"' % (real(get("strokeColor"))[0], get("strokeWidth")) if get("strokeColor") else None
        if "<gradient" in part:
            key = "g%d_%d" % (number, len(defs))
            stops = "".join('<stop offset="%s" stop-color="%s" stop-opacity="%s"/>' % (o, *real(c)) for c, o in re.findall(r'android:color="([^"]*)" android:offset="([^"]*)"', part))
            if get("type") == "linear":
                defs.append('<linearGradient id="%s" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="%s" y2="%s">%s</linearGradient>' % (key, get("startY"), get("endY"), stops))
            else:
                defs.append('<radialGradient id="%s" gradientUnits="userSpaceOnUse" cx="%s" cy="%s" r="%s">%s</radialGradient>' % (key, get("centerX"), get("centerY"), get("gradientRadius"), stops))
            paint = 'fill="url(#%s)"' % key
        body.append('<path d="%s" %s/>' % (get("pathData"), paint or 'fill="%s"' % real(get("fillColor"))[0]))
    return "<defs>%s</defs>%s" % ("".join(defs), "".join(body))


def preview(files):
    tokens = (RES / "values/theme_tokens.xml").read_text()

    def colors(name):
        value = "FFFFFFFF" if name == "white" else re.search(r'name="%s">#(\w+)<' % name, tokens)[1].rjust(8, "F")
        return "#" + value[2:], "%.2f" % (int(value[:2], 16) / 255)
    layers = [as_svg(files["background"], 0, colors) + as_svg(files["foreground"], 1, colors),
              '<rect width="108" height="108" fill="#35506E"/>' + as_svg(files["monochrome"], 2, colors)]
    out = []
    for i, content in enumerate(layers):
        for j, (clip, x, y, size) in enumerate((("ci", 0, 0, 300), ("sq", 340, 0, 300), ("ci", 100, 340, 66), ("sq", 460, 340, 66))):
            out.append('<svg x="%d" y="%d" width="%d" height="%d" viewBox="18 18 72 72"><g clip-path="url(#%s)">%s</g></svg>' % (40 + x + i * 720, 40 + y, size, size, clip, content))
    return ('<svg xmlns="http://www.w3.org/2000/svg" width="1440" height="1440"><defs><clipPath id="ci"><circle cx="54" cy="54" r="36"/></clipPath>'
            '<clipPath id="sq"><rect x="18" y="18" width="72" height="72" rx="19"/></clipPath></defs><rect width="1440" height="1440" fill="#2B3340"/>%s</svg>' % "".join(out))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--preview")
    options = parser.parse_args()
    files = drawables()
    for name, text in files.items():
        (RES / ("drawable/ic_launcher_%s.xml" % name)).write_text(text)
    if options.preview:
        Path(options.preview).write_text(preview(files))


if __name__ == "__main__":
    main()
