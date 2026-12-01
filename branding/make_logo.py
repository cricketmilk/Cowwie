"""Builds the SHACHIKU logo from the supplied artwork:
  1. the kanji is lifted so the top of the right-hand character just touches the ring, and moved
     right so it sits midway between the two earrings;
  2. the muddled gold shapes inside the dark circle are painted out and replaced with a few crisp stars;
  3. the paper is removed: the logo is saved with a transparent background, keeping the cream
     outline that is drawn around the goat (without it the dark head vanishes on a dark screen).
usage: make.py <source.jpg> <out_dir>"""
import sys, math
from PIL import Image, ImageDraw, ImageFilter
import numpy as np

src, out = sys.argv[1], sys.argv[2]
SHIFT = 120                     # how far the kanji moves up
RIGHT = 71                      # and to the right: its middle lands midway between the earrings
CX, CY, R = 1030, 973, 433      # the ring, fitted from its blue strokes

img = Image.open(src).convert('RGB')
a = np.array(img).astype(float)
H, W = a.shape[:2]
yy, xx = np.mgrid[0:H, 0:W]

def channels(arr):
    r, g, b = arr[..., 0], arr[..., 1], arr[..., 2]
    mx, mn = arr.max(2), arr.min(2)
    return r, g, b, np.where(mx > 0, (mx - mn) / np.maximum(mx, 1), 0), mx / 255

def dilate(mask, n):
    m = Image.fromarray((mask * 255).astype('uint8')).filter(ImageFilter.MaxFilter(2 * n + 1))
    return np.array(m) > 127

# ------------------------------------------------------------------ 1. the kanji
r, g, b, sat, val = channels(a)
paper = (val > 0.9) & (sat < 0.22)
zone = (yy > 1440) & (xx > 540) & (xx < 1460)
ink = zone & ~paper
# Connected pieces of ink; the kanji are the ones with red in them (stray stars and dots have none).
red = (r > 110) & (g < 75) & (b < 85)
lab = np.zeros((H, W), int); n = 0
ys, xs = np.nonzero(ink)
seen = np.zeros((H, W), bool)
kanji = np.zeros((H, W), bool)
for sy, sx in zip(ys, xs):
    if seen[sy, sx]: continue
    stack = [(sy, sx)]; seen[sy, sx] = True; comp = []
    while stack:
        y, x = stack.pop(); comp.append((y, x))
        for dy, dx in ((1,0),(-1,0),(0,1),(0,-1),(1,1),(1,-1),(-1,1),(-1,-1)):
            ny, nx = y + dy, x + dx
            if 0 <= ny < H and 0 <= nx < W and ink[ny, nx] and not seen[ny, nx]:
                seen[ny, nx] = True; stack.append((ny, nx))
    cy_, cx_ = zip(*comp)
    if red[cy_, cx_].sum() > 200:
        kanji[cy_, cx_] = True
soft = dilate(kanji, 3)         # a little margin, so the anti-aliased edge comes along
layer = a.copy()

# The paper the kanji leaves behind: each row takes the colour of the paper beside it.
base = a.copy()
hole = dilate(kanji, 6)
for y in np.nonzero(hole.any(1))[0]:
    row_paper = paper[y] & ~hole[y]
    fill = np.median(a[y][row_paper], axis=0) if row_paper.sum() > 50 else np.array([254., 241., 224.])
    base[y][hole[y]] = fill
base_img = Image.fromarray(base.astype('uint8'))
# Soften the patch edge so no outline of the old kanji is left.
blurred = np.array(base_img.filter(ImageFilter.GaussianBlur(4))).astype(float)
edge = dilate(hole, 5)
base[edge & ~dilate(kanji, 1) & (yy > 1440)] = blurred[edge & ~dilate(kanji, 1) & (yy > 1440)]

