#!/usr/bin/env python3
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
"""Grows the speed dial backdrop tree and writes it for the app.

Space colonization: a trunk rises from the bottom and grows toward points scattered in an elliptic crown, so the
branching is irregular but tree-like. Fixed seed: the same tree every time. Own drawing, in the circuit-tree style
(thin traces, ring nodes at some tips); not traced from any picture.

Usage: backdrop_tree.py <preview folder>
Writes app/src/main/kotlin/org/epicormick/browser/BackdropTreeData.kt (generated, do not edit) and previews.
"""
import math
import os
import random
import sys

from PIL import Image, ImageDraw

W, H = 1000, 1400          # design box; the app stretches it to the whole area
SEED = 20261210
STEP = 11                  # growth step
KILL, INFLUENCE = 15, 95  # attractor reached / attractor seen


def grow():
    rnd = random.Random(SEED)
    # Crown: a slightly lopsided ellipse filling the top, with a few lobes so the outline is not a perfect oval.
    cx, cy, rx, ry = 500, 600, 470, 560
    lobes = [(rnd.uniform(0, 2 * math.pi), rnd.uniform(0.04, 0.09), k) for k in (2, 3, 5)]
    attractors = []
    while len(attractors) < 2600:
        x, y = rnd.uniform(0, W), rnd.uniform(0, 1200)
        a = math.atan2((y - cy) / ry, (x - cx) / rx)
        edge = 1 + sum(m * math.sin(k * a + p) for p, m, k in lobes)
        if ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 < edge ** 2 and 30 < y < 1110:
            attractors.append((x, y))
    # Trunk: rises from the bottom with a slight lean until it reaches the crown's influence.
    nodes = [(500.0, float(H), -1)]  # x, y, parent
    x, y = 500.0, float(H)
    while not any(math.hypot(ax - x, ay - y) < INFLUENCE for ax, ay in attractors):
        x += rnd.uniform(-1.5, 1.5)
        y -= STEP
        nodes.append((x, y, len(nodes) - 1))
    for _ in range(500):
        pull = {}
        alive = []
        for ax, ay in attractors:
            best, bd = -1, INFLUENCE
            for i, (nx, ny, _) in enumerate(nodes):
                d = math.hypot(ax - nx, ay - ny)
                if d < bd:
                    best, bd = i, d
            if bd < KILL:
                continue  # reached: the attractor is gone
            alive.append((ax, ay))
            if best >= 0:
                nx, ny, _ = nodes[best]
                v = pull.setdefault(best, [0.0, 0.0])
                v[0] += (ax - nx) / bd
                v[1] += (ay - ny) / bd
        attractors = alive
        if not pull:
            break
        for i, (vx, vy) in pull.items():
            nx, ny, _ = nodes[i]
            vy -= 0.35  # a little light from above
            n = math.hypot(vx, vy) or 1
            j = rnd.uniform(-0.12, 0.12)  # wander
            dx, dy = vx / n, vy / n
            dx, dy = dx * math.cos(j) - dy * math.sin(j), dx * math.sin(j) + dy * math.cos(j)
            nodes.append((nx + dx * STEP, ny + dy * STEP, i))
    # The epicormic shoot: a short pale sprout low on the trunk, to the left.
    base = min(range(len(nodes)), key=lambda i: abs(nodes[i][1] - 1180) if nodes[i][2] < 60 else 1e9)
    shoot_from = len(nodes)
    x, y = nodes[base][0], nodes[base][1]
    parent = base
    for k in range(9):
        a = math.radians(205 - k * 9 + rnd.uniform(-6, 6))
        x, y = x + math.cos(a) * STEP, y + math.sin(a) * STEP
        nodes.append((x, y, parent))
        parent = len(nodes) - 1
    return prune(nodes, shoot_from)


def prune(nodes, shoot_from, min_len=3):
    """Drops twigs shorter than min_len steps (they read as fuzz), then smooths positions a little."""
    n = len(nodes)
    children = [[] for _ in range(n)]
    for i, (_, _, p) in enumerate(nodes):
        if p >= 0:
            children[p].append(i)
    drop = set()
    for i in range(n):
        if children[i] or i >= shoot_from:
            continue
        run = [i]
        j = nodes[i][2]
        while j >= 0 and len(children[j]) == 1 and len(run) < min_len:
            run.append(j)
            j = nodes[j][2]
        if len(run) < min_len and j >= 0:
            drop.update(run)
    keep = [i for i in range(n) if i not in drop]
    index = {old: new for new, old in enumerate(keep)}
    out = [(nodes[i][0], nodes[i][1], index.get(nodes[i][2], -1)) for i in keep]
    # Smoothing: each node moves toward the middle of its parent and its single child, so lines bend, not zigzag.
    m = len(out)
    kids = [[] for _ in range(m)]
    for i, (_, _, p) in enumerate(out):
        if p >= 0:
            kids[p].append(i)
    for _ in range(3):
        nxt = list(out)
        for i, (x, y, p) in enumerate(out):
            if p >= 0 and len(kids[i]) == 1:
                px, py, _ = out[p]
                cx, cy, _ = out[kids[i][0]]
                nxt[i] = (0.5 * x + 0.25 * (px + cx), 0.5 * y + 0.25 * (py + cy), p)
        out = nxt
    return out, index[shoot_from]


