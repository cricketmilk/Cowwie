"""Cuts the hand-drawn UI pieces out of their black backgrounds and sizes them for the app.

  oval   the gold ring          -> the outlined button
  slab   the gold bar           -> the main button
  brush  the gold brush stroke  -> the big call-to-action button
  card   the inked navy panel   -> every card

The buttons are stretched only through their middles and the card only between its corners
(ui/Ink.kt does the slicing), so the drawn ends and corners keep their shape at any size.
usage: make_ui_assets.py <branding/ui> <app/src/main/res> <dir for previews>"""
import sys
from PIL import Image, ImageFilter
import numpy as np

src, res, preview = sys.argv[1], sys.argv[2], sys.argv[3]
INK = (20, 21, 42, 255)

def glow(a):
    """Drawn on black: how bright a pixel is says how much of it is paint. Black becomes clear,
    and the paint's own colour is recovered by dividing the black back out."""
    mx = a.max(2) / 255.0
    alpha = np.clip((mx - 0.05) * 1.25, 0, 1)
    rgb = np.clip(a / np.maximum(mx, 0.08)[..., None], 0, 255)
    # Keep paint as dark as it was drawn (the reds and browns), rather than brightening it all to full.
    keep = np.clip(mx * 1.6, 0.35, 1)[..., None]
    return np.dstack([rgb * keep + a * (1 - keep), alpha * 255]).astype('uint8')

def panel(a):
    """The card is dark paint on black, so brightness cannot find it. Instead: black that can be
    reached from the edge of the picture is background; everything walled in by the frame stays."""
    H, W = a.shape[:2]
    dark = a.max(2) < 20
    reach = np.zeros((H, W), bool)
    stack = [(y, x) for y in (0, H - 1) for x in range(W)] + [(y, x) for x in (0, W - 1) for y in range(H)]
    for y, x in stack: reach[y, x] = dark[y, x]
    stack = [p for p in stack if reach[p]]
    while stack:
        y, x = stack.pop()
        for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            ny, nx = y + dy, x + dx
            if 0 <= ny < H and 0 <= nx < W and dark[ny, nx] and not reach[ny, nx]:
                reach[ny, nx] = True; stack.append((ny, nx))
    alpha = Image.fromarray(((~reach) * 255).astype('uint8')).filter(ImageFilter.GaussianBlur(0.8))
    return np.dstack([a, np.array(alpha)]).astype('uint8')

PIECES = {
    # name: (crop box in the source, how it is cut out, height it is saved at)
    'oval':  ((180, 742, 1335, 1245), glow, 220),
    'slab':  ((138, 676, 1354, 1304), glow, 220),
    'brush': ((150, 800, 1360, 1150), glow, 220),
    'card':  ((132, 584, 1358, 1366), panel, 470),   # the bottom stops at the frame: the drips below it would be cut off mid-run
}
sheet = Image.new('RGBA', (900, 1180), INK)
y = 20
for name, (box, cut, height) in PIECES.items():
    a = np.array(Image.open(f'{src}/{name}-source.jpg').convert('RGB').crop(box)).astype(float)
    img = Image.fromarray(cut(a), 'RGBA')
    img = img.resize((round(img.width * height / img.height), height), Image.LANCZOS)
    img.save(f'{res}/drawable-nodpi/ui_{name}.webp', lossless=True, method=6)
    print(name, img.size)
    sheet.alpha_composite(img, (20, y)); y += height + 20
sheet.save(preview + '/pieces.png')
