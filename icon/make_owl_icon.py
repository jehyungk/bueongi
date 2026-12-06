"""Owl app icon: the app's own light - glass beads drawn with the lens model of
ParticleOrb on the dark page - forming the same eagle-owl the light forms (ShapeWords.OWL, read from the source, so the
icon and the light stay one shape).

Looks: long pointed ear tufts spreading outward in a V; large round forward eyes, iris fiery orange, round black
pupil, dark ring round the eye; short dark hooked beak; white throat band under the beak. The whole upright bird, not
the head alone: a first draft of the head alone read as a cat's head (pointed corners on a round head), and the icon
must read as an owl.
Icon rules (Android adaptive icons): 108 dp layers, logo 48-66 dp inside the 66 dp safe zone, outer 18 dp kept for
masks and motion, clean edges and no shadow in the layers, one monochrome layer for themed icons.
Lens model (ParticleOrb.setLook, dark page): a bead is 1.25 dp far .. 2.7 dp near; away from focus (0.85) its disc grows
6.5 dp per unit depth and its light spreads (energy = (size/disc)^2 * (0.55 + 0.45 t), gamma 2.2); sharp beads get a
nearly white middle; a few hot beads get two soft halos; light adds up by SCREEN. Colours: values-night orb_amber
#F2C27A, orb_lapis #6F8CF0; the iris adds fiery orange.

Usage: python3 make_owl_icon.py <preview_dir> [--res <app/src/main/res>]
"""
import math, os, re, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, '..', 'app', 'src', 'main', 'java', 'local', 'underline', 'phoneai', 'ShapeWords.kt')
AMBER = np.array([0xF2, 0xC2, 0x7A]) / 255
LAPIS = np.array([0x6F, 0x8C, 0xF0]) / 255
ORANGE = np.array([0xFF, 0x6E, 0x14]) / 255
WHITE = np.ones(3)
def mix(a, b, t): return a + (b - a) * t
HOT = mix(AMBER, WHITE, 0.55)
THROAT = mix(AMBER, WHITE, 0.7)
BG_EDGE = (0x1A, 0x16, 0x12)            # a shade under the app's dark page #1F1B16
BG_MID = (0x3A, 0x2E, 0x20)             # the page with about 12 % of primary #FCBA64 (the light's haze)
FOCUS = 0.85
K = 0.42                                 # bead size scale for a 108 dp icon
STYLE = os.environ.get('OWL_STYLE', 'light')
SC = 0.565                               # dp per owl unit: tuft tips 31.7 dp from the centre, inside the 33 dp safe radius
EYES = [(39.0, 35.0), (61.0, 35.0)]      # owl units, as in OWL
RIM, IRIS, PUPIL = 9.6, 8.5, 3.9         # icon eyes a little larger than the light's (8.5 / 3.6): eyes carry an owl at 48 px
BEAK = [(46.8, 45.6), (53.2, 45.6), (50.0, 52.6)]

def owl_subpaths():
    """Polygons (owl units) of each subpath of ShapeWords.OWL (M, L, C, Z only)."""
    d = re.search(r'const val OWL = "([^"]+)"', open(SRC, encoding='utf-8').read()).group(1)
    toks = re.findall(r'[MLCZ]|-?\d+(?:\.\d+)?', d)
    subs, cur, i, p = [], None, 0, None
    while i < len(toks):
        t = toks[i]; i += 1
        if t == 'M':
            p = (float(toks[i]), float(toks[i + 1])); i += 2; cur = [p]; subs.append(cur)
        elif t == 'L':
            p = (float(toks[i]), float(toks[i + 1])); i += 2; cur.append(p)
        elif t == 'C':
            c1 = (float(toks[i]), float(toks[i + 1])); c2 = (float(toks[i + 2]), float(toks[i + 3])); e = (float(toks[i + 4]), float(toks[i + 5])); i += 6
            for s in np.linspace(0, 1, 20)[1:]:
                cur.append(tuple((1 - s) ** 3 * np.array(p) + 3 * (1 - s) ** 2 * s * np.array(c1) + 3 * (1 - s) * s ** 2 * np.array(c2) + s ** 3 * np.array(e)))
            p = e
        elif t == 'Z':
            pass
    return [np.array(s) for s in subs], d

SUBS, OWL_D = owl_subpaths()
ALL = np.vstack(SUBS)
CX, CY = (ALL[:, 0].min() + ALL[:, 0].max()) / 2, (ALL[:, 1].min() + ALL[:, 1].max()) / 2
def dp(p): return (54 + (p[0] - CX) * SC, 54 + (p[1] - CY) * SC)

