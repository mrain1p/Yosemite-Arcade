# Static check of every on-screen controller face as the app ships it (app/assets), both sets, no browser:
# the sideways faces (pad_<F>.html/.json, 844 x 390, used by phone.html and the app held sideways) and the
# upright faces (pad_<F>_tall.html/.json, 390 x h, used by touchpad.html in the app held upright).
# Use it after regenerating or hand-copying faces into app/assets, and before uploading the phone page.
#
#   python tests/pads/check_faces.py [-v] [--family F] [--set wide|tall|both] [--assets DIR]
#   python tests/pads/check_faces.py --map GameCube [--set tall]
#
# A healthy run prints the KNOWN list (deliberate near-misses, see KNOWN below), any warnings, then one summary
# line "49 families, 98 faces checked in N s: 0 failure(s), 5 known, 0 warning(s)" and exits 0. A failure prints
# "<Family> <set>  N problem(s)" and the problem lines, and the run exits 1. Warnings never fail. -v adds the
# numbers per face. An unknown argument stops the run with exit 2.
# --map F prints what each control of family F sends (gamepad and RetroPad names), which control is OK and
# Back in the TV's menus, and the generator's own notes for F (design/pads/gen_pads.py, local only; skipped
# when absent). It checks nothing and exits 0.
#
# What it checks, per family and face:
#   same       both faces have the same controls, counted: name (json label, else the html aria-label) with
#              type, idx, axes, click, label, sym, colour, cap, gate, style, digital, trigger, shape; and the
#              same shell colour. So two buttons swapping what they send on one face fail.
#   stage      every drawing stays inside the stage: upright 6 units inside 390 x h; sideways the generator's
#              safe area x 18..826, y 46..362 (below the top bar, clear of the rounded edges).
#   size       upright: the thumb minimums of design/pads/tall/check_tall.py (MIN below); sideways: the
#              generator's own rules (button 44, key 44 x 36, pill 56 x 28). Other sideways sizes are only
#              shown with -v.
#   gap        upright: no two drawings closer than 4 units; sideways: no two drawn boxes overlapping by more
#              than 2 units (the generator's Board.check rule). Deliberate cases are in KNOWN and are listed,
#              not failed; a new pair still fails.
#   touch      every point (2-unit grid) of a control's drawing presses that control under the page's own touch
#              rules (score() and hit(), ported below). A turned pill ('angle') is drawn turned; a point of its
#              drawing that lies outside its unturned touch area and presses nothing is a "dead corner"
#              warning, not a failure.
#   integrity  every face has both its .json and its .html; every slug in pad_index.json names a family with
#              both faces; Default has both faces; every upright face is 390 wide (StreamTouchPad.java scales by
#              390); controls are numbered 0..N-1; each control has its element in the html (data-c /
#              data-dpad or data-cap / data-cap / data-kid) and no html element names a control the json lacks;
#              the face has class stagebg; an upright control's side l/c/r is the one its html moves it by
#              (--tr / --tc in its left, a pill's on its wrapper div); a pill's turn in the json is the
#              rotate() on its wrapper; idx values are well formed; no button at or past
#              StreamInput.java's BUTTONS (17: dropped before it leaves the app); every "key:<name>" is in BOTH
#              key tables (StreamInput.keysym and phone.html KEYSYM/keysym); a D-pad's idx is 4 values; stick
#              axes are [0,1] or [2,3].
# What it does not prove: thumb feel; that the html drawing matches the json beyond the element being there,
# its side and a pill's turn (place and size come from the json: a control moved in the html only passes); the spread layout on screens wider than 390 (the 'side' offset); that a
# button number reaches the right button inside a game (the seat and the emulator decide that); that RomM's
# copy of the phone page matches app/assets.
#
# Plain Python 3 standard library. Reads files only. Imports nothing from the project, so it leaves no
# __pycache__ behind.
import json, os, sys, math, re, glob, time, collections

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
JAVA = os.path.join(ROOT, 'app', 'java', 'com', 'yosemite', 'arcade', 'StreamInput.java')
GEN = os.path.join(ROOT, 'design', 'pads', 'gen_pads.py')

WIDE_W, WIDE_H = 844, 390
TALL_W = 390                                              # StreamTouchPad.java scales the upright face by 390
SAFE = (18, 46, WIDE_W - 18, WIDE_H - 28)                 # gen_pads.py Board.check safe area
EDGE, GAP, STEP, BOX_OVERLAP = 6, 4, 2, 2
MIN = {'btn': 44, 'dpad': 130, 'stick': 100, 'key': (44, 40), 'pill': (56, 28), 'shoulder': (72, 40), 'trackpad': (200, 100), 'kidney': 36}
WIDE_MIN = {'btn': 44, 'key': (44, 36), 'pill': (56, 28)}

# Deliberate near-misses, keyed by family, set, check and the two control names. Listed, never failed.
KNOWN = {
    ('GameCube', 'wide', 'gap', 'A', 'X'): 'A hugs the kidney buttons by design',
    ('GameCube', 'wide', 'gap', 'A', 'Y'): 'A hugs the kidney buttons by design',
    ('GameCube', 'wide', 'gap', 'A', 'B'): 'B tucks under A as on the real pad',
    ('SNES', 'wide', 'gap', 'Y', 'B'): 'round buttons: only their square boxes touch at the corners',
    ('SNES', 'wide', 'gap', 'X', 'A'): 'round buttons: only their square boxes touch at the corners',
}

