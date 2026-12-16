# Checks every upright face in out/ against the sideways face of the same family (app/assets, read only).
#
#   python check_tall.py           -> one line per family that has a problem, then a summary; exit 1 on a problem
#   python check_tall.py -v        -> also the numbers per family
#
# What it proves, per family:
#   same      the same controls as the sideways face: type, what it sends (idx, axes, click), label, colour
#   stage     every drawing stays 6 units inside the 390 x h stage
#   size      thumb sizes: button >= 44, D-pad >= 130, stick >= 100, key >= 44 x 40, pill >= 56 x 28,
#             shoulder >= 72 x 40, mouse pad >= 200 x 100
#   gap       at least 4 units between any two drawings
#   touch     with phone.html's own touch rules (a port of score() and hit()): every point of a control's
#             drawing presses that control and nothing else. Touch areas are larger than the drawings and may
#             meet between two controls (the page gives the point to the nearer one), but none reaches into
#             another control's drawing.
# And on what is drawn (out/_ink.json: every socket, ring, collar, cap, caption, printed word, engraving and plate,
# as gen_tall.py drew it; review 2026-12-13 N4, S7, N5, A2, C4, X9):
#   inset     everything drawn, captions and plates too, keeps INSET (12) from all four edges of the stage
#   drawn     two controls' drawings keep 6 apart (a caption 10), as gen_pads Board.check does sideways; a printed
#             label sits clearly nearer its own control than any other; no plate's edge runs through a control
#   span      a piece that spans both hands (a plate, a band) keeps even gutters left and right at 820 wide,
#             at every Spread (PadTouch.place, run from app/assets/pad_touch.js)
#   keypad    the digits 1 to 9 of each keypad read in order, left to right and row by row
#   rows      a row of like pieces (buttons, pills, keys; not shoulders, which part with the hands) spaced evenly as drawn stays evenly spaced (within 2) at 360, 390 and 412 wide
#             under Auto, when each hand's pieces have moved
# The Switch face is frozen (its controls never move): its inset and drawn findings are listed as known, not failed.
# It cannot prove thumb feel. That needs the real phone.
import json, os, sys, math, glob, re, subprocess

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out')
ASSETS = os.path.join(HERE, '..', '..', '..', 'app', 'assets')
V = '-v' in sys.argv
MIN = {'btn': 44, 'dpad': 130, 'stick': 100, 'key': (44, 40), 'pill': (56, 28), 'shoulder': (72, 40), 'trackpad': (200, 100), 'kidney': 36}
EDGE, GAP, STEP = 6, 4, 2
INSET, INK_GAP, TEXT_GAP, PLATE_GAP, ROW_EVEN = 12, 6, 6, 4, 2
INSET_SIDE = 14   # from the left, right and bottom edges (gen_tall SIDE, review round 2: a phone in a case)
FROZEN = {'Switch'}   # never moved or resized (Michael): what it breaks of the drawn rules is reported, not failed

# ---- phone.html's rules -------------------------------------------------------------------------------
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
def hit(cs, x, y):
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

# ---- the drawing of a control ----------------------------------------------------------------------------
def drawn(c, x, y, g=0):
    t = c['t']
    if t == 'btn':
        if c.get('shape') in ('pad', 'square'):                       # a square with 14-unit round corners
            ax, ay, r = abs(x - c['x']) - (c['d'] / 2 - 14), abs(y - c['y']) - (c['h'] / 2 - 14), 14 + g
            return ax <= r and ay <= r and (ax <= 0 or ay <= 0 or math.hypot(ax, ay) <= r)
        return math.hypot(x - c['x'], y - c['y']) <= max(c['d'], c['h']) / 2 + g
    if t in ('pill', 'key', 'shoulder', 'trackpad'): return abs(x - c['x']) <= c['w'] / 2 + g and abs(y - c['y']) <= c['h'] / 2 + g
    if t == 'dpad': return math.hypot(x - c['x'], y - c['y']) <= c['s'] / 2 + g          # the whole disc: diagonals live in the corners
    if t == 'stick':
        if c.get('style') == 'arcade': return max(abs(x - c['x']), abs(y - c['y'])) <= c['B'] / 2 + g and abs(x - c['x']) + abs(y - c['y']) <= c['B'] * .71 + g * 1.4
        return math.hypot(x - c['x'], y - c['y']) <= c['B'] / 2 + g
    if t == 'kidney':
        r = math.hypot(x - c['cx'], y - c['cy']); a = math.degrees(math.atan2(y - c['cy'], x - c['cx']))
        da = abs(((a - c['mid']) % 360 + 540) % 360 - 180)
        # the page's rule ends 12 degrees past the arc, the round ends are drawn about 15 past it: the last
        # 3 degrees of each tip press nothing, on the sideways face too. Counted here as far as the rule goes.
        return abs(r - c['r']) <= c['w'] / 2 + g and da <= c['span'] / 2 + 12 + math.degrees(g / c['r'])