PPD = 10   # mask pixels per dp
def poly_mask(polys):
    im = Image.new('L', (108 * PPD, 108 * PPD), 0); dr = ImageDraw.Draw(im)
    for poly in polys: dr.polygon([tuple(np.array(dp(q)) * PPD) for q in poly], fill=255)
    return np.array(im) > 127
def circle_mask(r):
    im = Image.new('L', (108 * PPD, 108 * PPD), 0); dr = ImageDraw.Draw(im)
    for x, y in EYES:
        cx, cy = dp((x, y)); rr = r * SC
        dr.ellipse(((cx - rr) * PPD, (cy - rr) * PPD, (cx + rr) * PPD, (cy + rr) * PPD), fill=255)
    return np.array(im) > 127

BODY = poly_mask([SUBS[0]]) ^ poly_mask([SUBS[1]]) ^ poly_mask([SUBS[2]])      # wings are dark lines (even-odd)
EYE = circle_mask(RIM)
BEAKM = poly_mask([BEAK])
SOLID = BODY & ~EYE & ~BEAKM
def throat_mask():
    im = Image.new('L', (108 * PPD, 108 * PPD), 0); dr = ImageDraw.Draw(im)
    cx, cy = dp((50, 56.8)); rx, ry = 7.5 * SC, 2.4 * SC
    dr.ellipse(((cx - rx) * PPD, (cy - ry) * PPD, (cx + rx) * PPD, (cy + ry) * PPD), fill=255)
    return np.array(im) > 127
THROATM = throat_mask() & SOLID   # kept for reference: a white throat patch read as a moustache at icon size (dropped)

def at(m, pts):
    ij = np.clip((pts * PPD).astype(int), 0, 108 * PPD - 1)
    return m[ij[:, 1], ij[:, 0]]

def edge_points(m, step, rng):
    """Points about `step` dp apart on the boundary of mask m (blue-noise thinning of the edge pixels)."""
    im = Image.fromarray(m.astype(np.uint8) * 255)
    inner = np.array(im.filter(ImageFilter.MinFilter(3))) > 127
    ys, xs = np.nonzero(m & ~inner)
    pts = np.c_[xs + 0.5, ys + 0.5] / PPD
    pts = pts[rng.permutation(len(pts))]
    cell = step / math.sqrt(2); grid = {}
    keep = []
    for x, y in pts:
        gx, gy = int(x / cell), int(y / cell)
        ok = True
        for ix in range(gx - 2, gx + 3):
            for iy in range(gy - 2, gy + 3):
                q = grid.get((ix, iy))
                if q is not None and (q[0] - x) ** 2 + (q[1] - y) ** 2 < step * step: ok = False; break
            if not ok: break
        if ok: grid[(gx, gy)] = (x, y); keep.append((x, y))
    return np.array(keep)

def jitter_grid(g, rng, x0=15, x1=93, y0=15, y1=93):
    xs, ys = np.meshgrid(np.arange(x0, x1, g), np.arange(y0, y1, g))
    return np.c_[xs.ravel(), ys.ravel()] + rng.uniform(-0.45 * g, 0.45 * g, (xs.size, 2))

def beads(rng):
    """(x dp, y dp, depth, colour, kind): kind 0 plain, 2 hot (halos), 3 catchlight."""
    out = []
    def add(pts, t, col, hot=0.0, tj=0.0, lapis=0.0):
        for x, y in pts:
            k = 2 if rng.random() < hot else 0
            c = col
            if k == 2 and col is AMBER: c = HOT
            elif k == 0 and rng.random() < lapis: c = LAPIS
            out.append((x, y, t + rng.uniform(-tj, tj), c, k))
    # body: the edge in focus (outline, wing lines, eye sockets, beak) and a glowing inside at mixed depths
    add(edge_points(SOLID, 0.5, rng), FOCUS, AMBER, hot=0.07, tj=0.02, lapis=0.06)
    if STYLE == 'light':                                       # a second, inner row: an edge that holds at 48 px
        inner2 = np.array(Image.fromarray(SOLID.astype(np.uint8) * 255).filter(ImageFilter.MinFilter(9))) > 127
        add(edge_points(inner2, 0.55, rng), 0.8, AMBER, hot=0.04, tj=0.02, lapis=0.06)
    fill = jitter_grid(1.75 if STYLE == 'light' else 0.95, rng)
    inner = np.array(Image.fromarray(SOLID.astype(np.uint8) * 255).filter(ImageFilter.MinFilter(5))) > 127
    f = fill[at(inner, fill)]
    depth = rng.uniform(0.42, 0.84, len(f))                    # mostly behind the focus: soft discs, a few sharp ones
    for (x, y), t in zip(f, depth): add([(x, y)], t, AMBER, hot=0.02, lapis=0.07)
    # eyes: fiery orange irises with crisp edges, empty round pupils, one catchlight each
    for ex, ey in EYES:
        cx, cy = dp((ex, ey))
        for r, step in ((IRIS * SC - 0.12, 0.34), (PUPIL * SC + 0.22, 0.3)):
            a = np.arange(0, 2 * math.pi, step / r)
            add(np.c_[cx + r * np.cos(a), cy + r * np.sin(a)], FOCUS, ORANGE)
        g = jitter_grid(0.62, rng, cx - 6, cx + 6, cy - 6, cy + 6)
        rr = np.hypot(g[:, 0] - cx, g[:, 1] - cy)
        add(g[(rr > PUPIL * SC + 0.5) & (rr < IRIS * SC - 0.35)], 0.82, ORANGE, tj=0.03)
        out.append((cx - 0.75, cy - 0.85, FOCUS, WHITE, 3))
    return out