# ---- the page's touch rules: a port of score() and hit() in app/assets/pad_touch.js. ----------------------
# This must follow that file exactly. Change it here whenever pad_touch.js changes how a touch is matched.
def rect(c, w, h, x, y, grow):
    m = max(abs(x - c['x']) / (w / 2 + grow), abs(y - c['y']) / (h / 2 + grow))
    return m if m <= 1 else None
def score(c, x, y):
    t = c['t']
    if t == 'btn':
        if c.get('shape') == 'pad': return rect(c, c['d'], c['h'], x, y, 8)
        d = math.hypot(x - c['x'], y - c['y']) / (max(c['d'], c['h']) / 2 + 10); return d if d <= 1 else None
    if t in ('pill', 'key', 'shoulder'): return rect(c, c['w'], c['h'], x, y, 8)
    if t == 'trackpad': return rect(c, c['w'], c['h'], x, y, 0)
    if t == 'dpad':
        d = math.hypot(x - c['x'], y - c['y']) / (c['s'] / 2 + 14); return d if d <= 1 else None
    if t == 'kidney':
        r = math.hypot(x - c['cx'], y - c['cy']); a = math.degrees(math.atan2(y - c['cy'], x - c['cx']))
        da = abs(((a - c['mid']) % 360 + 540) % 360 - 180)
        if abs(r - c['r']) <= c['w'] / 2 + 8 and da <= c['span'] / 2 + 12: return abs(r - c['r']) / (c['w'] / 2 + 8)
        return None
    if t == 'stick':
        d = math.hypot(x - c['x'], y - c['y']) / (c['B'] / 2 + 44); return d if d <= 1 else None
    return None
def hit(cs, x, y):
    # first every control but the sticks, then the sticks; the lowest score wins, the first on a tie
    best, bs = None, 9
    for c in cs:
        if c['t'] == 'stick': continue
        s = score(c, x, y)
        if s is not None and s < bs: bs, best = s, c
    if best: return best
    for c in cs:
        if c['t'] != 'stick': continue
        s = score(c, x, y)
        if s is not None and s < bs: bs, best = s, c
    return best
def touch_box(c):
    # a box that holds the whole touch area of score(), used only to skip controls that cannot match
    t = c['t']
    if t == 'btn':
        if c.get('shape') == 'pad': return (c['x'] - c['d'] / 2 - 8, c['y'] - c['h'] / 2 - 8, c['x'] + c['d'] / 2 + 8, c['y'] + c['h'] / 2 + 8)
        R = max(c['d'], c['h']) / 2 + 10
    elif t in ('pill', 'key', 'shoulder', 'trackpad'):
        g = 0 if t == 'trackpad' else 8
        return (c['x'] - c['w'] / 2 - g, c['y'] - c['h'] / 2 - g, c['x'] + c['w'] / 2 + g, c['y'] + c['h'] / 2 + g)
    elif t == 'dpad': R = c['s'] / 2 + 14
    elif t == 'stick': R = c['B'] / 2 + 44
    else:
        R = c['r'] + c['w'] / 2 + 8
        return (c['cx'] - R, c['cy'] - R, c['cx'] + R, c['cy'] + R)
    return (c['x'] - R, c['y'] - R, c['x'] + R, c['y'] + R)

# ---- the drawing of a control (what the html draws, from the json's numbers) -------------------------------
def pill_local(c, x, y):
    # the point in the pill's own frame: CSS rotate(angle) turns clockwise on screen (y down)
    a = math.radians(c.get('angle') or 0)
    dx, dy = x - c['x'], y - c['y']
    return dx * math.cos(a) + dy * math.sin(a), -dx * math.sin(a) + dy * math.cos(a)
def drawn(c, x, y, g=0):
    t = c['t']
    if t == 'btn':
        if c.get('shape') in ('pad', 'square'):                       # a square with 14-unit round corners
            ax, ay, r = abs(x - c['x']) - (c['d'] / 2 - 14), abs(y - c['y']) - (c['h'] / 2 - 14), 14 + g
            return ax <= r and ay <= r and (ax <= 0 or ay <= 0 or math.hypot(ax, ay) <= r)
        return math.hypot(x - c['x'], y - c['y']) <= max(c['d'], c['h']) / 2 + g
    if t == 'pill':                                                   # a stadium (border-radius h/2), maybe turned
        lx, ly = pill_local(c, x, y)
        r = min(c['w'], c['h']) / 2; a = c['w'] / 2 - r
        return math.hypot(max(abs(lx) - a, 0), ly) <= r + g
    if t in ('key', 'shoulder', 'trackpad'): return abs(x - c['x']) <= c['w'] / 2 + g and abs(y - c['y']) <= c['h'] / 2 + g
    if t == 'dpad': return math.hypot(x - c['x'], y - c['y']) <= c['s'] / 2 + g          # the whole disc: diagonals live in the corners
    if t == 'stick':
        if c.get('style') == 'arcade': return max(abs(x - c['x']), abs(y - c['y'])) <= c['B'] / 2 + g and abs(x - c['x']) + abs(y - c['y']) <= c['B'] * .71 + g * 1.4
        return math.hypot(x - c['x'], y - c['y']) <= c['B'] / 2 + g
    if t == 'kidney':
        r = math.hypot(x - c['cx'], y - c['cy']); a = math.degrees(math.atan2(y - c['cy'], x - c['cx']))
        da = abs(((a - c['mid']) % 360 + 540) % 360 - 180)
        # the round ends are drawn about 15 degrees past the arc, the touch rule ends 12 past it: counted here
        # as far as the rule goes (the last 3 degrees of each tip press nothing, by design)
        return abs(r - c['r']) <= c['w'] / 2 + g and da <= c['span'] / 2 + 12 + math.degrees(g / c['r'])
    return False