def describe(nodes, shoot_from):
    """Per node: width (pipe model, from the number of tips above it), colour, and whether a tip gets a ring."""
    n = len(nodes)
    children = [[] for _ in range(n)]
    for i, (_, _, p) in enumerate(nodes):
        if p >= 0:
            children[p].append(i)
    tips = [0] * n
    for i in reversed(range(n)):
        tips[i] = 1 if not children[i] else sum(tips[c] for c in children[i])
    rnd = random.Random(SEED + 1)
    width = [min(34.0, 1.2 + 1.5 * math.sqrt(t)) for t in tips]
    # The trunk flares where it meets the ground.
    width = [w * (1 + 0.9 * max(0.0, (nodes[i][1] - 1250) / 150) ** 2) for i, w in enumerate(width)]
    colour = []
    for i, (x, y, _) in enumerate(nodes):
        if i >= shoot_from:
            colour.append(3)
        else:
            d = abs(x - 500) / 500
            colour.append(0 if d < 0.3 else (1 if d < 0.65 else 2))
    ring = [not children[i] and rnd.random() < 0.3 for i in range(n)]
    ring[-1] = True  # the shoot ends in a ring
    return width, colour, ring


PAL = [(156, 200, 176), (124, 171, 156), (104, 152, 140), (214, 236, 196)]


def render(path, nodes, width, colour, ring, w, h, bg, alpha):
    S = 2
    img = Image.new("RGB", (w * S, h * S), bg)
    d = ImageDraw.Draw(img)
    sx, sy = w * S / W, h * S / H
    k = min(sx, sy) / S * S
    def col(c):
        return tuple(int(bg[j] + (PAL[c][j] - bg[j]) * alpha) for j in range(3))
    for i, (x, y, p) in enumerate(nodes):
        if p < 0:
            continue
        px, py, _ = nodes[p]
        lw = max(1, round(width[i] * k * 0.5))
        d.line([(px * sx, py * sy), (x * sx, y * sy)], fill=col(colour[i]), width=lw)
        r = lw / 2
        d.ellipse([x * sx - r, y * sy - r, x * sx + r, y * sy + r], fill=col(colour[i]))
    rr = 6 * k
    for i, (x, y, _) in enumerate(nodes):
        if ring[i]:
            X, Y = x * sx, y * sy
            d.ellipse([X - rr, Y - rr, X + rr, Y + rr], outline=col(colour[i]), width=max(1, round(1.6 * k)), fill=bg)
    img.resize((w, h), Image.LANCZOS).save(path)


def write_kotlin(path, nodes, width, colour, ring):
    """One string constant, five chars per node (a large array literal would exceed the JVM's method size)."""
    chars = []
    for i, (x, y, p) in enumerate(nodes):
        values = (round(x), round(y), p + 1, round(width[i] * 10), colour[i] | (4 if ring[i] else 0))
        for v in values:
            assert 0 <= v < 0xD800, v
            chars.append("\\u%04x" % v)
    lines = ['        "' + "".join(chars[i:i + 20]) + '"' for i in range(0, len(chars), 20)]
    with open(path, "w") as f:
        f.write(f"""/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

// Generated by art/backdrop_tree.py: do not edit by hand.

package org.epicormick.browser

/**
 * The backdrop tree's nodes in a {W} x {H} box. Five chars per node: x, y, parent + 1 (0 for the root),
 * width x 10, flags (colour 0..3, 4 = ring).
 */
internal object BackdropTreeData {{
    const val WIDTH = {W}f
    const val HEIGHT = {H}f
    val count: Int get() = NODES.length / 5

    fun x(i: Int) = NODES[i * 5].code
    fun y(i: Int) = NODES[i * 5 + 1].code
    fun parent(i: Int) = NODES[i * 5 + 2].code - 1
    fun width(i: Int) = NODES[i * 5 + 3].code
    fun flags(i: Int) = NODES[i * 5 + 4].code

    private const val NODES =
{chr(10).join(l + (" +" if n < len(lines) - 1 else "") for n, l in enumerate(lines))}
}}
""")


if __name__ == "__main__":
    out = sys.argv[1]
    nodes, shoot_from = grow()
    width, colour, ring = describe(nodes, shoot_from)
    print(len(nodes), "nodes")
    render(os.path.join(out, "full.png"), nodes, width, colour, ring, 800, 1120, (40, 40, 40), 1.0)
    render(os.path.join(out, "tablet.png"), nodes, width, colour, ring, 800, 1250, (0, 0, 0), 0.22)
    here = os.path.dirname(os.path.abspath(__file__))
    write_kotlin(os.path.join(here, "..", "app/src/main/kotlin/org/epicormick/browser/BackdropTreeData.kt"),
                 nodes, width, colour, ring)