def disc(acc, cx, cy, r, col, a):
    if a <= 0 or r <= 0: return
    h, w, _ = acc.shape
    x0, x1 = int(max(0, cx - r - 2)), int(min(w, cx + r + 3)); y0, y1 = int(max(0, cy - r - 2)), int(min(h, cy + r + 3))
    if x0 >= x1 or y0 >= y1: return
    yy, xx = np.mgrid[y0:y1, x0:x1]
    cov = np.clip(r - np.hypot(xx + 0.5 - cx, yy + 0.5 - cy) + 0.5, 0, 1)
    src = col[None, None, :] * (a * cov)[:, :, None]
    acc[y0:y1, x0:x1] = 1 - (1 - acc[y0:y1, x0:x1]) * (1 - src)

def render(px, seed=7):
    """The light alone on black, px x px for the 108 dp layer (float RGB, SCREEN-added)."""
    s = px / 108.0
    acc = np.zeros((px, px, 3))
    bs = beads(np.random.default_rng(seed))
    eyes_last = sorted([b for b in bs if b[3] is ORANGE or b[4] == 3], key=lambda b: b[2])
    body = sorted([b for b in bs if not (b[3] is ORANGE or b[4] == 3)], key=lambda b: b[2])
    def draw(b):
        x, y, t, col, kind = b
        t = min(max(t, 0.0), 1.0)
        size = (1.25 + 1.45 * t) * K
        defocus = abs(t - FOCUS)
        d = size + 6.5 * defocus * K
        energy = (size / d) ** 2 * (0.55 + 0.45 * t)
        src = {2: 2.2, 3: 2.6}.get(kind, 0.9 if col is LAPIS else 1.0)
        v = min(max((src * energy) ** (1 / 2.2), 0.1), 1.0)
        bloom = min(max(1 - defocus / 0.3, 0), 1)
        R = d * s / 2
        if kind == 2:
            disc(acc, x * s, y * s, R * 4.4, AMBER, 0.06 * bloom)
            disc(acc, x * s, y * s, R * 2.6, AMBER, 0.16 * bloom)
        disc(acc, x * s, y * s, R, col, v)
        white = 0.18 if col is ORANGE else 0.75                  # keep the iris orange: a much softer white middle
        disc(acc, x * s, y * s, R * 0.42, mix(col, WHITE, white), v * 0.9 * bloom)
    for b in body: draw(b)
    glow = np.array(Image.fromarray((acc * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(2.0 * s))) / 255
    acc = 1 - (1 - acc) * (1 - 0.25 * glow)
    yy, xx = np.mgrid[0:px, 0:px] + 0.5
    for ex, ey in EYES:                                        # the eye socket stays dark under the glow
        cx, cy = dp((ex, ey)); r = np.hypot(xx - cx * s, yy - cy * s) / (RIM * SC * s)
        acc *= np.where(r < 1.0, 0.25, 1.0)[:, :, None]
    for b in eyes_last:
        if b[4] != 3: draw(b)
    for ex, ey in EYES:                                        # round black pupils
        cx, cy = dp((ex, ey)); r = np.hypot(xx - cx * s, yy - cy * s) / (PUPIL * SC * s)
        acc *= np.clip((r - 0.9) / 0.15, 0.06, 1.0)[:, :, None]
    for b in eyes_last:
        if b[4] == 3: draw(b)                                 # the catchlight over the pupil
    return acc

def background(px):
    yy, xx = np.mgrid[0:px, 0:px] + 0.5
    r = np.hypot(xx - px / 2, yy - px / 2) / (px / 2)
    t = np.clip(r, 0, 1)[:, :, None]
    return (np.array(BG_MID) * (1 - t) + np.array(BG_EDGE) * t) / 255

def to_rgba(acc):
    a = acc.max(axis=2)
    rgb = np.where(a[:, :, None] > 0, acc / np.maximum(a[:, :, None], 1e-6), 0)
    return Image.fromarray((np.dstack([rgb, a]).clip(0, 1) * 255).round().astype(np.uint8), 'RGBA')

def compose(acc, px):
    out = 1 - (1 - background(px)) * (1 - acc)
    return Image.fromarray((out.clip(0, 1) * 255).round().astype(np.uint8), 'RGB')

def squircle(n):
    yy, xx = np.mgrid[0:n, 0:n] + 0.5
    u, v = np.abs(xx / n * 2 - 1), np.abs(yy / n * 2 - 1)
    return Image.fromarray(((u ** 4 + v ** 4) <= 1).astype(np.uint8) * 255, 'L')

def shaped(full, size, shape):
    """The visible 72 dp of a 108 dp icon in a circle or squircle, `size` px wide."""
    w = full.width
    crop = full.crop((round(w * 18 / 108), round(w * 18 / 108), round(w * 90 / 108), round(w * 90 / 108)))
    big = crop.resize((size * 4, size * 4), Image.LANCZOS)
    m = Image.new('L', big.size, 0)
    if shape == 'circle': ImageDraw.Draw(m).ellipse((0, 0, big.width - 1, big.height - 1), fill=255)
    else: m = squircle(big.width)
    big.putalpha(m)
    return big.resize((size, size), Image.LANCZOS)

def monochrome_path():
    """ShapeWords.OWL moved into the 108 dp box, with the icon's eyes and beak: one colour, even-odd."""
    def f(v): return f"{v:.2f}".rstrip('0').rstrip('.')
    out = []
    toks = re.findall(r'[MLCZ]|-?\d+(?:\.\d+)?', OWL_D)
    i = 0; sub = 0
    while i < len(toks):
        t = toks[i]; i += 1
        if t == 'M':
            sub += 1
            if sub > 3: break                                 # body and two wings; eyes and beak follow below
            x, y = dp((float(toks[i]), float(toks[i + 1]))); i += 2; out.append(f"M{f(x)},{f(y)}")
        elif t == 'L':
            x, y = dp((float(toks[i]), float(toks[i + 1]))); i += 2; out.append(f"L{f(x)},{f(y)}")
        elif t == 'C':
            pts = [dp((float(toks[i + 2 * k]), float(toks[i + 2 * k + 1]))) for k in range(3)]; i += 6
            out.append("C" + " ".join(f"{f(x)},{f(y)}" for x, y in pts))
        elif t == 'Z':
            out.append("Z")
    for ex, ey in EYES:
        cx, cy = dp((ex, ey))
        for r in (RIM * SC, PUPIL * SC):
            out.append(f"M{f(cx - r)},{f(cy)}a{f(r)},{f(r)} 0 1,0 {f(2 * r)},0a{f(r)},{f(r)} 0 1,0 {f(-2 * r)},0Z")
    b = [dp(p) for p in BEAK]
    out.append(f"M{f(b[0][0])},{f(b[0][1])}L{f(b[1][0])},{f(b[1][1])}L{f(b[2][0])},{f(b[2][1])}Z")
    return "".join(out)

if __name__ == '__main__':
    out = sys.argv[1]; os.makedirs(out, exist_ok=True)
    res = sys.argv[sys.argv.index('--res') + 1] if '--res' in sys.argv else None
    compose(render(2048), 2048).resize((1024, 1024), Image.LANCZOS).save(os.path.join(out, 'owl-icon-1024.png'))
    fg = render(864)
    full432 = compose(fg, 864).resize((432, 432), Image.LANCZOS)
    sheet = Image.new('RGB', (1500, 560), (246, 242, 236))
    x = 30
    for size in (192, 144, 96, 72, 48):
        for j, shape in enumerate(('circle', 'squircle')):
            ic = shaped(full432, size, shape)
            sheet.paste(ic, (x, 40 + j * 260 + (192 - size) // 2), ic)
        x += size + 60
    sheet.save(os.path.join(out, 'owl-icon-sizes.png'))
    shaped(full432, 48, 'circle').filter(ImageFilter.GaussianBlur(1.0)).resize((192, 192), Image.NEAREST).save(os.path.join(out, 'owl-icon-48-blurred.png'))
    with open(os.path.join(out, 'monochrome_path.txt'), 'w') as fh: fh.write(monochrome_path() + "\n")
    if res:
        layer = to_rgba(fg)
        for dens, px in (('mdpi', 108), ('hdpi', 162), ('xhdpi', 216), ('xxhdpi', 324), ('xxxhdpi', 432)):
            os.makedirs(os.path.join(res, f'mipmap-{dens}'), exist_ok=True)
            layer.resize((px, px), Image.LANCZOS).save(os.path.join(res, f'mipmap-{dens}', 'ic_launcher_foreground.png'), optimize=True)
    print('beads', len(beads(np.random.default_rng(7))))