def draw_box(c, g=0):
    # a box that holds the whole drawing (turned pills included); kidneys are loose here, drawn() is exact
    t = c['t']
    if t == 'btn': hw, hh = c['d'] / 2, c['h'] / 2
    elif t == 'pill':
        a = math.radians(c.get('angle') or 0); r = min(c['w'], c['h']) / 2; s = c['w'] / 2 - r
        hw, hh = s * abs(math.cos(a)) + r, s * abs(math.sin(a)) + r
    elif t in ('key', 'shoulder', 'trackpad'): hw, hh = c['w'] / 2, c['h'] / 2
    elif t == 'dpad': hw = hh = c['s'] / 2
    elif t == 'stick': hw = hh = c['B'] / 2
    else:
        R = c['r'] + c['w'] / 2 + g
        return (c['cx'] - R, c['cy'] - R, c['cx'] + R, c['cy'] + R)
    return (c['x'] - hw - g, c['y'] - hh - g, c['x'] + hw + g, c['y'] + hh + g)
def gen_box(c):
    # the box gen_pads.py's Board.check uses: unturned, and a kidney from its arc ends and middle
    t = c['t']
    if t == 'kidney':
        a1, a2, am = (math.radians(c['mid'] - c['span'] / 2), math.radians(c['mid'] + c['span'] / 2), math.radians(c['mid']))
        xs = [c['cx'] + c['r'] * math.cos(v) for v in (a1, a2, am)]; ys = [c['cy'] + c['r'] * math.sin(v) for v in (a1, a2, am)]
        return (min(xs) - c['w'] / 2, min(ys) - c['w'] / 2, max(xs) + c['w'] / 2, max(ys) + c['w'] / 2)
    if t == 'pill': return (c['x'] - c['w'] / 2, c['y'] - c['h'] / 2, c['x'] + c['w'] / 2, c['y'] + c['h'] / 2)
    return draw_box(c)

def grid(bx, W, H):
    # the 2-unit grid points (0, 2, 4, ... W) x (0 ... H) inside a box
    x0 = max(0, int(math.ceil(bx[0] / STEP)) * STEP); x1 = min(W, int(math.floor(bx[2])))
    y0 = max(0, int(math.ceil(bx[1] / STEP)) * STEP); y1 = min(H, int(math.floor(bx[3])))
    for x in range(x0, x1 + 1, STEP):
        for y in range(y0, y1 + 1, STEP): yield x, y
def meets(a, b): return a[0] <= b[2] and b[0] <= a[2] and a[1] <= b[3] and b[1] <= a[3]

# ---- names ----------------------------------------------------------------------------------------------
SYM = {'tri': 'Triangle', 'cir': 'Circle', 'x': 'Cross', 'sq': 'Square'}
def html_labels(html):
    out = {}
    for m in re.finditer(r'<button\b[^>]*>', html):
        tag = m.group(0); n = re.search(r'data-c="(\d+)"', tag); a = re.search(r'aria-label="([^"]*)"', tag)
        if n and a: out[int(n.group(1))] = a.group(1)
    return out
def name(c, aria):
    if c.get('label'): return c['label']
    if c['t'] == 'stick' and aria.get(c['n']) in (None, 'Stick'): return 'right stick' if c.get('axes') == [2, 3] else 'left stick'
    if aria.get(c['n']): return aria[c['n']]
    if c.get('sym'): return SYM.get(c['sym'], c['sym'])
    return c['t'] + ('2' if c.get('axes') == [2, 3] else '')
def names(cs, aria):
    # n -> name; a name used twice on one face gets "#2", "#3" ... in order
    out, seen = {}, {}
    for c in cs:
        b = name(c, aria); seen[b] = seen.get(b, 0) + 1
        out[c['n']] = b if seen[b] == 1 else '%s#%d' % (b, seen[b])
    return out
def sig(c):
    keep = ('t', 'idx', 'label', 'sym', 'color', 'cap', 'axes', 'click', 'gate', 'style', 'digital', 'trigger', 'shape')
    return json.dumps({k: c[k] for k in keep if k in c}, sort_keys=True, ensure_ascii=False)
def named_sigs(cs, aria):
    # name + signature of every control, counted: most faces keep a button's name only in the html aria-label,
    # so the name has to be part of the comparison or two buttons swapping what they send would pass. The plain
    # name, not names()'s "#2": that number follows the order on the face, which the two faces need not share.
    return collections.Counter('%s %s' % (name(c, aria), sig(c)) for c in cs)