def box(c):
    t = c['t']
    if t == 'btn': return (c['x'] - c['d'] / 2, c['y'] - c['h'] / 2, c['x'] + c['d'] / 2, c['y'] + c['h'] / 2)
    if t in ('pill', 'key', 'shoulder', 'trackpad'): return (c['x'] - c['w'] / 2, c['y'] - c['h'] / 2, c['x'] + c['w'] / 2, c['y'] + c['h'] / 2)
    if t == 'dpad': return (c['x'] - c['s'] / 2, c['y'] - c['s'] / 2, c['x'] + c['s'] / 2, c['y'] + c['s'] / 2)
    if t == 'stick': return (c['x'] - c['B'] / 2, c['y'] - c['B'] / 2, c['x'] + c['B'] / 2, c['y'] + c['B'] / 2)
    R = c['r'] + c['w'] / 2
    return (c['cx'] - R, c['cy'] - R, c['cx'] + R, c['cy'] + R)                             # loose; drawn() is exact
def name(c): return c.get('label') or c.get('sym') or (c['t'] + ('2' if c.get('axes') == [2, 3] else ''))

def sig(c):
    keep = ('t', 'idx', 'label', 'sym', 'color', 'cap', 'axes', 'click', 'gate', 'style', 'digital', 'trigger', 'shape')
    return json.dumps({k: c[k] for k in keep if k in c}, sort_keys=True, ensure_ascii=False)

def check(fam):
    tall = json.load(open(os.path.join(OUT, 'pad_%s_tall.json' % fam), encoding='utf-8'))
    wide = json.load(open(os.path.join(ASSETS, 'pad_%s.json' % fam), encoding='utf-8'))
    cs, W, H, bad = tall['controls'], tall['w'], tall['h'], []
    # same controls
    a, b = sorted(sig(c) for c in wide['controls']), sorted(sig(c) for c in cs)
    if a != b:
        for s in set(a) - set(b): bad.append('same: missing or changed ' + s)
        for s in set(b) - set(a): bad.append('same: not on the sideways face ' + s)
        if len(a) != len(b): bad.append('same: %d controls sideways, %d upright' % (len(a), len(b)))
    if tall['shell'] != wide['shell']: bad.append('same: shell colour differs')
    # stage and sizes
    for c in cs:
        t = c['t']
        if t == 'kidney':
            pts = [(x, y) for x in range(0, W + 1, STEP) for y in range(0, H + 1, STEP) if drawn(c, x, y)]
            bx = (min(p[0] for p in pts), min(p[1] for p in pts), max(p[0] for p in pts), max(p[1] for p in pts))
        else: bx = box(c)
        if bx[0] < EDGE or bx[1] < EDGE or bx[2] > W - EDGE or bx[3] > H - EDGE: bad.append('stage: %s reaches %s' % (name(c), [round(v) for v in bx]))
        m = MIN[t]
        if t == 'btn' and c.get('shape') != 'pad' and min(c['d'], c['h']) < m: bad.append('size: button %s is %d' % (name(c), min(c['d'], c['h'])))
        if t == 'dpad' and c['s'] < m: bad.append('size: D-pad is %d' % c['s'])
        if t == 'stick' and c['B'] < m: bad.append('size: stick is %d' % c['B'])
        if t == 'kidney' and c['w'] < m: bad.append('size: %s is %d wide' % (name(c), c['w']))
        if t in ('key', 'pill', 'shoulder', 'trackpad') and (c['w'] < m[0] or c['h'] < m[1]): bad.append('size: %s %s is %d x %d' % (t, name(c), c['w'], c['h']))
    # gaps and touch, on a grid
    over, stolen, own, area = set(), {}, {}, {}
    for xi in range(0, W + 1, STEP):
        for yi in range(0, H + 1, STEP):
            ins = [c for c in cs if drawn(c, xi, yi, GAP / 2)]
            if len(ins) > 1:
                for i in range(len(ins)):
                    for j in range(i + 1, len(ins)): over.add((name(ins[i]), name(ins[j])))
            h = None
            for c in cs:
                if drawn(c, xi, yi):
                    h = h or hit(cs, xi, yi)
                    if h is not c: stolen[(name(c), name(h) if h else 'nothing')] = stolen.get((name(c), name(h) if h else 'nothing'), 0) + 1
                if c['t'] != 'stick' and score(c, xi, yi) is not None:
                    area[c['n']] = area.get(c['n'], 0) + 1
                    h = h or hit(cs, xi, yi)
                    if h is c: own[c['n']] = own.get(c['n'], 0) + 1
    for p in sorted(over): bad.append('gap: %s and %s are closer than %d' % (p[0], p[1], GAP))
    for (a_, b_), n in sorted(stolen.items()): bad.append('touch: %d points of %s press %s' % (n, a_, b_))
    share = min((own.get(n, 0) / area[n], n) for n in area) if area else (1, 0)
    smallest = min([min(c['d'], c['h']) for c in cs if c['t'] == 'btn' and c.get('shape') != 'pad'] or [0])
    return bad, {'h': H, 'controls': len(cs), 'smallest_button': smallest,
                 'dpad': [c['s'] for c in cs if c['t'] == 'dpad'], 'stick': [c['B'] for c in cs if c['t'] == 'stick'],
                 'least_own': round(share[0], 2), 'least_own_ctl': name([c for c in cs if c['n'] == share[1]][0]) if area else ''}

