#!/usr/bin/env python3
"""Builds echo-room/room.php from art/page.src.html, with the two pictures written into it
so the room stays one file that needs nothing else. Run after changing the page or the art:

    python3 art/build.py            # rebuild the page
    python3 art/build.py --cut      # first re-cut avatars.webp and hero.webp from the source images (needs Pillow)
"""
import base64, pathlib, sys

here = pathlib.Path(__file__).resolve().parent

# name, centre x, centre y, size: where each creature sits on source-avatars.gif.
# The order is the order of WHO in the page and of the word lists in echo-core.php and pocket/server.js.
BOXES = [('CAT', 112, 100, 188), ('GHOST', 294, 98, 152), ('RAVEN', 466, 108, 176), ('GOAT', 662, 108, 178),
         ('FROG', 99, 266, 156), ('BUNNY', 280, 262, 152), ('SKULL', 457, 266, 142), ('MOTH', 655, 270, 176),
         ('SNAKE', 103, 420, 160), ('DRAGON', 295, 426, 170), ('OWL', 470, 422, 156), ('SPIDER', 655, 430, 166)]

if '--cut' in sys.argv:
    from PIL import Image
    sheet = Image.open(here / 'source-avatars.gif').convert('RGB')
    cell = 88
    out = Image.new('RGB', (cell * 4, cell * 3))
    for i, (_, cx, cy, s) in enumerate(BOXES):
        c = sheet.crop((int(cx - s / 2), int(cy - s / 2), int(cx + s / 2), int(cy + s / 2))).resize((cell, cell), Image.LANCZOS)
        out.paste(c, ((i % 4) * cell, (i // 4) * cell))
    out.save(here / 'avatars.webp', quality=62, method=6)
    hero = Image.open(here / 'source-title.gif').convert('RGB').crop((0, 0, 764, 408))
    hero.resize((600, 320), Image.LANCZOS).save(here / 'hero.webp', quality=58, method=6)

def data(name):
    return 'data:image/webp;base64,' + base64.b64encode((here / name).read_bytes()).decode()

page = (here / 'page.src.html').read_text()
page = page.replace('{{AVATARS}}', data('avatars.webp')).replace('{{HERO}}', data('hero.webp'))
guard = "<?php http_response_code(404); exit; /* asked for directly, this file is not here; the plugin and pocket/server.js send everything after this line */ ?>\n"
(here.parent / 'echo-room' / 'room.php').write_text(guard + page)
print('room.php', len(guard + page), 'bytes')