# Paste the kanji back, higher. It sits in front of the ring, as in the hand-made attempt.
alpha = Image.fromarray((soft * 255).astype('uint8')).filter(ImageFilter.GaussianBlur(0.8))
al = np.array(alpha).astype(float) / 255
al_up = np.zeros_like(al); al_up[:-SHIFT, RIGHT:] = al[SHIFT:, :-RIGHT]
lay_up = np.zeros_like(layer); lay_up[:-SHIFT, RIGHT:] = layer[SHIFT:, :-RIGHT]
a2 = base * (1 - al_up[..., None]) + lay_up * al_up[..., None]

# ------------------------------------------------------- 2. the stars in the circle
r, g, b, sat, val = channels(a2)
inside = np.hypot(xx - CX, yy - CY) < R - 14
goldish = (sat > 0.30) & (val > 0.42) & (r > g) & (g > b) & (r - b > 55) & (g > 0.55 * r)  # gold, never the red of the eyes
necklace = (xx > 880) & (xx < 1170) & (yy > 810) & (yy < 1010)
moved_kanji = al_up > 0.02
old = inside & goldish & ~necklace & ~moved_kanji
# Paint out: the gold itself and its blended fringe, but never the cream outline of the goat.
fringe = dilate(old, 4) & inside & ~necklace & ~moved_kanji & ~((val > 0.8) & (sat < 0.25))
navy = np.array([35., 33., 48.])
dark_bg = inside & (val < 0.3)
tex = a2 - np.array(Image.fromarray(a2.astype('uint8')).filter(ImageFilter.GaussianBlur(6))).astype(float)
a2[fringe] = navy + np.clip(tex[fringe], -4, 4) * 0.3
# Only pixels that are dark circle after cleaning may carry a new star (so the goat stays in front).
r, g, b, sat, val = channels(a2)
canvas_ok = inside & (val < 0.32) & ~necklace

def star(draw, x, y, size, k=4, inner=0.30):
    """A four-point sparkle: long thin points, slightly pinched."""
    pts = []
    for i in range(k * 2):
        ang = math.pi * i / k - math.pi / 2
        rad = size if i % 2 == 0 else size * inner
        pts.append((x + rad * math.cos(ang), y + rad * math.sin(ang)))
    draw.polygon(pts, fill=255)

SS = 4
big = Image.new('L', (W * SS, H * SS), 0)
d = ImageDraw.Draw(big)
# (x, y, size) in source pixels: a few in each patch of sky the goat leaves showing.
stars = [
    (1002, 612, 15), (1066, 598, 22), (1132, 614, 12), (958, 618, 7),            # between the horns
    (648, 880, 12), (668, 946, 20), (640, 1004, 8),                                # left, between horn and ear
    (1386, 852, 18), (1410, 912, 9), (1356, 906, 7),                               # right, between horn and ear
    (822, 1258, 14), (856, 1296, 24), (905, 1338, 11), (790, 1218, 7), (934, 1296, 6),   # lower left
    (1252, 1244, 24), (1320, 1186, 12), (1196, 1316, 11), (1290, 1300, 7), (1158, 1352, 6),  # lower right
]
for x, y, s in stars:
    star(d, x * SS, y * SS, s * SS)
dots = [(1034, 636, 3), (1098, 640, 2.5), (700, 900, 3), (1372, 962, 3), (880, 1238, 3), (1228, 1296, 3), (1340, 1240, 2.5), (760, 1262, 2.5)]
for x, y, s in dots:
    d.ellipse([(x - s) * SS, (y - s) * SS, (x + s) * SS, (y + s) * SS], fill=255)
m = np.array(big.resize((W, H), Image.LANCZOS)).astype(float) / 255
m *= canvas_ok
gold = np.array([214., 172., 92.])
a2 = a2 * (1 - m[..., None]) + gold * m[..., None]

final = Image.fromarray(np.clip(a2, 0, 255).astype('uint8'))
final.resize((700, 700), Image.LANCZOS).save(out + '/check_on_paper.png')

