#!/usr/bin/env python3
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
"""Draws the Epicormick icon: a tree of circuit traces in the greens of the Dematerialis palette with a 10 px dark
outline, on the exact frame of Kilonova's icon (1024 px, rounded square 28..996, 14 px outline). The low pale shoot
on the left trunk is the epicormic one. Writes art/icon_app.png and the launcher PNGs. Run from the repository root."""
from PIL import Image, ImageDraw

S = 4  # supersampling
W = 1024
OUTLINE = (8, 18, 24)        # #081218
BG = (66, 79, 82)            # #424f52
DEEP = (104, 152, 140)       # #68988c
MID = (124, 171, 156)        # #7cab9c
LEAF = (156, 200, 176)       # #9cc8b0
NEW = (214, 236, 196)        # #d6ecc4, the new shoot
LW = 10

# (colour, width, points, node radius at the last point or 0), back to front. Few and thick: the icon has to hold its
# own among solid shapes at dock size.
TRACES = [
    # left trunk
    (DEEP, 56, [(366, 880), (366, 640), (220, 494), (220, 434)], 62),
    (DEEP, 46, [(300, 574), (300, 336), (254, 290)], 58),
    # right trunk
    (MID, 56, [(658, 880), (658, 660), (820, 498), (820, 470)], 62),
    (MID, 46, [(724, 594), (724, 336), (770, 290)], 58),
    # middle trunk
    (LEAF, 66, [(512, 880), (512, 420), (584, 348), (584, 212)], 72),
    (LEAF, 50, [(512, 500), (416, 404), (416, 240)], 60),
    # the epicormic shoot, low on the old wood
    (NEW, 46, [(366, 766), (260, 660), (232, 660)], 58),
]
PADS = [(366, 76), (512, 86), (658, 76)]  # x, width of the feet

img = Image.new("RGBA", (W * S, W * S), (0, 0, 0, 0))
d = ImageDraw.Draw(img)

def box(x0, y0, x1, y1, r, fill):
    d.rounded_rectangle([x0 * S, y0 * S, x1 * S, y1 * S], radius=r * S, fill=fill)

def circle(c, r, fill):
    d.ellipse([(c[0] - r) * S, (c[1] - r) * S, (c[0] + r) * S, (c[1] + r) * S], fill=fill)

def stroke(points, width, fill):
    d.line([(x * S, y * S) for x, y in points], fill=fill, width=width * S, joint="curve")
    for p in points:
        circle(p, width / 2, fill)

LIFT = 20  # the tree is laid out this much low
TRACES = [(c, w, [(x, y - LIFT) for x, y in p], r) for c, w, p, r in TRACES]

box(28, 28, 996, 996, 157, OUTLINE)
box(42, 42, 982, 982, 143, BG)

# all the outlines first, then all the fills, so that joints stay open
for _, width, points, _ in TRACES:
    stroke(points, width + 2 * LW, OUTLINE)
for x, width in PADS:
    box(x - width / 2 - LW, 858 - LIFT - LW, x + width / 2 + LW, 926 - LIFT + LW, 12 + LW, OUTLINE)
for colour, width, points, _ in TRACES:
    stroke(points, width, colour)
for (x, width), colour in zip(PADS, (DEEP, LEAF, MID)):
    box(x - width / 2, 858 - LIFT, x + width / 2, 926 - LIFT, 12, colour)

# the ring nodes
for colour, _, points, r in TRACES:
    if r:
        end = points[-1]
        circle(end, r + LW, OUTLINE)
        circle(end, r, colour)
        circle(end, r * 0.46 + LW / 2, OUTLINE)
        circle(end, r * 0.46 - LW / 2, BG)

img.resize((W, W), Image.LANCZOS).save("art/icon_app.png")
for density, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
    img.resize((px, px), Image.LANCZOS).save(f"app/src/main/res/mipmap-{density}/ic_launcher.png")