# ---- where the html puts a control ----------------------------------------------------------------------
ATTRS = {'kidney': ['data-kid'], 'dpad': ['data-dpad', 'data-cap'], 'stick': ['data-cap']}
WRAP = re.compile(r'<div style="[^"]*\bwidth: 0; height: 0;[^"]*">')
def tags_of(html, c):
    # every opening tag that carries this control's number in one of its attributes
    out = []
    for a in ATTRS.get(c['t'], ['data-c']) + (['data-c'] if c['t'] in ATTRS else []):
        out += [(m.start(), m.group(0)) for m in re.finditer(r'<[a-z]+\b[^>]*\b%s="%d"[^>]*>' % (a, c['n']), html)]
    return sorted(set(out))
def side_of(tag):
    # the upright html moves a control with the spare width: left: calc(Npx + var(--tr ...)) is 'r', --tc is 'c'
    m = re.search(r'\bleft: (calc\([^;"]*\)|[^;"]*)', tag)
    if not m: return None
    return 'r' if '--tr' in m.group(1) else 'c' if '--tc' in m.group(1) else 'l'
def pill_wrapper(html, pos):
    # a pill's button sits in a zero-size wrapper div that holds its place, its side and its turn
    w = None
    for m in WRAP.finditer(html, 0, pos): w = m
    if w is None or '<button' in html[w.end():pos]: return None
    return w.group(0)
def turn_of(tag):
    m = re.search(r'rotate\((-?[\d.]+)deg\)', tag)
    return float(m.group(1)) if m else 0.0

# ---- the two key tables --------------------------------------------------------------------------------
def key_tables(assets):
    """Returns (java_ok(name), phone_ok(name)) built from StreamInput.keysym and phone.html KEYSYM/keysym."""
    src = open(JAVA, encoding='utf-8').read()
    body = src[src.index('static int keysym(String name)'):]
    body = body[:body.index('return 0;\n    }') + 1]
    jnames = set(re.findall(r'case "([^"]+)":', body))
    ranges = re.findall(r"c >= '(.)' && c <= '(.)'", body)
    def java_ok(k):
        return k in jnames or (len(k) == 1 and any(lo <= k <= hi for lo, hi in ranges))
    ph = open(os.path.join(assets, 'phone.html'), encoding='utf-8').read()
    obj = re.search(r'var KEYSYM = \{(.*?)\};', ph, re.S).group(1)
    pnames = set(m.group(1) or m.group(2) for m in re.finditer(r"(?:'([^']+)'|([A-Za-z0-9_]+))\s*:", obj))
    cls = re.search(r'function keysym\(k\) \{.*?/(\[[^\]]+\])/', ph).group(1)
    def phone_ok(k):
        return k in pnames or (len(k) == 1 and re.fullmatch(cls, k) is not None)
    return java_ok, phone_ok
def buttons_limit():
    m = re.search(r'\bBUTTONS = (\d+)', open(JAVA, encoding='utf-8').read())
    return int(m.group(1)) if m else 17

# ---- one face -------------------------------------------------------------------------------------------
def face_files(assets):
    # family -> {'wide': set of 'json'/'html', 'tall': ...}, from both kinds of file, so half a face shows up.
    # Names are taken from the directory listing (exact case), not from os.path.exists (blind to case on Windows).
    out = {}
    for p in glob.glob(os.path.join(assets, 'pad_*.json')) + glob.glob(os.path.join(assets, 'pad_*.html')):
        b, ext = os.path.splitext(os.path.basename(p))
        if b == 'pad_index': continue
        b = b[4:]; kind = 'tall' if b.endswith('_tall') else 'wide'
        out.setdefault(b[:-5] if kind == 'tall' else b, {'wide': set(), 'tall': set()})[kind].add(ext[1:])
    return out
def load(assets, fam, kind):
    base = os.path.join(assets, 'pad_%s%s' % (fam, '_tall' if kind == 'tall' else ''))
    if not os.path.exists(base + '.json') or not os.path.exists(base + '.html'): return None, None
    return json.load(open(base + '.json', encoding='utf-8')), open(base + '.html', encoding='utf-8').read()