# ------------------------------------------------------------ 3. take the paper away
r, g, b, sat, val = channels(a2)
PAPER = np.array([254., 241., 224.])
paperish = (val > 0.86) & (sat < 0.26)
# Paper is whatever paper-coloured area can be reached from the edge of the picture.
# (The white inside the ears is walled in by their outline, so it stays.)
reach = np.zeros((H, W), bool)
stack = [(0, 0), (0, W - 1), (H - 1, 0), (H - 1, W - 1)]
for y, x in stack: reach[y, x] = True
while stack:
    y, x = stack.pop()
    for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        ny, nx = y + dy, x + dx
        if 0 <= ny < H and 0 <= nx < W and paperish[ny, nx] and not reach[ny, nx]:
            reach[ny, nx] = True; stack.append((ny, nx))
# The goat's own cream outline is the same colour as the paper and touches it, so colour cannot
# tell them apart; position can. Keep the cream that hugs the black ink of the goat and earrings
# (black, not the blue of the ring's brush strokes).
black_ink = (val < 0.30) & (b < r + 16)
goat_ink = np.zeros((H, W), bool)
seen2 = np.zeros((H, W), bool)
ys, xs = np.nonzero(black_ink)
for sy, sx in zip(ys, xs):
    if seen2[sy, sx]: continue
    stack = [(sy, sx)]; seen2[sy, sx] = True; comp = []
    while stack:
        y, x = stack.pop(); comp.append((y, x))
        for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            ny, nx = y + dy, x + dx
            if 0 <= ny < H and 0 <= nx < W and black_ink[ny, nx] and not seen2[ny, nx]:
                seen2[ny, nx] = True; stack.append((ny, nx))
    if len(comp) > 1500:                       # the goat and the earrings, not specks and stars
        cy_, cx_ = zip(*comp); goat_ink[cy_, cx_] = True
halo = dilate(goat_ink, 13) & reach
gone = reach & ~halo
# The paper showing through the gaps inside the kanji is walled in by their strokes; it goes too.
gone |= paperish & dilate(al_up > 0.5, 45) & ~dilate(goat_ink, 13) & (yy > 1250)
# Opacity: nothing where the paper was; elsewhere solid, with a soft edge worked out from how far
# each edge pixel's colour is from paper, and the paper's share taken back out of its colour.
alpha = np.where(gone, 0.0, 1.0)
band = dilate(gone, 3) & ~gone & ~halo
dist = np.sqrt(((a2 - PAPER) ** 2).sum(2))
alpha[band] = np.clip(dist[band] / 90.0, 0.0, 1.0)
rgb = a2.copy()
aa = np.maximum(alpha, 0.05)[..., None]
rgb[band] = np.clip((a2[band] - (1 - aa[band]) * PAPER) / aa[band], 0, 255)
# The outline kept round the goat: an even ghost white with a soft outer edge, not a ragged patch of paper.
edge_soft = np.array(Image.fromarray((halo * 255).astype('uint8')).filter(ImageFilter.GaussianBlur(1.6))).astype(float) / 255
alpha = np.where(halo, np.maximum(alpha * 0 + np.clip(edge_soft * 1.6 - 0.3, 0, 1), 0), alpha)
rgb[halo] = np.array([247., 240., 226.])
rgba = np.dstack([np.clip(rgb, 0, 255), alpha * 255]).astype('uint8')
cut = Image.fromarray(rgba, 'RGBA')
cut.save(out + '/shachiku-logo.png', optimize=True)

# For looking at: the cut-out on the app's ink, and on white.
for name, bg in (('ink', (20, 21, 42, 255)), ('white', (255, 255, 255, 255))):
    c = Image.new('RGBA', (W, H), bg); c.alpha_composite(cut)
    c.resize((700, 700), Image.LANCZOS).save(out + f'/check_on_{name}.png')
c = Image.new('RGBA', (W, H), (20, 21, 42, 255)); c.alpha_composite(cut)
c.crop((440, 1100, 1640, 1900)).resize((750, 500), Image.LANCZOS).save(out + '/check_kanji.png')
print('ok')