# ---- what is drawn: the same geometry as gen_pads.py (ink_gap, _outline, plate_sdf) --------------------------
def _corners(d):
    a = math.radians(d['ang']); c, s = math.cos(a), math.sin(a)
    return [(d['cx'] + x * c - y * s, d['cy'] + x * s + y * c) for x, y in ((-d['hw'], -d['hh']), (d['hw'], -d['hh']), (d['hw'], d['hh']), (-d['hw'], d['hh']))]
def _pseg(p, a, b):
    ax, ay = b[0] - a[0], b[1] - a[1]; L = ax * ax + ay * ay
    t = 0 if L == 0 else max(0, min(1, ((p[0] - a[0]) * ax + (p[1] - a[1]) * ay) / L))
    return math.hypot(p[0] - a[0] - t * ax, p[1] - a[1] - t * ay)
def _cross(o, a, b): return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])
def _inside(p, P):
    s = [_cross(P[i], P[(i + 1) % 4], p) for i in range(4)]
    return all(v >= 0 for v in s) or all(v <= 0 for v in s)
def _segx(a, b, c, d):
    d1, d2, d3, d4 = _cross(c, d, a), _cross(c, d, b), _cross(a, b, c), _cross(a, b, d)
    return ((d1 > 0) != (d2 > 0)) and ((d3 > 0) != (d4 > 0))
def ink_gap(a, b):
    P, Q = _corners(a), _corners(b)
    areaP, areaQ = a['hw'] * a['hh'] > 0, b['hw'] * b['hh'] > 0
    if (areaQ and any(_inside(p, Q) for p in P)) or (areaP and any(_inside(q, P) for q in Q)) or any(_segx(P[i], P[(i + 1) % 4], Q[j], Q[(j + 1) % 4]) for i in range(4) for j in range(4)):
        d = 0.
    else:
        d = min(min(_pseg(p, Q[j], Q[(j + 1) % 4]) for p in P for j in range(4)), min(_pseg(q, P[i], P[(i + 1) % 4]) for q in Q for i in range(4)))
    return d - a['r'] - b['r']
def outline(d, n=24):
    a = math.radians(d['ang']); c, s = math.cos(a), math.sin(a); out = []
    for i in range(n):
        t = 2 * math.pi * i / n; ux, uy = math.cos(t), math.sin(t)
        x, y = math.copysign(d['hw'], ux) + d['r'] * ux, math.copysign(d['hh'], uy) + d['r'] * uy
        out.append((d['cx'] + x * c - y * s, d['cy'] + x * s + y * c))
    return out
