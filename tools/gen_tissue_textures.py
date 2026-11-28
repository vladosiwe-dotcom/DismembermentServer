"""Programmatic cut-cap and wound textures, one set per tissue type (see docs/TEXTURES.md).

These are generated placeholders drawn by this script, not hand-made art. Each file can be replaced by a resource pack
at the same path; the spec for an artist is in docs/TEXTURES.md.

usage: python3 tools/gen_tissue_textures.py src/main/resources
"""
import math
import os
import sys

import numpy as np
from PIL import Image

root = sys.argv[1]
out = os.path.join(root, 'assets/realisticdismemberment/textures/entity/tissue')
os.makedirs(out, exist_ok=True)


def clamp(v):
    return max(0, min(255, int(v)))


# ---------------------------------------------------------------- cut caps (16x16)
# A cut limb seen end-on: outer layer (skin/fat or bone cortex), body (muscle, rot, spongy bone), a central bone with
# marrow where the tissue has one. Colours are (r, g, b) bases; noise is per pixel, deterministic per seed.
CAPS = {
    # living creatures: pink-red muscle, yellowish fat ring, white bone, red marrow
    'red': dict(outer=(214, 170, 120), body=(160, 32, 34), body2=(120, 18, 24), bone=(232, 224, 205), marrow=(150, 40, 36),
                bone_r=0.26, marrow_r=0.11, outer_w=0.13, seed=11),
    # zombies and husks: grey-green rotting muscle, purple-brown streaks, yellowed bone
    'rotten': dict(outer=(98, 112, 72), body=(96, 58, 52), body2=(64, 74, 46), bone=(206, 196, 150), marrow=(84, 52, 40),
                   bone_r=0.26, marrow_r=0.10, outer_w=0.13, seed=12),
    # drowned: pale, waterlogged blue-grey flesh
    'murky': dict(outer=(74, 120, 116), body=(118, 112, 104), body2=(80, 104, 104), bone=(200, 204, 190), marrow=(92, 84, 72),
                  bone_r=0.26, marrow_r=0.10, outer_w=0.13, seed=13),
    # skeletons: the whole cross-section is bone: dense cortex ring, porous spongy inside, dark marrow canal
    'bone': dict(outer=(236, 232, 216), body=(204, 196, 172), body2=(168, 158, 132), bone=None, marrow=(110, 92, 74),
                 bone_r=0.0, marrow_r=0.16, outer_w=0.22, porous=True, seed=14),
    # wither skeletons: charred bone
    'ash': dict(outer=(58, 58, 60), body=(40, 40, 42), body2=(26, 26, 28), bone=None, marrow=(16, 14, 14),
                bone_r=0.0, marrow_r=0.16, outer_w=0.22, porous=True, seed=15),
    # iron golems (planned): solid iron with a darker core and bright cut edge
    'metal': dict(outer=(212, 212, 218), body=(150, 150, 158), body2=(118, 118, 126), bone=None, marrow=(90, 90, 98),
                  bone_r=0.0, marrow_r=0.0, outer_w=0.10, seed=16),
    # snow golems (planned): packed snow
    'snow': dict(outer=(250, 252, 255), body=(228, 236, 244), body2=(206, 218, 232), bone=None, marrow=(206, 218, 232),
                 bone_r=0.0, marrow_r=0.0, outer_w=0.10, seed=17),
}


