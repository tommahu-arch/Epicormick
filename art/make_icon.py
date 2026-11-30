#!/usr/bin/env python3
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
"""Draws art/icon_app.png: the Epicormick icon (stem with two leaves) in the Dematerialis palette,
on the exact frame of Kilonova's icon (art/icon_app.png there): 1024 px, rounded square 28..996, 14 px outline."""
import math
from PIL import Image, ImageDraw

S = 4  # supersampling
W = 1024
OUTLINE = (8, 18, 24)        # #081218
BG = (66, 79, 82)            # #424f52
STEM = (200, 209, 210)       # #c8d1d2 (light, as the house glyph)
LEAF_A = (124, 171, 156)     # #7cab9c
LEAF_B = (88, 123, 119)      # #587b77
LEAF_C = (114, 164, 154)     # #72a49a
LW = 14

img = Image.new("RGBA", (W * S, W * S), (0, 0, 0, 0))
d = ImageDraw.Draw(img)

def sc(p): return (p[0] * S, p[1] * S)

# frame
d.rounded_rectangle([28 * S, 28 * S, 996 * S, 996 * S], radius=157 * S, fill=OUTLINE)
d.rounded_rectangle([42 * S, 42 * S, 982 * S, 982 * S], radius=143 * S, fill=BG)

def poly(points, fill, width=LW):
    pts = [sc(p) for p in points]
    d.polygon(pts, fill=fill)
    d.line(pts + [pts[0], pts[1]], fill=OUTLINE, width=width * S, joint="curve")
    r = width * S / 2
    for x, y in pts:
        d.ellipse([x - r, y - r, x + r, y + r], fill=OUTLINE)

def leaf(base, tip, width, fill):
    bx, by = base; tx, ty = tip
    dx, dy = tx - bx, ty - by
    L = math.hypot(dx, dy)
    nx, ny = -dy / L, dx / L
    def at(t, o): return (bx + dx * t + nx * o * width, by + dy * t + ny * o * width)
    pts = [base, at(0.22, 0.52), at(0.62, 0.5), tip, at(0.7, -0.42), at(0.3, -0.5)]
    poly(pts, fill)
    # midrib
    a, b = sc(at(0.12, 0)), sc(at(0.78, 0))
    d.line([a, b], fill=OUTLINE, width=9 * S)

# leaves first (their bases are hidden behind the trunk), then the trunk, then the bud on top
leaf((520, 600), (856, 330), 200, LEAF_A)   # right, upper
leaf((504, 700), (168, 470), 190, LEAF_B)   # left, lower
poly([(462, 850), (482, 430), (542, 430), (562, 850)], STEM)   # trunk, wider at the foot
leaf((512, 440), (512, 190), 150, LEAF_C)   # the new shoot on top

out = img.resize((W, W), Image.LANCZOS)
out.save("art/icon_app.png")
