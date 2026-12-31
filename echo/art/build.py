#!/usr/bin/env python3
"""Builds echo-room/room.php from art/page.src.html, with the pictures and the lettering written
into it so the room stays one file that needs nothing else. Run after changing the page or the art:

    python3 art/build.py            # rebuild the page
    python3 art/build.py --cut      # first re-cut the pictures from the source images (needs Pillow)

The source images are four-frame animations (the lines wobble). Every picture cut from them
keeps its four frames, so the wobble is in the page too, slowed to the page's pace.
"""
import base64, pathlib, sys

here = pathlib.Path(__file__).resolve().parent

# centre x, centre y, size: where each creature sits on source-avatars.gif. The order is the
# order of WHO in the page and of the word lists in echo-core.php and pocket/server.js:
# cat ghost raven goat / frog bunny skull moth / snake dragon owl spider
BOXES = [(112, 100, 188), (294, 98, 152), (466, 108, 176), (662, 108, 178),
         (99, 266, 156), (280, 262, 152), (457, 266, 142), (655, 270, 176),
         (103, 420, 160), (295, 426, 170), (470, 422, 156), (655, 430, 166)]
# On source-chat.gif: the title strip, things in it that belong to the mock-up's phone and not to
# the room (the clock, the signal bars), and the tab pictures: chat, friends, profile, plus.
HEADER = (60, 18, 612, 141)
BLANK = [(95, 10, 160, 46), (485, 10, 612, 44)]
# How long each of the four frames is shown, in milliseconds. The page (the 1.92s in its style
# sheet is four of these) and the app (Squiggle.kt) keep the same pace.
PACE = 480
ICONS = [(176, 498, 252, 534), (348, 498, 394, 536), (503, 498, 547, 534), (86, 470, 136, 522)]

if '--cut' in sys.argv:
    from PIL import Image, ImageDraw

    def frames(name):
        im = Image.open(here / name)
        out = []
        for f in range(im.n_frames):
            im.seek(f)
            out.append(im.convert('RGB'))
        return out

    def save(name, fr, ms, quality):
        fr[0].save(here / name, save_all=True, append_images=fr[1:], duration=ms, loop=0, quality=quality, method=6, minimize_size=True)

    def square(im, size):
        s = max(im.size)
        sq = Image.new('RGB', (s, s))
        sq.paste(im, ((s - im.width) // 2, (s - im.height) // 2))
        return sq.resize((size, size), Image.LANCZOS)

    sheets = []
    for sheet in frames('source-avatars.gif'):
        sp = Image.new('RGB', (80 * 4, 80 * 3))
        for i, (cx, cy, s) in enumerate(BOXES):
            sp.paste(square(sheet.crop((int(cx - s / 2), int(cy - s / 2), int(cx + s / 2), int(cy + s / 2))), 80), ((i % 4) * 80, (i // 4) * 80))
        sheets.append(sp)
    save('avatars.webp', sheets, PACE, 55)
    save('hero.webp', [f.crop((0, 0, 764, 408)).resize((560, 299), Image.LANCZOS) for f in frames('source-title.gif')], PACE, 50)

    heads, strips = [], []
    for f in frames('source-chat.gif'):
        d = ImageDraw.Draw(f)
        for b in BLANK:
            d.rectangle(b, fill=(0, 0, 0))
        heads.append(f.crop(HEADER))
        st = Image.new('RGB', (48 * 4, 48))
        for i, b in enumerate(ICONS):
            st.paste(square(f.crop(b), 48), (i * 48, 0))
        strips.append(st)
    save('header.webp', heads, PACE, 60)
    save('icons.webp', strips, PACE, 60)

    # The phone app shows the same pictures. Android wants each frame as its own file.
    res = here.parent / 'android' / 'app' / 'src' / 'main' / 'res' / 'drawable-nodpi'
    hero_frames = [f.crop((0, 0, 764, 408)) for f in frames('source-title.gif')]
    for i in range(4):
        heads[i].save(res / f'header_{i}.webp', quality=80, method=6)
        hero_frames[i].save(res / f'hero_{i}.webp', quality=78, method=6)
    # The launcher icon: the cat, inside the safe middle of the 108 dp square.
    cx, cy, size = BOXES[0]
    cat = frames('source-avatars.gif')[0].crop((int(cx - size / 2), int(cy - size / 2), int(cx + size / 2), int(cy + size / 2)))
    icon = Image.new('RGB', (432, 432))
    icon.paste(cat.resize((250, 250), Image.LANCZOS), (91, 91))
    icon.save(res / 'ic_cat.webp', quality=90, method=6)

def data(name, mime):
    return 'data:' + mime + ';base64,' + base64.b64encode((here / name).read_bytes()).decode()

page = (here / 'page.src.html').read_text()
for mark, name, mime in [('AVATARS', 'avatars.webp', 'image/webp'), ('HERO', 'hero.webp', 'image/webp'),
                         ('HEADER', 'header.webp', 'image/webp'), ('ICONS', 'icons.webp', 'image/webp'),
                         ('FONT', 'patrick-hand-latin.woff2', 'font/woff2')]:
    page = page.replace('{{' + mark + '}}', data(name, mime))
guard = "<?php http_response_code(404); exit; /* asked for directly, this file is not here; the plugin and pocket/server.js send everything after this line */ ?>\n"
(here.parent / 'echo-room' / 'room.php').write_text(guard + page)
# The app carries the page too, for the phone that is the room.
assets = here.parent / 'android' / 'app' / 'src' / 'main' / 'assets'
assets.mkdir(exist_ok=True)
(assets / 'room.html').write_text(page)
print('room.php', len(guard + page), 'bytes')