def plate_sdf(p, pl):
    a = math.radians(-pl['ang']); dx, dy = p[0] - pl['cx'], p[1] - pl['cy']
    lx, ly = abs(dx * math.cos(a) - dy * math.sin(a)), abs(dx * math.sin(a) + dy * math.cos(a))
    r = min(pl['r'], pl['w'] / 2, pl['h'] / 2); qx, qy = lx - (pl['w'] / 2 - r), ly - (pl['h'] / 2 - r)
    return math.hypot(max(qx, 0), max(qy, 0)) + min(max(qx, qy), 0) - r
def plate_shape(pl):
    r = min(pl['r'], pl['w'] / 2, pl['h'] / 2)
    return dict(kind='plate', own='plate', cx=pl['cx'], cy=pl['cy'], hw=pl['w'] / 2 - r, hh=pl['h'] / 2 - r, r=r, ang=pl['ang'])

def drawn_check(tall, ink):
    # the inset, the gaps and the labels, on what is drawn (out/_ink.json)
    cs, W, H, bad = tall['controls'], tall['w'], tall['h'], []
    D, plates = ink['drawn'], ink['plates']
    def nm(o):
        c = next(c for c in cs if c['n'] == o)
        return name(c)
    def what(d): return nm(d['own']) if isinstance(d['own'], int) else '"%s"' % d['s'] if 's' in d else 'a plate' if d['own'] == 'plate' else 'a printed detail'
    for d in D + [plate_shape(p) for p in plates]:
        pts = outline(d)
        l, r, t, b = min(p[0] for p in pts), max(p[0] for p in pts), min(p[1] for p in pts), max(p[1] for p in pts)
        if t < INSET - .05 or min(l, W - r, H - b) < INSET_SIDE - .05:
            bad.append('inset: %s (%s) is drawn at %s, inside %d of the edges' % (what(d), d['kind'], [round(l), round(t), round(r), round(b)], INSET))
    ctl = [d for d in D if isinstance(d['own'], int)]
    t_of = {c['n']: c['t'] for c in cs}
    seen = {}
    for i, a in enumerate(ctl):
        for b in ctl[i + 1:]:
            if a['own'] == b['own'] or (t_of[a['own']] == 'key' and t_of[b['own']] == 'key' and 'sock' not in (a['kind'], b['kind'])): continue
            need = TEXT_GAP + 4 if 'cap-text' in (a['kind'], b['kind']) else INK_GAP
            g = ink_gap(a, b)
            if g < need - .05:
                k = (min(a['own'], b['own']), max(a['own'], b['own']))
                if k not in seen or g < seen[k][0]: seen[k] = (g, need, a, b)
    for (g, need, a, b) in seen.values():
        bad.append('drawn: %s (%s) and %s (%s) are %.1f apart, least %d' % (nm(a['own']), a['kind'], nm(b['own']), b['kind'], g, need))
    for t in D:
        if t['kind'] not in ('text', 'deco') or 's' not in t: continue
        gs = {}
        for c in ctl: gs[c['own']] = min(gs.get(c['own'], 1e9), ink_gap(t, c))
        r = sorted(gs.items(), key=lambda kv: kv[1])
        if not r: continue
        if t['kind'] == 'deco':
            if r[0][1] < TEXT_GAP: bad.append('drawn: "%s" is %.1f from %s, least %d' % (t['s'], r[0][1], nm(r[0][0]), TEXT_GAP))
        elif len(r) > 1 and (r[1][1] < TEXT_GAP + 4 or r[1][1] < r[0][1] + 4):
            bad.append('drawn: "%s" is %.1f from %s, its own (%s) %.1f: whose is it?' % (t['s'], r[1][1], nm(r[1][0]), nm(r[0][0]), r[0][1]))
    for t in D:
        if t['own'] != 'deco' or 's' in t: continue
        gs = [(ink_gap(t, c), c) for c in ctl]
        if any(g < -10 for g, c in gs): continue
        for g, c in gs:
            if g < TEXT_GAP - .05: bad.append('drawn: a %dx%d detail at %d,%d is %.1f from %s, least %d' % (2 * (t['hw'] + t['r']), 2 * (t['hh'] + t['r']), t['cx'], t['cy'], g, nm(c['own']), TEXT_GAP)); break
    for pl in plates:
        for d in ctl:
            sd = [plate_sdf(p, pl) for p in outline(d)]
            if min(sd) < PLATE_GAP and max(sd) > -PLATE_GAP:
                bad.append('drawn: the %dx%d plate at %d,%d runs through %s (%s)' % (pl['w'], pl['h'], pl['cx'], pl['cy'], nm(d['own']), d['kind'])); break
    return sorted(set(bad))

