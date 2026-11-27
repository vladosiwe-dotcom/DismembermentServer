import sys, os, random, math
from PIL import Image, ImageFilter, ImageDraw
import numpy as np
root = sys.argv[1]
tex = os.path.join(root, 'assets/realisticdismemberment/textures')
os.makedirs(tex + '/entity', exist_ok=True)
os.makedirs(tex + '/particle', exist_ok=True)
rng = np.random.default_rng(1337)
random.seed(1337)

# flesh cap: raw muscle with a bone dot in the middle and darker clotted rim (16x16)
def flesh():
    img = Image.new('RGBA', (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5) / 7.5
            n = rng.random()
            r = 150 + int(60 * n) - int(70 * d)
            g = 20 + int(25 * n) - int(10 * d)
            b = 25 + int(20 * n) - int(10 * d)
            if d < 0.28:  # bone
                r, g, b = 225 - int(20 * n), 215 - int(20 * n), 195 - int(20 * n)
            elif d < 0.4:  # marrow ring
                r, g, b = 180, 60, 50
            px[x, y] = (max(0, min(255, r)), max(0, min(255, g)), max(0, min(255, b)), 255)
    img.save(tex + '/entity/flesh.png')

# wound overlay: blood splatter blobs over a full 64x64 UV sheet (alpha = coverage)
def wounds():
    w = h = 64
    a = np.zeros((h, w))
    for _ in range(70):
        cx, cy = rng.random() * w, rng.random() * h
        rad = 0.6 + rng.random() * 2.4
        yy, xx = np.mgrid[0:h, 0:w]
        a = np.maximum(a, np.clip(1.2 - np.hypot(xx - cx, yy - cy) / rad, 0, 1))
        # drips
        if rng.random() < 0.4:
            length = int(2 + rng.random() * 5)
            for k in range(length):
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
                dark = rng.random() * 40
                px[x, y] = (int(140 - dark), int(8 + dark * 0.1), int(10), int(min(255, 90 + v * 165)))
    img.save(tex + '/entity/wounds.png')

def blob(size, seed, irregular=0.35, soft=False):
    r = np.random.default_rng(seed)
    img = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    px = img.load()
    c = (size - 1) / 2
    k = r.integers(3, 7)
    phases = r.random(k) * 6.28
    amps = r.random(k) * irregular
    for y in range(size):
        for x in range(size):
            ang = math.atan2(y - c, x - c)
            rad = c * (0.75 + sum(amps[i] * math.sin((i + 2) * ang + phases[i]) for i in range(k)) * 0.5)
            d = math.hypot(x - c, y - c)
            if d <= rad:
                shade = int(255 - 60 * (d / max(rad, 0.01)) - r.random() * 30)
                alpha = 255 if not soft else int(255 * max(0, 1 - d / max(rad, 0.01)) ** 0.7)
                px[x, y] = (shade, shade, shade, alpha)
    return img

def particles():
    # greyscale sprites, tinted by the particle colour at runtime
    for i in range(3):
        blob(4 + i * 2, 10 + i, 0.15).resize((8, 8), Image.NEAREST).save(tex + f'/particle/blood_drop_{i}.png')
    for i in range(4):
        blob(16, 20 + i, 0.4, soft=True).save(tex + f'/particle/blood_mist_{i}.png')
    for i in range(4):
        img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
        main = blob(10 + (i % 2) * 2, 30 + i, 0.5)
        img.alpha_composite(main, (3 - (i % 2), 3 - (i % 2)))
        r = np.random.default_rng(40 + i)
        for _ in range(4):  # satellite droplets
            d = blob(3, int(r.integers(0, 1000)), 0.1)
            img.alpha_composite(d, (int(r.integers(0, 13)), int(r.integers(0, 13))))
        img.save(tex + f'/particle/blood_stain_{i}.png')
    for i in range(3):
        img = Image.new('RGBA', (8, 8), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        r = np.random.default_rng(60 + i)
        pts = [(int(r.integers(1, 7)), int(r.integers(1, 7))) for _ in range(4)]
        d.polygon(pts, fill=(235, 235, 225, 255))
        img.save(tex + f'/particle/bone_chip_{i}.png')

flesh(); wounds(); particles()
print('textures ok')
