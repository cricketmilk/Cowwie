#!/usr/bin/env python3
"""Builds echo-room/room.php from art/page.src.html, with the pictures and the lettering written
into it so the room stays one file that needs nothing else. Run after changing the page or the art:

    python3 art/build.py            # rebuild the page
    python3 art/build.py --cut      # first re-cut the pictures from the source images (needs Pillow)

Every picture has four frames, shown in turn, so its lines wobble with the page's. The creatures'
four frames are the artwork's own. The title art and the chat mock-up are not four drawings of
one picture, so theirs are made here from the first frame, each swayed slightly differently.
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

    # ---- The name. The source images carry an earlier name in their lettering; the pictures cut
    # from them are re-lettered here, frame by frame, each frame drawn slightly differently so the
    # words wobble with the rest. Lettering: Boogaloo (Open Font License).
    import numpy as np
    from PIL import ImageFont, ImageFilter
    NAME, LINE = 'SPEQI FREQI', 'CURIO COMMS FOR THE CURIOUS'

    def lettering(text, cap, small, track=0.0):
        """The words as a white-on-black mask at four times size: the first letter of each word taller, as in the artwork."""
        K = 4
        big, low = ImageFont.truetype(str(here / 'boogaloo.ttf'), int(cap * K)), ImageFont.truetype(str(here / 'boogaloo.ttf'), int(small * K))
        parts, x = [], 0.0
        for word in text.split(' '):
            for i, ch in enumerate(word):
                f = big if i == 0 else low
                parts.append((x, ch, f))
                x += f.getlength(ch) + track * K
            x += low.getlength(' ') * 1.1
        w, h = int(x) + 8 * K, int(cap * K * 1.5)
        m = Image.new('L', (w, h), 0)
        d = ImageDraw.Draw(m)
        for px, ch, f in parts:
            d.text((px + 4 * K, int(h * 0.82)), ch, font=f, fill=255, anchor='ls')
        return m.crop(m.getbbox())

    def boil(mask, seed, amount):
        """The same mask through an unsteady hand: pushed about by slow noise, different for each seed."""
        rng = np.random.default_rng(seed)
        a = np.asarray(mask)
        h, w = a.shape
        def field():
            coarse = Image.fromarray((rng.random((max(2, h // 70), max(2, w // 70))) * 255).astype('uint8'))
            return (np.asarray(coarse.resize((w, h), Image.BICUBIC), dtype='float32') / 255 - 0.5) * 2 * amount
        ys, xs = np.mgrid[0:h, 0:w]
        out = a[np.clip(ys + field(), 0, h - 1).astype(int), np.clip(xs + field(), 0, w - 1).astype(int)]
        return Image.fromarray(out).filter(ImageFilter.GaussianBlur(1.2))

    def write(frame, mask, centre, width, colour, angle, seed):
        """Lays the lettering on a frame, `width` pixels wide, centred, tilted by `angle`."""
        m = boil(mask, seed, 5.0).rotate(angle + (seed % 3 - 1) * 0.25, Image.BICUBIC, expand=True)
        m = m.resize((int(width), int(width * m.height / m.width)), Image.LANCZOS)
        frame.paste(Image.new('RGB', m.size, colour), (int(centre[0] - m.width / 2), int(centre[1] - m.height / 2)), m)

    def blank(frame, boxes, colour):
        """Paints the old words out, with soft edges so no box shows."""
        m = Image.new('L', frame.size, 0)
        d = ImageDraw.Draw(m)
        for b in boxes:
            d.rectangle(b, fill=255)
        frame.paste(Image.new('RGB', frame.size, colour), (0, 0), m.filter(ImageFilter.GaussianBlur(2)))

    def sway(im, seed, amount):
        """A whole picture redrawn by an unsteady hand: every line a pixel or so from where it was."""
        rng = np.random.default_rng(seed)
        a = np.asarray(im)
        h, w = a.shape[:2]
        def field():
            coarse = Image.fromarray((rng.random((max(2, h // 44), max(2, w // 44))) * 255).astype('uint8'))
            return (np.asarray(coarse.resize((w, h), Image.BICUBIC), dtype='float32') / 255 - 0.5) * 2 * amount
        ys, xs = np.mgrid[0:h, 0:w]
        return Image.fromarray(a[np.clip(ys + field() + 0.5, 0, h - 1).astype(int), np.clip(xs + field() + 0.5, 0, w - 1).astype(int)])

    def title_frames():
        # source-title.gif is four different screens, not four drawings of one. The first is the
        # title; its wobble is made here, at twice size so the lines stay smooth.
        first = frames('source-title.gif')[0]
        out, big, small = [], lettering(NAME, 100, 78), lettering(LINE, 100, 100, track=5)
        cream = first.getpixel((160, 262))
        blank(first, [(170, 202, 616, 286), (216, 287, 578, 319)], cream)
        first = first.crop((0, 0, 764, 408))
        for i in range(4):
            f = first.copy()
            write(f, big, (394, 245), 400, (24, 20, 18), 0, 11 + i)
            write(f, small, (396, 303), 340, (24, 20, 18), 0, 31 + i)
            f = sway(f.resize((1528, 816), Image.LANCZOS), 91 + i, 2.6).resize((764, 408), Image.LANCZOS)
            out.append(f)
        return out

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
    hero_frames = title_frames()
    save('hero.webp', [f.resize((560, 299), Image.LANCZOS) for f in hero_frames], PACE, 50)

    # The chat mock-up's four frames are four separate drawings that do not sit still against
    # each other, so the title strip and the tab pictures come from the first, swayed here.
    base = frames('source-chat.gif')[0]
    blank(base, [(168, 44, 320, 84), (168, 80, 300, 128)], (0, 0, 0))
    cream = base.getpixel((120, 80))
    d = ImageDraw.Draw(base)
    for b in BLANK:
        d.rectangle(b, fill=(0, 0, 0))
    top, bottom = lettering('SPEQI', 100, 100), lettering('FREQI', 100, 100)
    heads, strips = [], []
    for i in range(4):
        f = base.copy()
        write(f, top, (244, 63), 112, cream, 7, 51 + i)
        write(f, bottom, (237, 104), 108, cream, 5, 71 + i)
        h = f.crop(HEADER)
        heads.append(sway(h.resize((h.width * 2, h.height * 2), Image.LANCZOS), 131 + i, 2.6).resize(h.size, Image.LANCZOS))
        st = Image.new('RGB', (96 * 4, 96))
        for j, b in enumerate(ICONS):
            st.paste(square(f.crop(b), 96), (j * 96, 0))
        strips.append(sway(st, 151 + i, 1.6).resize((48 * 4, 48), Image.LANCZOS))
    save('header.webp', heads, PACE, 60)
    save('icons.webp', strips, PACE, 60)

    # The phone app shows the same pictures. Android wants each frame as its own file.
    res = here.parent / 'android' / 'app' / 'src' / 'main' / 'res' / 'drawable-nodpi'
    for i in range(4):
        heads[i].save(res / f'header_{i}.webp', quality=80, method=6)
        hero_frames[i].save(res / f'hero_{i}.webp', quality=78, method=6)
    hero_frames[0].save(res / 'hero.webp', quality=82, method=6)   # the share card's still copy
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