# ---- each hand's move, from the app's own rule (app/assets/pad_touch.js PadTouch.place, run in node) ------------
PLACE_JS = r"""
const fs = require('fs'), vm = require('vm'), path = require('path');
const win = {}; vm.runInNewContext(fs.readFileSync(path.join(process.argv[1], 'pad_touch.js'), 'utf8'), { window: win, Math, Infinity, document: {} });
const q = JSON.parse(fs.readFileSync(0, 'utf8')), out = {};
for (const f in q.maps) {
  const map = q.maps[f]; out[f] = {};
  for (const W of q.widths) for (const sp of q.spreads) {
    const scale = Math.min(W / map.w, 1.12);   // as reach.mjs: the width's scale, at most the app's largest
    const p = win.PadTouch.place(map, W, { w: map.w, h: map.h, tall: true, scale, spread: sp });
    out[f][W + ' ' + sp] = { sh: p.sh, extra: p.extra, s: p.s };
  }
}
process.stdout.write(JSON.stringify(out));
"""
def places(maps, widths, spreads):
    r = subprocess.run(['node', '-e', PLACE_JS, os.path.abspath(ASSETS)], input=json.dumps({'maps': maps, 'widths': widths, 'spreads': spreads}),
                       capture_output=True, text=True, encoding='utf-8')
    if r.returncode: raise SystemExit('node (PadTouch.place): ' + r.stderr[-800:])
    return json.loads(r.stdout)

TAG = re.compile(r'<[a-z]+ [^>]*style="([^"]*)"')
VARS = {'--tl': 'l', '--tc': 'c', '--tr': 'r'}
def css_len(v, sh):
    # "12px", "calc(12px + var(--tl, 0px))", "calc(374px + var(--tr, 0px) - var(--tl, 0px))" -> design px with sh
    m = re.match(r'(?:calc\()?(-?[\d.]+)px(.*)', v.strip())
    n = float(m.group(1))
    for sign, var in re.findall(r'([+-]) var\((--t[lcr]), 0px\)', m.group(2)): n += (1 if sign == '+' else -1) * sh[VARS[var]]
    return n
def span_check(fam, tall, pl):
    # a piece whose width follows the hands (it spans both) keeps even gutters at 820 wide, at every Spread
    html = open(os.path.join(OUT, 'pad_%s_tall.html' % fam), encoding='utf-8').read()
    bad = []
    for m in TAG.finditer(html):
        st = dict(kv.split(': ', 1) for kv in (x.strip() for x in m.group(1).split(';')) if ': ' in kv)
        if 'var(--t' not in st.get('width', '') or 'left' not in st: continue
        for sp in range(4):
            p = pl['820 %d' % sp]; sh, extra = p['sh'], p['extra']
            left = css_len(st['left'], sh); right = tall['w'] + extra - left - css_len(st['width'], sh)
            if abs(left - right) > 2: bad.append('span: a %s-wide piece at 820 wide (%s) has gutters %d left, %d right' % (st['width'], ['Wide', 'Auto', 'Close', 'Medium'][sp], left, right))
    return sorted(set(bad))

