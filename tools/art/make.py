"""Draws the home's backdrops and the small pictures on its cards (app/src/main/assets/art/*.webp).

    python3 tools/art/make.py            all of them
    python3 tools/art/make.py stadium    one of them

The drawings are code (art.js, and hart.js for the Haram), drawn in headless Chrome at 1920x1080. They ship with the app,
so the TV only has to show them. Needs playwright and Pillow."""
import base64, os, sys
from PIL import Image
from playwright.sync_api import sync_playwright

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'art')
ALL = ['haram', 'stadium', 'cinema', 'wall', 'court', 'balloons', 'tiles', 'sources', 'sanad', 'settings']
# the card pictures: name, from which drawing, centre and width of the part shown
CARDS = {'haram-s': ('haram', 772, 372, 820), 'stadium-s': ('stadium', 742, 330, 1180), 'court-s': ('court', 742, 400, 1080),
         'moon-s': ('court', 742, 176, 600), 'balloons-s': ('balloons', 740, 330, 1000), 'wall-s': ('wall', 742, 330, 900)}

names = sys.argv[1:] or ALL
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=os.environ.get('CHROME') or '/usr/bin/google-chrome', args=['--no-sandbox'])
    pg = b.new_page()
    pg.goto('file://' + HERE + '/art.html')
    for n in names:
        d = base64.b64decode(pg.evaluate('n=>make(n,1920,1080)', n).split(',')[1])
        open(os.path.join(OUT, n + '.webp'), 'wb').write(d)
        print(n, len(d) // 1024, 'KB')
    b.close()
for n, (src, x, y, w) in CARDS.items():
    if src not in names: continue
    im = Image.open(os.path.join(OUT, src + '.webp')).convert('RGB')
    h = round(w * .62); l = max(0, x - w // 2); t = max(0, y - h // 2)
    im.crop((l, t, l + w, t + h)).resize((620, 384), Image.LANCZOS).save(os.path.join(OUT, n + '.webp'), quality=84, method=6)
