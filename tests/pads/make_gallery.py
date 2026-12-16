"""Write docs/controllers/: one page showing every on-screen controller in a grid, grouped by maker.

Run from the project root after the faces change:  python tests/pads/make_gallery.py
It copies app/assets/pad_*.html / .json, pad_kit.css and pad_index.json's families into docs/controllers/faces/ and
writes docs/controllers/index.html (served by GitHub Pages with the rest of docs/) from gallery_template.html. The
page draws every tile from those copied files, so it cannot drift from the app. Titles come from
tools/pads/pads.json when it is there (gen_pads.py writes it; git-ignored); otherwise the face's own short name is used.

GROUPS below says which heading a family sits under and in what order (by release era). A family that is in
app/assets but in no group is still shown, at the end of the last group, and named in this script's output.
"""
import json, os, re, shutil

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
A = os.path.join(ROOT, 'app', 'assets')
OUT = os.path.join(ROOT, 'docs', 'controllers')
FACES = os.path.join(OUT, 'faces')

GROUPS = [   # heading id, heading, families in release order
    ('nintendo', 'Nintendo', 'NES GameBoy SNES VirtualBoy N64 GBA GameCube PokemonMini DS Wii 3DS WiiU Switch'.split()),
    ('sega', 'Sega', 'SG1000 MasterSystem Genesis Pico Saturn Dreamcast'.split()),
    ('sony', 'PlayStation, Xbox and others', 'PCEngine NeoGeo 3DO PlayStation NGP Xbox PSP PSVita PS4'.split()),
    ('early', 'Atari and early consoles', 'ChannelF StudioII Atari Odyssey2 Intellivision Arcadia Atari5200 Keypad Vectrex '
                                          'AdvVision PV1000 SCV Atari7800 Lynx Jaguar'.split()),
    ('more', 'More consoles and handhelds', 'GameMaster Supervision SuperACan Loopy GameCom WonderSwan VSmile'.split()),
    ('computers', 'Computers, arcade and the rest', 'Arcade Computer Spectrum MSX Amiga AtariST Pointer Default'.split()),
]

index = json.load(open(os.path.join(A, 'pad_index.json'), encoding='utf8'))
titles = {}
pj = os.path.join(ROOT, 'tools', 'pads', 'pads.json')
if os.path.exists(pj):
    for k, v in json.load(open(pj, encoding='utf8')).items():
        titles[k] = re.sub(r'^Pad · ', '', v.get('title', ''))

fams = sorted({f[4:-5] for f in os.listdir(A) if re.match(r'pad_[A-Za-z0-9]+\.json$', f) and f != 'pad_index.json'})
os.makedirs(FACES, exist_ok=True)
for f in os.listdir(FACES):
    if f.startswith('pad_'): os.remove(os.path.join(FACES, f))
shutil.copyfile(os.path.join(A, 'pad_kit.css'), os.path.join(FACES, 'pad_kit.css'))   # every face's parts' look (gen_pads.py)
items = []
for fam in fams:
    for suf in ('', '_tall'):
        for ext in ('.html', '.json'):
            src = os.path.join(A, 'pad_' + fam + suf + ext)
            if os.path.exists(src): shutil.copyfile(src, os.path.join(FACES, os.path.basename(src)))
    face = json.load(open(os.path.join(A, 'pad_' + fam + '.json'), encoding='utf8'))
    slugs = sorted(s for s, f in index.items() if f == fam)
    tp = os.path.join(A, 'pad_' + fam + '_tall.json')
    tall = json.load(open(tp, encoding='utf8')) if os.path.exists(tp) else None
    items.append({'f': fam, 'name': face.get('name', fam), 'title': titles.get(fam) or face.get('name', fam),
                  'slugs': slugs, 'shell': face.get('shell', '#17131F'), 'tall': bool(tall),
                  'tw': (tall or {}).get('w', 390), 'th': (tall or {}).get('h', 0)})
by = {i['f']: i for i in items}
groups, seen = [], set()
for gid, gname, fl in GROUPS:
    groups.append({'id': gid, 'name': gname, 'items': [by[f] for f in fl if f in by]})
    seen.update(fl)
left = [i for i in items if i['f'] not in seen]
if left:
    groups[-1]['items'] += left
    print('not in any group (shown last, add to GROUPS): ' + ', '.join(i['f'] for i in left))
gone = sorted(f for f in seen if f not in by)
if gone: print('in GROUPS but not in app/assets (skipped): ' + ', '.join(gone))
groups = [g for g in groups if g['items']]
shown = sum(len(g['items']) for g in groups)
assert shown == len(items), 'a family was dropped or shown twice: %d of %d' % (shown, len(items))

page = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'gallery_template.html'), encoding='utf8').read()
page = page.replace('/*FAMILIES*/[]', json.dumps(groups, ensure_ascii=False, separators=(',', ':')))
open(os.path.join(OUT, 'index.html'), 'w', encoding='utf8', newline='\n').write(page)
print('%d controllers in %d groups -> %s' % (len(items), len(groups), os.path.relpath(OUT, ROOT)))
