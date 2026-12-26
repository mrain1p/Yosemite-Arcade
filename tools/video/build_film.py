import os
#!/usr/bin/env python3
"""Makes tools/video/video.html, the animated page the video is recorded from.

    python tools/video/build_film.py      then   python tools/video/music.py   and   node tools/video/render.mjs

One continuous piece, 64 seconds: the four players become the logo, the logo lands in the TV's corner, and from
then on one TV stays on screen while the story happens in and around it (browse, pick a game, a phone becomes a
controller, friends join from elsewhere, the party in the game, the game on a phone, the logo again).
Every game, cover and person is made up. The page has no clock: seek(t) draws second t, so each run is the same.
Needs design/landing/art.py (the drawn people and game) from the main checkout: set ARCADE_DESIGN to its folder.
"""
import json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, os.environ.get('ARCADE_DESIGN') or os.path.join(ROOT, '..', '..', '..', 'design', 'landing'))
from art import person


T = 'font-family="Segoe UI, system-ui, sans-serif" font-weight="900"'


def cover(i, title, motif, c1, c2, ink='#fff'):
    """A made-up game box, 300 x 400: a flat drawn scene and the name set in heavy type."""
    g = 'cv%d' % i
    o = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 300 400" preserveAspectRatio="xMidYMid slice">',
         '<defs><linearGradient id="%s" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="%s"/><stop offset="1" stop-color="%s"/></linearGradient>' % (g, c1, c2),
         '<linearGradient id="%sf" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".62"/></linearGradient></defs>' % g,
         '<rect width="300" height="400" fill="url(#%s)"/>' % g]
    if motif == 'platformer':
        o += ['<circle cx="222" cy="92" r="38" fill="#FFE9A8"/>',
              '<path d="M0 250h60v-40h50v-30h60v50h50v-30h80v200H0z" fill="#4B2FA8" opacity=".55"/>',
              '<rect x="40" y="150" width="34" height="34" rx="4" fill="#FFC94A"/><rect x="78" y="150" width="34" height="34" rx="4" fill="#FFC94A"/><rect x="170" y="196" width="34" height="34" rx="4" fill="#FF8A3C"/>',
              '<rect x="0" y="292" width="300" height="20" fill="#3DDC97"/><rect x="0" y="312" width="300" height="88" fill="#7A3E1D"/>',
              '<rect x="128" y="246" width="30" height="30" rx="3" fill="#9205F2"/><rect x="131" y="226" width="24" height="22" rx="3" fill="#F1C7A5"/><rect x="124" y="218" width="38" height="10" rx="3" fill="#5E06A8"/><rect x="130" y="276" width="10" height="16" fill="#2F2A6B"/><rect x="146" y="276" width="10" height="16" fill="#2F2A6B"/>']
    elif motif == 'sun':
        o += ['<circle cx="150" cy="170" r="92" fill="#FFE27A"/>'] + ['<rect x="40" y="%d" width="220" height="%d" fill="%s"/>' % (y, h, c2) for y, h in [(176, 6), (194, 9), (214, 12), (238, 16)]]
        o += ['<path d="M0 262h300v138H0z" fill="#2A0F3D"/><path d="M150 262L20 400h260z" fill="#3D1A55"/><path d="M150 262l-8 138h16z" fill="#FFE27A"/>',
              '<path d="M0 262h300" stroke="#FF5FA2" stroke-width="4"/>', '<rect x="112" y="322" width="76" height="30" rx="8" fill="#FF5FA2"/><rect x="124" y="308" width="52" height="20" rx="6" fill="#FFD0E4"/>']
    elif motif == 'planet':
        o += ['<circle cx="%d" cy="%d" r="%s" fill="#fff" opacity=".8"/>' % (x, y, r) for x, y, r in [(40, 60, 2), (250, 40, 2.5), (90, 130, 1.5), (270, 170, 2), (30, 220, 2), (200, 250, 1.5), (120, 40, 1.5)]]
        o += ['<circle cx="190" cy="150" r="70" fill="#FF9E5E"/><circle cx="170" cy="130" r="70" fill="#FFB87A" opacity=".55"/>',
              '<ellipse cx="190" cy="150" rx="118" ry="26" fill="none" stroke="#FFE9A8" stroke-width="9" transform="rotate(-18 190 150)"/>',
              '<path d="M74 300l34-66 34 66-34-14z" fill="#fff"/><path d="M96 296l12 34 12-34z" fill="#FF5FA2"/><circle cx="108" cy="270" r="8" fill="#2F7BF6"/>']
    elif motif == 'castle':
        o += ['<circle cx="212" cy="96" r="46" fill="#F4F0FF"/><circle cx="230" cy="84" r="40" fill="%s"/>' % c1,
              '<path d="M30 400V250h26v-26h20v26h26v-70h18v-24h18v24h24v-24h18v24h18v70h26v-26h20v26h26v150z" fill="#12102B"/>',
              '<rect x="136" y="300" width="28" height="44" rx="14" fill="#FFC94A"/><rect x="78" y="286" width="12" height="20" fill="#FFC94A"/><rect x="210" y="286" width="12" height="20" fill="#FFC94A"/>']
    elif motif == 'crystal':
        o += ['<path d="M150 70l62 84-62 120-62-120z" fill="#D8FFF6"/><path d="M150 70l62 84h-124z" fill="#fff"/><path d="M150 274l-62-120h62z" fill="#8FE9D2"/>',
              '<path d="M62 208l30 40-30 58-30-58z" fill="#B8F5E6" opacity=".9"/><path d="M240 196l30 40-30 58-30-58z" fill="#B8F5E6" opacity=".9"/>']
    elif motif == 'peaks':
        o += ['<circle cx="80" cy="104" r="34" fill="#FFF3C4"/>', '<path d="M0 300l70-110 60 70 60-120 110 160v100H0z" fill="#1E6B4E"/>', '<path d="M0 340l90-80 70 50 80-70 60 60v100H0z" fill="#134634"/>',
              '<path d="M176 96l34 12-34 12 8-12z" fill="#fff"/><path d="M226 70l26 9-26 9 6-9z" fill="#fff" opacity=".85"/><path d="M214 132l22 8-22 8 5-8z" fill="#fff" opacity=".7"/>']
    elif motif == 'wave':
        o += ['<circle cx="210" cy="110" r="44" fill="#FFF3C4"/>'] + ['<path d="M-20 %d q40 -34 80 0 t80 0 t80 0 t80 0 t80 0 V400 H-20z" fill="%s"/>' % (y, c) for y, c in [(220, '#3FA9F5'), (262, '#2478D8'), (306, '#1553A6')]]
        o += ['<path d="M96 236l64-10 46 10-46 14z" fill="#FF8A3C"/><rect x="146" y="196" width="6" height="36" fill="#fff"/>']
    else:
        o += ['<circle cx="%d" cy="%d" r="%d" fill="%s"/>' % (x, y, r, c) for x, y, r, c in [(90, 140, 44, '#FFD0E4'), (200, 120, 34, '#FFE27A'), (160, 220, 52, '#FF9E5E'), (70, 260, 30, '#fff')]]
        o += ['<path d="M0 320q150 -60 300 0v80H0z" fill="#2B6B3F"/>']
    o.append('<rect y="230" width="300" height="170" fill="url(#%sf)"/>' % g)
    words = title.upper().split(' ')
    lines = [' '.join(words[:len(words) // 2 + len(words) % 2]), ' '.join(words[len(words) // 2 + len(words) % 2:])] if len(words) > 1 else [words[0]]
    for n, ln in enumerate(lines):
        o.append('<text x="22" y="%d" %s font-size="%d" letter-spacing="-.5" fill="%s">%s</text>' % (376 - (len(lines) - 1 - n) * 36, T, 34 if max(map(len, lines)) < 11 else 29, ink, ln.replace("'", '&#39;')))
    o.append('</svg>')
    return ''.join(o)


GAMES = [  # title, motif, two colours, made-up console, year, kind, players
    ('Jade Kingdom Deluxe', 'castle', '#1F4E8C', '#2B2A6B', '16-BIT', 1993, 'Adventure', '1 player'),
    ("Kindle Rally '97", 'sun', '#FF8A3C', '#E8336D', 'VERTEX', 1997, 'Racing', '1-4 players'),
    ('Juniper Squadron', 'peaks', '#58C7A0', '#2E8F74', 'ORBIT', 2002, 'Shooter', '1-2 players'),
    ('Saffron Workshop', 'platformer', '#6B4FD8', '#FFB38A', '16-BIT', 1994, 'Platformer', 'Up to 4 players'),
    ('Xenon Rapids', 'wave', '#8FD3FF', '#3FA9F5', 'DISC 32', 1999, 'Sport', '1-2 players'),
    ('Comet Courier', 'planet', '#1B1E5C', '#3B1F7A', 'POCKET', 1991, 'Puzzle', '1 player'),
    ('Opal Keepers', 'crystal', '#0F8F86', '#0B5560', 'FOLD', 2006, 'Role-playing', '1 player'),
    ('Flint Garden', 'garden', '#FF7FB0', '#C2418F', '8-BIT', 1989, 'Puzzle', '1-2 players'),
]
covers = [cover(i, *g[:4]) for i, g in enumerate(GAMES)]
tiles = ''.join('<div class="cv">%s</div>' % c for c in covers)
heroes = ''.join('''<div class="hero" data-i="%d"><div class="hcv">%s</div><div class="htx"><div class="eb">%s</div><div class="ht">%s</div>
<div class="chips"><span>%s · %d</span><span>%s</span><span>%s</span><span>Streams from your server</span></div>
<div class="btns"><span class="b pri">&#9654;&ensp;%s</span><span class="b">Game page</span><span class="b">&middot;&middot;&middot;</span></div></div></div>''' % (
    i, covers[i], 'CONTINUE PLAYING &middot; PLAYED TODAY' if i == 0 else 'JUMP BACK IN &middot; PLAYED %s' % ['', 'YESTERDAY', '2 DAYS AGO', 'LAST WEEK'][i],
    GAMES[i][0].replace("'", '&#39;'), GAMES[i][4], GAMES[i][5], GAMES[i][6], GAMES[i][7], 'Play' if i == 0 else 'Resume') for i in range(4))
backs = ''.join('<div class="back" data-i="%d" style="background:linear-gradient(120deg,%s,%s)"></div>' % (i, GAMES[i][2], GAMES[i][3]) for i in range(4))
people = {n: person(n, uid='v' + n, wide=True) for n in ['Sam', 'Alex', 'Jo']}
people2 = {n: person(n, uid='w' + n, wide=True) for n in ['Sam', 'Alex', 'Jo']}


# The controller faces are the app's own: the files the controller gallery serves (docs/controllers/faces, written by
# tests/pads/make_gallery.py from app/assets). Nothing here redraws them.
FACES = os.path.join(ROOT, 'docs', 'controllers', 'faces')
_n = [0]


def face(name, tall=True, scale=1.0, extra=''):
    """One face, at its own size, scaled: its ids get a tail so two copies never share a gradient."""
    f = os.path.join(FACES, 'pad_%s%s' % (name, '_tall' if tall else ''))
    html, d = open(f + '.html', encoding='utf-8').read(), json.load(open(f + '.json', encoding='utf-8'))
    w, h = (d.get('w', 390), d['h']) if tall else (844, 390)
    _n[0] += 1
    ids = set(re.findall(r'\sid="([^"]+)"', html))
    html = re.sub(r'(\sid="|url\(#|href="#)([^")]+)', lambda m: m.group(1) + m.group(2) + ('_v%d' % _n[0] if m.group(2) in ids else ''), html)
    return ('<div class="fbox" style="width:%.1fpx;height:%.1fpx"%s><div class="face" style="width:%dpx;height:%dpx;transform:scale(%.4f)">%s</div></div>'
            % (w * scale, h * scale, extra, w, h, scale, html)), d


PS = 280 / 390                                                         # a tall face on the phone's 280-wide screen
pad_snes, dj = face('SNES', True, PS)
pad_a = next([c['x'] * PS, c['y'] * PS] for c in dj['controls'] if c.get('label') == 'A')    # upright: only when the phone is the console
PW = 600 / 844                                                         # a sideways face fills the phone held sideways
show = ''
for nm in ['SNES', 'N64', 'Genesis', 'PlayStation', 'GameCube']:
    h, d = face(nm, False, PW)
    show += '<div class="sf" data-n="%s">%s</div>' % (d['name'], h)
    if nm == 'SNES':
        wide_a = next([c['x'] * PW, c['y'] * PW] for c in d['controls'] if c.get('label') == 'A')
rows = [''.join(face(nm, False, 0.36)[0] for nm in grp) for grp in (
    ['NES', 'N64', 'GameCube', 'Switch', 'GameBoy', 'GBA', 'DS', 'Wii', 'SNES'],
    ['Genesis', 'Saturn', 'Dreamcast', 'PlayStation', 'PSP', 'Xbox', 'Arcade', 'NeoGeo', 'Atari'])]
jo_pad = face('Genesis', True, 84 / 390)[0]
kit = open(os.path.join(FACES, 'pad_kit.css'), encoding='utf-8').read()
CONSOLES = [('NES', 212, '#C8102E'), ('SNES', 187, '#7B6FD6'), ('Nintendo 64', 96, '#1FA97A'), ('GameCube', 74, '#6A5ACD'), ('Wii', 58, '#3FA9F5'), ('Switch', 41, '#E8336D'),
            ('Game Boy', 143, '#8BAC0F'), ('Game Boy Advance', 165, '#5B5BD6'), ('Nintendo DS', 88, '#9AA4B2'), ('Nintendo 3DS', 37, '#D7263D'), ('Genesis', 174, '#2F7BF6'), ('Saturn', 52, '#8D99AE'),
            ('Dreamcast', 63, '#F08A24'), ('Master System', 77, '#C0392B'), ('PlayStation', 131, '#8E9AAF'), ('PlayStation 2', 119, '#2B4C9B'), ('PSP', 68, '#555B6E'), ('Xbox', 34, '#3DBB5E'),
            ('Arcade', 240, '#FFB000'), ('Neo Geo', 46, '#D4A017'), ('Atari 2600', 92, '#B5651D'), ('PC Engine', 59, '#E76F51'), ('MS-DOS', 81, '#6C757D'), ('Amiga', 44, '#E63946')]
cons = ''.join('<div class="ct" style="--c:%s"><b>%s</b><span>%d games</span></div>' % (c, n, g) for n, g, c in CONSOLES)
people['Riley'] = person('Riley', uid='vRiley', wide=True)
pcams = ''.join('<div style="border-color:%s">%s</div>' % (c, person(n, uid='x' + n, wide=True)) for n, c in [('Riley', '#9205F2'), ('Alex', '#1FA97A'), ('Jo', '#F08A24')])
tiles2 = ''.join('<div class="cv2">%s</div>' % covers[i] for i in [1, 2, 4, 5, 6, 7, 0])

page = open(os.path.join(HERE, 'film.template.html'), encoding='utf-8').read()
for key, val in [('__KIT__', kit), ('__PAD__', pad_snes), ('__PADA__', json.dumps(pad_a)), ('__WIDEA__', json.dumps(wide_a)), ('__SHOW__', show), ('__WALL1__', rows[0]), ('__WALL2__', rows[1]), ('__JOPAD__', jo_pad),
                 ('__CONS__', cons), ('__DSIMG__', 'data:image/png;base64,' + __import__('base64').b64encode(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'ds_lower.png'), 'rb').read()).decode()), ('__PCAMS__', pcams), ('__RILEY__', people['Riley']), ('__TILES2__', tiles2), ('__TILES__', tiles), ('__HEROES__', heroes), ('__BACKS__', backs), ('__COVER3__', covers[3]),
                 ('__SAM2__', people2['Sam']), ('__ALEX2__', people2['Alex']), ('__JO2__', people2['Jo']), ('__SAM__', people['Sam']), ('__ALEX__', people['Alex']), ('__JO__', people['Jo'])]:
    assert key in page, key
    page = page.replace(key, val)
open(os.path.join(HERE, 'video.html'), 'w', encoding='utf-8', newline='\n').write(page)
print('video.html written (%d KB)' % (len(page) // 1024))
