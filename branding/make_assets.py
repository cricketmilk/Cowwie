"""Turns the finished logo (transparent background) into the app's images.
usage: make_assets.py <shachiku-logo.png> <app/src/main/res> <dir for previews>"""
import sys
from PIL import Image, ImageDraw
logo, res, preview = Image.open(sys.argv[1]).convert('RGBA'), sys.argv[2], sys.argv[3]
INK = (20, 21, 42, 255)

# The whole mark, square: horn tips to the foot of the kanji, with a little air.
mark = logo.crop((130, 262, 1790, 1922))

# In-app: the mark itself, straight onto the ink.
mark.resize((640, 640), Image.LANCZOS).save(res + '/drawable-nodpi/shachiku_logo.webp', quality=92, method=6)
# The same image stands in front of the portal on the paste page (wordpress/goat-drop/logo.webp is a copy of it).

# Launcher (adaptive icon): the foreground is 108dp, of which the middle 66dp is always visible.
fg = Image.new('RGBA', (432, 432), (0, 0, 0, 0))
inner = mark.resize((296, 296), Image.LANCZOS)
fg.alpha_composite(inner, ((432 - 296) // 2, (432 - 296) // 2))
fg.save(res + '/mipmap-xxxhdpi/ic_launcher_foreground.png', optimize=True)

# What the launcher will show, for looking at: round and squircle masks.
sheet = Image.new('RGBA', (440, 220), (70, 72, 90, 255))
for i, radius in enumerate((96, 44)):
    full = Image.new('RGBA', (432, 432), INK); full.alpha_composite(fg)
    vis = full.crop((72, 72, 360, 360)).resize((192, 192), Image.LANCZOS)
    m = Image.new('L', (192, 192), 0); ImageDraw.Draw(m).rounded_rectangle([0, 0, 191, 191], radius=radius, fill=255)
    vis.putalpha(m); sheet.alpha_composite(vis, (14 + i * 220, 14))
sheet.save(preview + '/icons.png')
print('ok')