def check_face(fam, kind, face, html, other, env):
    """Returns (problems, warnings, numbers). Each problem is (check, a, b, text) so KNOWN can match on a and b.
    other is the other face of the family as (json, html), or None."""
    cs = face['controls']; aria = html_labels(html)
    W, H = (TALL_W, face.get('h', 0)) if kind == 'tall' else (WIDE_W, WIDE_H)
    if kind == 'tall': W = face.get('w', TALL_W)
    nm = names(cs, aria)
    probs, warns, info = [], [], []
    def bad(check, text, a='', b=''): probs.append((check, a, b, text))

    # same (checked once, from the sideways side, when both faces are there): name + signature, counted
    if other is not None and kind == 'wide':
        o_face, o_html = other
        a_, b_ = named_sigs(cs, aria), named_sigs(o_face['controls'], html_labels(o_html))
        for s in sorted(set(a_) | set(b_)):
            if a_[s] != b_[s]: bad('same', '%d sideways, %d upright: %s' % (a_[s], b_[s], s))
        if face.get('shell') != o_face.get('shell'): bad('same', 'shell colour differs: %s sideways, %s upright' % (face.get('shell'), o_face.get('shell')))

    # integrity of this face
    if 'stagebg' not in ' '.join(re.findall(r'class="([^"]*)"', html)): bad('integrity', 'no element with class stagebg in the html')
    if kind == 'tall':
        if face.get('w') != TALL_W: bad('integrity', 'upright face is %s wide, the app assumes %d' % (face.get('w'), TALL_W))
        if not isinstance(face.get('h'), (int, float)) or face['h'] <= 0: bad('integrity', 'upright face has no height')
    if [c.get('n') for c in cs] != list(range(len(cs))): bad('integrity', 'controls are not numbered 0..%d in order' % (len(cs) - 1))
    json_ns = {c.get('n') for c in cs}
    for a, n in sorted(set(re.findall(r'\b(data-c|data-cap|data-dpad|data-kid)="(\d+)"', html))):
        if int(n) not in json_ns: bad('integrity', 'the html has %s="%s" but the json has no control %s' % (a, n, n))
    for c in cs:
        t, n, label = c['t'], c.get('n'), nm.get(c.get('n'))
        if kind == 'tall' and c.get('side') not in ('l', 'c', 'r'): bad('integrity', '%s has no side l/c/r' % label)
        attrs = ATTRS.get(t, ['data-c'])
        if not any(re.search(r'\b%s="%s"' % (a, n), html) for a in attrs): bad('integrity', '%s (n %s) has no %s element in the html' % (label, n, ' or '.join(attrs)))
        elif isinstance(n, int):
            # the html's side (upright) and a pill's turn must be the json's
            tags = tags_of(html, c)
            if t == 'pill':
                wraps = [w for w in (pill_wrapper(html, p) for p, _ in tags) if w]
                if not wraps: bad('integrity', 'pill %s has no wrapper div in the html' % label)
                for w in wraps[:1]:
                    if abs(turn_of(w) - (c.get('angle') or 0)) > .5: bad('integrity', 'pill %s is turned %g in the html, %g in the json' % (label, turn_of(w), c.get('angle') or 0))
                place = wraps[:1]
            else: place = [g for _, g in tags]
            if kind == 'tall' and c.get('side') in ('l', 'c', 'r'):
                sides = sorted({side_of(g) for g in place} - {None})
                if sides and sides != [c['side']]: bad('integrity', '%s is side %s in the json, %s in the html' % (label, c['side'], '/'.join(sides)))
        if t not in MIN: bad('integrity', '%s has an unknown type %r' % (label, t)); continue
        sends = []
        if t == 'dpad':
            if not (isinstance(c.get('idx'), list) and len(c['idx']) == 4): bad('integrity', 'D-pad %s idx is not 4 values: %r' % (label, c.get('idx')))
            else: sends += c['idx']
        elif t == 'stick':
            if c.get('axes') not in ([0, 1], [2, 3]): bad('integrity', 'stick %s axes %r, not [0,1] or [2,3]' % (label, c.get('axes')))
            if c.get('click') is not None: sends.append(c['click'])
            if c.get('digital'): sends += c.get('idx') or [12, 13, 14, 15]
        else: sends.append(c.get('idx'))
        for v in sends:
            if isinstance(v, bool) or v is None: bad('integrity', '%s sends nothing (%r)' % (label, v)); continue
            if isinstance(v, int):
                if v < 0: bad('integrity', '%s sends button %d' % (label, v))
                elif v >= env['buttons']: bad('integrity', '%s sends button %d, which the app drops (StreamInput.java: BUTTONS = %d)' % (label, v, env['buttons']))
                continue
            if not isinstance(v, str): bad('integrity', '%s sends %r' % (label, v)); continue
            if v.startswith('key:'):
                k = v[4:]
                if not env['java_ok'](k): bad('integrity', '%s sends key "%s", which StreamInput.keysym does not know' % (label, k))
                if not env['phone_ok'](k): bad('integrity', '%s sends key "%s", which phone.html KEYSYM/keysym does not know' % (label, k))
            elif v.startswith('mouse:'):
                if v[6:] not in ('1', '2', '3', '4', '5'): bad('integrity', '%s sends %s (mouse buttons are 1..5)' % (label, v))
            elif v == 'pointer':
                if t != 'trackpad': bad('integrity', '%s sends "pointer" but is not a mouse pad' % label)
            elif not re.fullmatch(r'a[0-3][+-]', v): bad('integrity', '%s sends %r, not a known kind' % (label, v))

    # stage and size
    for c in cs:
        t = c['t']
        if t not in MIN: continue
        if t == 'kidney':
            pts = [p for p in grid(draw_box(c), W, H) if drawn(c, *p)] or [(c['cx'], c['cy'])]
            bx = (min(p[0] for p in pts), min(p[1] for p in pts), max(p[0] for p in pts), max(p[1] for p in pts))
        else: bx = draw_box(c)
        lim = (EDGE, EDGE, W - EDGE, H - EDGE) if kind == 'tall' else SAFE
        if bx[0] < lim[0] or bx[1] < lim[1] or bx[2] > lim[2] or bx[3] > lim[3]:
            bad('stage', '%s reaches %s, outside %s' % (nm[c['n']], [round(v) for v in bx], list(lim)), nm[c['n']])
        if kind == 'tall':
            m = MIN[t]
            if t == 'btn' and c.get('shape') != 'pad' and min(c['d'], c['h']) < m: bad('size', 'button %s is %d (least %d)' % (nm[c['n']], min(c['d'], c['h']), m))
            if t == 'dpad' and c['s'] < m: bad('size', 'D-pad %s is %d (least %d)' % (nm[c['n']], c['s'], m))
            if t == 'stick' and c['B'] < m: bad('size', 'stick %s is %d (least %d)' % (nm[c['n']], c['B'], m))
            if t == 'kidney' and c['w'] < m: bad('size', '%s is %d wide (least %d)' % (nm[c['n']], c['w'], m))
            if t in ('key', 'pill', 'shoulder', 'trackpad') and (c['w'] < m[0] or c['h'] < m[1]): bad('size', '%s %s is %d x %d (least %d x %d)' % (t, nm[c['n']], c['w'], c['h'], m[0], m[1]))
        else:
            m = WIDE_MIN.get(t)
            if t == 'btn' and c.get('shape') != 'pad' and min(c['d'], c['h']) < m: bad('size', 'button %s is %d (least %d)' % (nm[c['n']], min(c['d'], c['h']), m))
            elif t in ('key', 'pill') and (c['w'] < m[0] or c['h'] < m[1]): bad('size', '%s %s is %g x %g (least %d x %d)' % (t, nm[c['n']], c['w'], c['h'], m[0], m[1]))
            else:   # informational only: below the upright minimum
                u = MIN[t]
                if t == 'dpad' and c['s'] < u: info.append('D-pad %d' % c['s'])
                if t == 'stick' and c['B'] < u: info.append('stick %s %d' % (nm[c['n']], c['B']))
                if t in ('shoulder', 'trackpad') and (c['w'] < u[0] or c['h'] < u[1]): info.append('%s %s %gx%g' % (t, nm[c['n']], c['w'], c['h']))

    # gap
    pairs = set()
    if kind == 'tall':
        boxes = [draw_box(c, GAP / 2) for c in cs]
        for i in range(len(cs)):
            for j in range(i + 1, len(cs)):
                if not meets(boxes[i], boxes[j]): continue
                both = (max(boxes[i][0], boxes[j][0]), max(boxes[i][1], boxes[j][1]), min(boxes[i][2], boxes[j][2]), min(boxes[i][3], boxes[j][3]))
                if any(drawn(cs[i], x, y, GAP / 2) and drawn(cs[j], x, y, GAP / 2) for x, y in grid(both, W, H)): pairs.add((i, j))
        gap_text = 'closer than %d' % GAP
    else:
        boxes = [gen_box(c) for c in cs]
        for i in range(len(cs)):
            for j in range(i + 1, len(cs)):
                a, b = boxes[i], boxes[j]
                if a[0] < b[2] - BOX_OVERLAP and b[0] < a[2] - BOX_OVERLAP and a[1] < b[3] - BOX_OVERLAP and b[1] < a[3] - BOX_OVERLAP: pairs.add((i, j))
        gap_text = 'have boxes overlapping by more than %d' % BOX_OVERLAP
    for i, j in sorted(pairs):
        a, b = nm[cs[i]['n']], nm[cs[j]['n']]
        bad('gap', '%s and %s %s' % (a, b, gap_text), a, b)

    # touch: every grid point of a drawing must press that control
    hits = {}
    tb = [touch_box(c) for c in cs]
    def hit_at(x, y):
        k = (x, y)
        if k not in hits:
            hits[k] = hit([c for c, b in zip(cs, tb) if b[0] <= x <= b[2] and b[1] <= y <= b[3]], x, y)
        return hits[k]
    stolen, dead = {}, {}
    for c in cs:
        for x, y in grid(draw_box(c), W, H):
            if not drawn(c, x, y): continue
            h = hit_at(x, y)
            if h is c: continue
            if c['t'] == 'pill' and c.get('angle') and h is None and score(c, x, y) is None:
                dead[nm[c['n']]] = dead.get(nm[c['n']], 0) + 1; continue
            k = (nm[c['n']], nm[h['n']] if h else 'nothing'); stolen[k] = stolen.get(k, 0) + 1
    for (a, b), n in sorted(stolen.items()): bad('touch', '%d points of %s press %s' % (n, a, b), a, b)
    for a, n in sorted(dead.items()): warns.append('dead corner: %d points of the turned pill %s are drawn outside its touch area and press nothing' % (n, a))

    # numbers for -v: how much of its own touch area each control keeps
    least, least_ctl = 1.0, ''
    if env['verbose']:
        for c in cs:
            if c['t'] == 'stick': continue
            area = own = 0
            for x, y in grid(tb[cs.index(c)], W, H):
                if score(c, x, y) is None: continue
                area += 1
                if hit_at(x, y) is c: own += 1
            if area and (not least_ctl or own / area < least): least, least_ctl = own / area, nm[c['n']]
    btns = [min(c['d'], c['h']) for c in cs if c['t'] == 'btn' and c.get('shape') != 'pad']
    numbers = {'h': H, 'controls': len(cs), 'smallest_button': min(btns) if btns else 0,
               'dpad': [c['s'] for c in cs if c['t'] == 'dpad'], 'stick': [c['B'] for c in cs if c['t'] == 'stick'],
               'least_own': least, 'least_own_ctl': least_ctl, 'info': info}
    return probs, warns, numbers