def keypad_check(tall):
    # the digits 1 to 9 of each keypad read in order (review A2: the upright SCV read 7 8 9 4 5 6 / 1 2 3)
    ks = [c for c in tall['controls'] if c['t'] == 'key' and c['label'] in list('123456789')]
    grp = list(range(len(ks)))
    def root(i):
        while grp[i] != i: i = grp[i]
        return i
    for i in range(len(ks)):
        for j in range(i + 1, len(ks)):
            a, b = box(ks[i]), box(ks[j])
            if max(a[0] - b[2], b[0] - a[2], a[1] - b[3], b[1] - a[3]) <= 16: grp[root(i)] = root(j)
    bad = []
    for g in set(root(i) for i in range(len(ks))):
        m = [k for i, k in enumerate(ks) if root(i) == g]
        if len(m) < 3: continue
        rows = []
        for k in sorted(m, key=lambda k: k['y']):
            if rows and abs(rows[-1][0]['y'] - k['y']) <= 6: rows[-1].append(k)
            else: rows.append([k])
        seq = [k['label'] for r in rows for k in sorted(r, key=lambda k: k['x'])]
        if seq != sorted(seq): bad.append('keypad: its digits read %s' % ' '.join(seq))
    return bad

def row_check(tall, pl):
    # a row of like pieces evenly spaced as drawn stays evenly spaced once each hand has moved (review C4: Game.com)
    # (not shoulders: a shoulder row is two pairs, each over its own hand, and parts with them on purpose)
    cs, bad = [c for c in tall['controls'] if c['t'] in ('btn', 'pill', 'key') and not c.get('angle')], []
    by = {}
    for c in cs: by.setdefault((c['t'], round(c['y'])), []).append(c)
    for (t, y), m in by.items():
        m.sort(key=lambda c: c['x'])
        gaps = [box(m[i + 1])[0] - box(m[i])[2] for i in range(len(m) - 1)]
        i = 0
        while i < len(gaps):
            j = i
            while j + 1 < len(gaps) and abs(gaps[j + 1] - gaps[i]) <= ROW_EVEN: j += 1
            run = m[i:j + 2]
            if len(run) >= 3 and len(set(c['side'] for c in run)) > 1:
                for W in (360, 390, 412):
                    sh = pl['%d 1' % W]['sh']
                    bx = [box(c) for c in run]
                    g = [bx[k + 1][0] + sh[run[k + 1]['side']] - bx[k][2] - sh[run[k]['side']] for k in range(len(run) - 1)]
                    if max(g) - min(g) > ROW_EVEN:
                        bad.append('rows: %s at %d wide (Auto) are spaced %s' % (' / '.join(name(c) for c in run), W, ', '.join('%.0f' % v for v in g))); break
            i = j + 1
    return bad

def main():
    try: sys.stdout.reconfigure(encoding='utf-8')
    except Exception: pass
    fams = sorted(os.path.basename(p)[4:-5] for p in glob.glob(os.path.join(ASSETS, 'pad_*.json')) if not p.endswith('pad_index.json') and not p.endswith('_tall.json'))
    fails, known = 0, 0
    inks = json.load(open(os.path.join(OUT, '_ink.json'), encoding='utf-8'))
    have = [f for f in fams if os.path.exists(os.path.join(OUT, 'pad_%s_tall.json' % f))]
    maps = {f: json.load(open(os.path.join(OUT, 'pad_%s_tall.json' % f), encoding='utf-8')) for f in have}
    pl = places(maps, [360, 390, 412, 820], [0, 1, 2, 3])
    for fam in fams:
        if fam not in maps:
            print('%-14s NO UPRIGHT FACE' % fam); fails += 1; continue
        bad, info = check(fam)
        if fam not in inks: bad.append('ink: no drawings in out/_ink.json (run gen_tall.py)')
        else:
            dr = drawn_check(maps[fam], inks[fam])
            if fam in FROZEN:
                for b in dr: print('%-14s known (frozen face): %s' % (fam, b))
                known += len(dr)
            else: bad += dr
        bad += span_check(fam, maps[fam], pl[fam]) + keypad_check(maps[fam]) + row_check(maps[fam], pl[fam])
        if bad:
            fails += 1
            print('%-14s %d problem(s)' % (fam, len(bad)))
            for b in bad: print('    ' + b)
        if V: print('%-14s h %d · %d controls · smallest button %d · D-pad %s · stick %s · least of its own touch area a control keeps: %d%% (%s)'
                    % (fam, info['h'], info['controls'], info['smallest_button'], info['dpad'] or '-', info['stick'] or '-', info['least_own'] * 100, info['least_own_ctl']))
    print('%d families checked, %d with problems%s' % (len(fams), fails, ', %d known on the frozen Switch' % known if known else ''))
    sys.exit(1 if fails else 0)

if __name__ == '__main__':
    main()
