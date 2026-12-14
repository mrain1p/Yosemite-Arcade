"""Write docs/controllers/: a click-through page of every on-screen controller, sideways and upright.

Run from the project root after the faces change:  python tests/pads/make_gallery.py
It copies app/assets/pad_*.html / .json, pad_kit.css and pad_index.json into docs/controllers/faces/ and writes
docs/controllers/index.html (served by GitHub Pages with the rest of docs/). Titles come from
design/pads/pads.json when it is there (this PC only); otherwise the face's own short name is used.
"""
import json, os, re, shutil

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
A = os.path.join(ROOT, 'app', 'assets')
OUT = os.path.join(ROOT, 'docs', 'controllers')
FACES = os.path.join(OUT, 'faces')

index = json.load(open(os.path.join(A, 'pad_index.json'), encoding='utf8'))
titles = {}
pj = os.path.join(ROOT, 'design', 'pads', 'pads.json')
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
    items.append({'f': fam, 'name': face.get('name', fam), 'title': titles.get(fam) or face.get('name', fam),
                  'slugs': slugs, 'tall': os.path.exists(os.path.join(A, 'pad_' + fam + '_tall.json'))})
order = ['Default'] + [i['f'] for i in items if i['f'] != 'Default']
items.sort(key=lambda i: order.index(i['f']))

page = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'gallery_template.html'), encoding='utf8').read()
page = page.replace('/*FAMILIES*/[]', json.dumps(items, ensure_ascii=False))
open(os.path.join(OUT, 'index.html'), 'w', encoding='utf8', newline='\n').write(page)
print('%d controllers -> %s' % (len(items), os.path.relpath(OUT, ROOT)))