# ---- --map ----------------------------------------------------------------------------------------------
STD = {0: 'south (Xbox A)', 1: 'east (Xbox B)', 2: 'west (Xbox X)', 3: 'north (Xbox Y)', 4: 'LB', 5: 'RB', 6: 'LT', 7: 'RT',
       8: 'Select/Back', 9: 'Start', 10: 'left stick click', 11: 'right stick click', 12: 'D-pad up', 13: 'D-pad down',
       14: 'D-pad left', 15: 'D-pad right', 16: "Home (opens the app's game menu, never sent to the game)", 17: 'extra (dropped by the app)'}
RETRO = {0: 'B', 1: 'A', 2: 'Y', 3: 'X', 4: 'L', 5: 'R', 6: 'L2', 7: 'R2', 8: 'Select', 9: 'Start', 10: 'L3', 11: 'R3',
         12: 'D-pad up', 13: 'D-pad down', 14: 'D-pad left', 15: 'D-pad right'}
AXIS = {0: ('left stick', 'left', 'right'), 1: ('left stick', 'up', 'down'), 2: ('right stick', 'left', 'right'), 3: ('right stick', 'up', 'down')}
MOUSE = {'1': 'left', '2': 'middle', '3': 'right', '4': 'wheel up', '5': 'wheel down'}
def says(v):
    if isinstance(v, int): return 'button %d = %s / RetroPad %s' % (v, STD.get(v, '?'), RETRO.get(v, 'none'))
    if isinstance(v, str) and re.fullmatch(r'a[0-3][+-]', v):
        st, neg, pos = AXIS[int(v[1])]
        return 'axis %s%s = %s %s / RetroPad %s %s' % (v[1], v[2], st, neg if v[2] == '-' else pos, st.replace('stick', 'analog'), neg if v[2] == '-' else pos)
    if isinstance(v, str) and v.startswith('key:'): return 'keyboard key "%s"' % v[4:]
    if isinstance(v, str) and v.startswith('mouse:'): return 'mouse %s button' % MOUSE.get(v[6:], v[6:])
    if v == 'pointer': return 'mouse movement (drag), tap = left click'
    return repr(v)
