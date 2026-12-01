"""Turns the finished logo into the app's images.
usage: make_assets.py <shachiku-logo-2000.png> <app/src/main/res>"""
import sys
from PIL import Image, ImageDraw, ImageFilter
logo, res = Image.open(sys.argv[1]).convert('RGB'), sys.argv[2]
PAPER = (254, 241, 224)

# The whole mark, square: horns to the foot of the kanji.
mark = logo.crop((130, 290, 1790, 1950))

def feathered(img, size, feather):
    """The mark with its paper faded out at the edges, so it sits on flat paper colour without a seam."""
    img = img.resize((size, size), Image.LANCZOS).convert('RGBA')
    mask = Image.new('L', (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle([feather, feather, size - feather, size - feather], radius=feather * 2, fill=255)
    img.putalpha(mask.filter(ImageFilter.GaussianBlur(feather / 2)))
    return img

# In-app: shown on a round paper badge.
badge = Image.new('RGBA', (640, 640), PAPER + (255,))
badge.alpha_composite(feathered(mark, 640, 26))
badge.convert('RGB').save(res + '/drawable-nodpi/shachiku_logo.webp', quality=92, method=6)

# Launcher (adaptive icon): the foreground is 108dp with the middle 66dp always visible.
fg = Image.new('RGBA', (432, 432), (0, 0, 0, 0))
inner = feathered(mark, 300, 14)
fg.alpha_composite(inner, ((432 - 300) // 2, (432 - 300) // 2))
fg.save(res + '/mipmap-xxxhdpi/ic_launcher_foreground.png', optimize=True)

# What the launcher will show, for looking at: round and squircle masks at 192px.
for name, radius in (('round', 96), ('squircle', 44)):
    full = Image.new('RGBA', (432, 432), PAPER + (255,)); full.alpha_composite(fg)
    vis = full.crop((72, 72, 360, 360)).resize((192, 192), Image.LANCZOS)
    m = Image.new('L', (192, 192), 0); ImageDraw.Draw(m).rounded_rectangle([0, 0, 191, 191], radius=radius, fill=255)
    vis.putalpha(m); vis.save(sys.argv[3] + f'/icon-{name}.png')
print('ok')