def cap(name, spec):
    rng = np.random.default_rng(spec['seed'])
    img = Image.new('RGBA', (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            # a square limb: distance to the edge decides the outer layer, distance to the centre the bone
            edge = min(x, y, 15 - x, 15 - y) / 7.5
            d = math.hypot(x - 7.5, y - 7.5) / 7.5
            n = rng.random()
            if edge < spec['outer_w']:
                base = spec['outer']
                shade = 0.85 + 0.25 * n
            elif spec['bone'] is not None and d < spec['marrow_r']:
                base = spec['marrow']
                shade = 0.9 + 0.2 * n
            elif spec['bone'] is not None and d < spec['bone_r']:
                base = spec['bone']
                shade = 0.92 + 0.12 * n
            elif spec.get('porous') and d < spec['marrow_r']:
                base = spec['marrow']
                shade = 0.85 + 0.3 * n
            else:
                # muscle fibres / spongy bone: two tones mixed by noise, darker towards the middle
                mix = n if not spec.get('porous') else (1.0 if n > 0.7 else 0.0)
                base = tuple(a * (1 - mix) + b * mix for a, b in zip(spec['body'], spec['body2']))
                shade = 1.05 - 0.2 * (1 - d)
            px[x, y] = tuple(clamp(c * shade) for c in base) + (255,)
    img.save(os.path.join(out, f'cap_{name}.png'))


# ---------------------------------------------------------------- wound sheets (64x64, alpha = coverage)
# Painted over the creature's own texture on damaged parts, so they follow the vanilla 64x64 UV layout loosely: they
# are scattered marks, not aligned to faces.
WOUNDS = {
    'red': dict(colour=(140, 8, 10), dark=40, blobs=70, drips=0.4, kind='blood', seed=21),
    'rotten': dict(colour=(70, 52, 30), dark=30, blobs=70, drips=0.3, kind='blood', seed=22),
    'murky': dict(colour=(60, 66, 50), dark=25, blobs=60, drips=0.5, kind='blood', seed=23),
    'bone': dict(colour=(60, 54, 46), dark=20, blobs=40, drips=0.0, kind='crack', seed=24),
    'ash': dict(colour=(10, 10, 10), dark=10, blobs=40, drips=0.0, kind='crack', seed=25),
    'metal': dict(colour=(80, 80, 88), dark=20, blobs=50, drips=0.0, kind='dent', seed=26),
    'snow': dict(colour=(170, 190, 210), dark=20, blobs=40, drips=0.0, kind='dent', seed=27),
}


def wounds(name, spec):
    rng = np.random.default_rng(spec['seed'])
    w = h = 64
    a = np.zeros((h, w))
    yy, xx = np.mgrid[0:h, 0:w]
    for _ in range(spec['blobs']):
        cx, cy = rng.random() * w, rng.random() * h
        if spec['kind'] == 'crack':
            # a jagged hairline crack: a short random walk
            x, y = cx, cy
            for _ in range(int(4 + rng.random() * 6)):
                a[int(y) % h, int(x) % w] = 1.0
                x += rng.choice([-1, 0, 1])
                y += rng.choice([-1, 0, 1, 1])
            continue
        rad = 0.6 + rng.random() * (2.4 if spec['kind'] == 'blood' else 1.6)
        a = np.maximum(a, np.clip(1.2 - np.hypot(xx - cx, yy - cy) / rad, 0, 1))
        if rng.random() < spec['drips']:
            for k in range(int(2 + rng.random() * 5)):
                y = int(cy + k) % h
                a[y, int(cx) % w] = max(a[y, int(cx) % w], 0.9 - k * 0.12)
    img = Image.new('RGBA', (w, h))
    px = img.load()
    for y in range(h):
        for x in range(w):
            v = a[y, x]
            if v <= 0.05:
                px[x, y] = (0, 0, 0, 0)
            else:
                dark = rng.random() * spec['dark']
                r, g, b = spec['colour']
                alpha = 90 + v * 165 if spec['kind'] != 'dent' else 60 + v * 120
                px[x, y] = (clamp(r - dark), clamp(g - dark * 0.5), clamp(b - dark * 0.5), clamp(alpha))
    img.save(os.path.join(out, f'wounds_{name}.png'))


for name, spec in CAPS.items():
    cap(name, spec)
for name, spec in WOUNDS.items():
    wounds(name, spec)
print('wrote', sorted(os.listdir(out)))