def sends_text(c):
    t = c['t']
    if t == 'dpad':
        return '; '.join('%s: %s' % (d, says(v)) for d, v in zip(('up', 'down', 'left', 'right'), c['idx']))
    if t == 'stick':
        s = ('%s as a D-pad: ' % ('left stick' if c['axes'] == [0, 1] else 'right stick') + ', '.join(says(v) for v in (c.get('idx') or [12, 13, 14, 15]))) if c.get('digital') \
            else 'axes %s = %s' % (c['axes'], 'left stick / RetroPad left analog' if c['axes'] == [0, 1] else 'right stick / RetroPad right analog')
        if c.get('click') is not None: s += '; quick tap: ' + says(c['click'])
        return s
    return says(c['idx'])
def gen_notes(fam):
    if not os.path.exists(GEN): return None
    lines = open(GEN, encoding='utf-8').read().split('\n')
    for i, ln in enumerate(lines):
        if re.match(r"b = board\('%s'," % re.escape(fam), ln):
            out, j = [], i - 1
            while j >= 0 and lines[j].startswith('#'):
                if not re.search(r'-{5,}\s*$', lines[j]): out.insert(0, lines[j])
                j -= 1
            return out
    return []
def show_map(assets, fam, kind):
    files = face_files(assets)
    if fam not in files or files[fam][kind] != {'json', 'html'}:
        print('no %s face for %s in %s (names are case-sensitive)' % ('upright' if kind == 'tall' else 'sideways', fam, assets)); return 2
    face, html = load(assets, fam, kind)
    other, _ = load(assets, fam, 'tall' if kind == 'wide' else 'wide')
    aria = html_labels(html); nm = names(face['controls'], aria)
    slugs = sorted(s for s, f in json.load(open(os.path.join(assets, 'pad_index.json'), encoding='utf-8')).items() if f == fam)
    none = '(none listed: the fallback for every console not in pad_index.json)' if fam == 'Default' else '(no console uses it)'
    print('%s (%s face, "%s"): consoles %s' % (fam, 'upright' if kind == 'tall' else 'sideways', face.get('name'), ', '.join(slugs) or none))
    used = set()
    for c in face['controls']:
        twin = ''
        if other is not None:
            for o in other['controls']:
                if o['n'] not in used and sig(o) == sig(c):
                    used.add(o['n']); twin = '  [%s n%d%s]' % ('upright' if kind == 'wide' else 'sideways', o['n'], (' side ' + o['side']) if o.get('side') else ''); break
        side = ('  side ' + c['side']) if c.get('side') else ''
        print('  n%-2d %-14s %-9s %s%s%s' % (c['n'], nm[c['n']], c['t'], sends_text(c), side, twin))
    def with_idx(v): return [nm[c['n']] for c in face['controls'] if c.get('idx') == v] or ['(none)']
    print('  TV menus: OK = idx 0 = %s; Back = idx 1 = %s' % (', '.join(with_idx(0)), ', '.join(with_idx(1))))
    print('  RetroPad names hold for RetroArch cores; other emulators (Dolphin, Azahar, Cemu, PCSX2 ...) map the Xbox-style pad their own way.')
    notes = gen_notes(fam)
    if notes:
        print('  generator notes (design/pads/gen_pads.py):')
        for ln in notes: print('    ' + ln)
    return 0

# ---- main -----------------------------------------------------------------------------------------------
def main():
    for s in (sys.stdout, sys.stderr):
        try: s.reconfigure(encoding='utf-8')
        except Exception: pass
    args = sys.argv[1:]
    usage = 'usage: python tests/pads/check_faces.py [-v] [--family F] [--set wide|tall|both] [--assets DIR] | --map F [--set wide|tall]'
    if '-h' in args or '--help' in args: print(usage); return 0
    vals, i = {}, 0
    while i < len(args):                                  # anything unknown stops the run rather than being ignored
        a = args[i]
        if a == '-v': vals[a] = True; i += 1
        elif a in ('--family', '--set', '--assets', '--map'):
            if i + 1 >= len(args): print('%s needs a value' % a); return 2
            vals[a] = args[i + 1]; i += 2
        else: print('unknown argument %r\n%s' % (a, usage)); return 2
    def opt(flag, default=None): return vals.get(flag, default)
    verbose = '-v' in vals
    assets = os.path.abspath(opt('--assets', os.path.join(ROOT, 'app', 'assets')))
    which = opt('--set', 'both')
    if which not in ('wide', 'tall', 'both'): print('--set is wide, tall or both'); return 2
    if opt('--map'): return show_map(assets, opt('--map'), 'tall' if which == 'tall' else 'wide')
    only = opt('--family')

    t0 = time.time()
    java_ok, phone_ok = key_tables(assets)
    env = {'verbose': verbose, 'java_ok': java_ok, 'phone_ok': phone_ok, 'buttons': buttons_limit()}
    files = face_files(assets)
    wide = {f for f, k in files.items() if k['wide'] == {'json', 'html'}}     # complete faces only
    tall = {f for f, k in files.items() if k['tall'] == {'json', 'html'}}
    fams = sorted(files)
    if only:
        if only not in fams: print('no family %s in %s' % (only, assets)); return 2
        fams = [only]
    fails, faces, known, warns, stale = 0, 0, [], [], []

    # index and families (always, cheap)
    general = []
    for f in fams:
        for kind in ('wide', 'tall'):
            got = files[f][kind]
            if len(got) == 1:
                general.append('pad_%s%s.%s is there but pad_%s%s.%s is missing' % (f, '_tall' if kind == 'tall' else '', next(iter(got)),
                                                                                f, '_tall' if kind == 'tall' else '', ({'json', 'html'} - got).pop()))
    index =json.load(open(os.path.join(assets, 'pad_index.json'), encoding='utf-8'))
    for slug, f in sorted(index.items()):
        if f not in wide or f not in tall: general.append('pad_index.json: %s -> %s, which lacks %s' % (slug, f, ' and '.join(k for k, s in (('a sideways face', wide), ('an upright face', tall)) if f not in s)))
    if 'Default' not in wide or 'Default' not in tall: general.append('Default (the fallback) lacks a face')
    for f in sorted(wide ^ tall): general.append('%s has only a%s face' % (f, ' sideways' if f in wide else 'n upright'))
    for f in sorted((wide | tall) - set(index.values()) - {'Default'}): warns.append('%s is not used by any console in pad_index.json' % f)
    if general:
        fails += len(general); print('faces and index  %d problem(s)' % len(general))
        for g in general: print('    integrity: ' + g)

    seen_known = set()
    for fam in fams:
        w_face, w_html = load(assets, fam, 'wide'); t_face, t_html = load(assets, fam, 'tall')
        for kind, face, html, other in (('wide', w_face, w_html, (t_face, t_html)), ('tall', t_face, t_html, (w_face, w_html))):
            if other[0] is None: other = None
            if face is None or which not in (kind, 'both'): continue
            faces += 1
            probs, fw, num = check_face(fam, kind, face, html, other if which == 'both' else None, env)
            real = []
            for check, a, b, text in probs:
                k = (fam, kind, check, a, b) if (fam, kind, check, a, b) in KNOWN else (fam, kind, check, b, a)
                if check == 'gap' and k in KNOWN: known.append('%s %s %s: %s -- %s' % (fam, 'sideways' if kind == 'wide' else 'upright', check, text, KNOWN[k])); seen_known.add(k)
                else: real.append(check + ': ' + text)
            warns += ['%s %s %s' % (fam, 'sideways' if kind == 'wide' else 'upright', w) for w in fw]
            label = '%s %s' % (fam, 'sideways' if kind == 'wide' else 'upright')
            if real:
                fails += len(real); print('%-24s %d problem(s)' % (label, len(real)))
                for r in real: print('    ' + r)
            if verbose:
                print('%-24s h %d · %d controls · smallest button %d · D-pad %s · stick %s%s%s' % (
                    label, num['h'], num['controls'], num['smallest_button'], num['dpad'] or '-', num['stick'] or '-',
                    ' · least of its own touch area a control keeps: %d%% (%s)' % (num['least_own'] * 100, num['least_own_ctl']) if num['least_own_ctl'] else '',
                    (' · below the upright minimums (info only): ' + ', '.join(num['info'])) if num['info'] else ''))
    for k in KNOWN:
        if k not in seen_known and k[0] in fams and which in (k[1], 'both'): stale.append('KNOWN entry no longer seen: %s %s %s %s / %s' % k)
    warns += stale

    if known:
        print('KNOWN (deliberate, not failed):')
        for k in known: print('    ' + k)
    if warns:
        print('warnings (never fail):')
        for w in warns: print('    ' + w)
    print('%d families, %d faces checked in %.0f s: %d failure(s), %d known, %d warning(s)' % (len(fams), faces, time.time() - t0, fails, len(known), len(warns)))
    return 1 if fails else 0

if __name__ == '__main__':
    sys.exit(main())
