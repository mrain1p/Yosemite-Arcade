# Upright (portrait) arrangements of the phone-controller faces.
#
# Reads the family descriptions straight out of ../gen_pads.py (colours, labels, what each control sends) and
# places the same controls on a stage 390 wide for a phone held upright. Nothing in gen_pads.py or app/ is
# touched: its source is run in memory with the "write the files" part cut off.
#
#   python gen_tall.py        -> out/pad_<Family>_tall.html + .json, out/_meta.json, then board.html and sheet.html
#
# A layout below is a list of t.put(name, x, y, sizes...) calls: one per control of the sideways face. A control
# that is not placed stops the run, so nothing can be dropped by accident. NOTES.md has the rules.
import sys, os, re, json, inspect, math

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, '..', 'gen_pads.py')
OUT = os.path.join(HERE, 'out')
W = 390

# ---- the sideways families, recorded call by call ----------------------------------------------------------
def load():
    src = open(SRC, encoding='utf-8').read()
    head, rest = src.split('\nBOARDS = []', 1)
    desc = rest.split('# 32 How touch works')[0]
    ns = {'__name__': 'gen_pads_defs', '__file__': SRC}   # its head imports the part kit from beside it
    argv, sys.argv = sys.argv, ['gen_pads']
    try:
        exec(compile(head, SRC, 'exec'), ns)
        Board = ns['Board']
        def wrap(name):
            orig = getattr(Board, name); sig = inspect.signature(orig)
            def w(self, *a, **k):
                d = self.__dict__.get('_depth', 0)
                self._depth = d + 1
                n0 = len(self.spec)
                try: r = orig(self, *a, **k)
                finally: self._depth = d
                if d == 0:
                    ba = sig.bind(self, *a, **k); ba.apply_defaults()
                    args = dict(ba.arguments); args.pop('self')
                    self.__dict__.setdefault('calls', []).append({'fn': name, 'a': args, 'spec': self.spec[n0:]})
                return r
            setattr(Board, name, w)
        for n in ('panel', 'text', 'btn', 'pill', 'shoulder', 'dpad', 'stick', 'arcstick', 'kidney', 'key',
                  'engrave', 'vmu', 'slider', 'screen', 'grille', 'trackpad', 'lightbar', 'knob', 'add'):
            wrap(n)
        exec(compile('BOARDS = []' + desc, SRC, 'exec'), ns)
    finally:
        sys.argv = argv
    return ns

NS = load()
Board, BOARDS, shade, ink, lum, BTN_RESET = NS['Board'], NS['BOARDS'], NS['shade'], NS['ink'], NS['lum'], NS['BTN_RESET']

def cname(c):
    a, s, fn = c['a'], c['spec'][0], c['fn']
    if fn == 'btn': return a['label'] or a['aria'] or a['sym']
    if fn == 'key': return 'k:' + a['label']
    if fn in ('pill', 'shoulder', 'kidney'): return a['label']
    if fn == 'dpad': return 'dpad'
    if fn == 'stick': return 'stick'
    if fn == 'arcstick': return 'joy'
    return 'trackpad' if s['t'] == 'trackpad' else s['label']

def bbox(s):
    t = s['t']
    if t == 'btn': return (s['x'] - s['d'] / 2, s['y'] - s['h'] / 2, s['x'] + s['d'] / 2, s['y'] + s['h'] / 2)
    if t in ('pill', 'key', 'shoulder', 'trackpad'): return (s['x'] - s['w'] / 2, s['y'] - s['h'] / 2, s['x'] + s['w'] / 2, s['y'] + s['h'] / 2)
    if t == 'dpad': return (s['x'] - s['s'] / 2, s['y'] - s['s'] / 2, s['x'] + s['s'] / 2, s['y'] + s['s'] / 2)
    if t == 'stick': return (s['x'] - s['B'] / 2, s['y'] - s['B'] / 2, s['x'] + s['B'] / 2, s['y'] + s['B'] / 2)
    if t == 'kidney':
        pts = [(s['cx'] + s['r'] * math.cos(math.radians(a)), s['cy'] + s['r'] * math.sin(math.radians(a)))
               for a in (s['mid'] - s['span'] / 2, s['mid'], s['mid'] + s['span'] / 2)]
        return (min(p[0] for p in pts) - s['w'] / 2, min(p[1] for p in pts) - s['w'] / 2,
                max(p[0] for p in pts) + s['w'] / 2, max(p[1] for p in pts) + s['w'] / 2)

# ---- one upright face ------------------------------------------------------------------------------------
# side: which hand a piece belongs to. On a screen wider than the stage (the open Fold) the left-hand pieces
# move by --tl (0 unless the player's Spread pulls them in), the right-hand pieces by --tr, the middle ones by --tc.
VAR = {'l': 'var(--tl, 0px)', 'r': 'var(--tr, 0px)', 'c': 'var(--tc, 0px)'}  # --tl: the player's Spread (PadTouch.place)
DPAD_WELL = 14   # a D-pad's socket: s + 14 upright (gen_pads draws s + 22): Board.dpad_sk 7
EDGE = 12        # what is drawn keeps this far from the top of the stage (check_tall.py INSET)
SIDE = 14        # and this far from its left, right and bottom edges: a phone in a case (review round 2; put() holds a
                 # piece to it, row() narrows a row to it; check_tall.py INSET_SIDE)

class Tall:
    def __init__(self, src, H):
        self.src, self.H = src, H
        self.b = Board(src.bkey, src.title, src.shell); self.b.title_short = src.title_short
        self.b.dpad_sk = DPAD_WELL / 2
        self.b.shoulder_row = 0   # (the sideways row's place: upright shoulders go where the layout puts them)
        self.b.sheen, self.b.keysys = src.sheen, src.keysys   # the console's own finish (the SNES sheen, the Atari's keys)
        self.ctl, self.deco, self.old, self.new, self.side_of = {}, {}, {}, {}, {}
        self.text_at = {}
        for c in src.calls:
            if c['spec']:
                n = cname(c)
                while n in self.ctl: n += '#2'
                self.ctl[n] = c; self.old[n] = c['spec'][0]
            else:
                self.deco.setdefault(c['fn'], []).append(c)

    def _side(self, p0, side, span=False):
        if side not in VAR and not span: return
        for i in range(p0, len(self.b.parts)):
            p = self.b.parts[i]
            if span:   # it follows both hands: its left edge with the left hand's move, its right edge with the right's
                # (review X9 / N3 / C3 / S13 / A15: it widened by --tr only, so on an open Fold it stopped short on the right)
                p = re.sub(r'left: (-?[\d.]+)px', lambda m: 'left: calc(%spx + var(--tl, 0px))' % m.group(1), p, count=1)
                p = re.sub(r'width: (-?[\d.]+)px', lambda m: 'width: calc(%spx + var(--tr, 0px) - var(--tl, 0px))' % m.group(1), p, count=1)
            else:
                p, n = re.subn(r'left: (-?[\d.]+)px', lambda m: 'left: calc(%spx + %s)' % (m.group(1), VAR[side]), p, count=1)
                if not n: p = p.replace('left: 0;', 'left: calc(0px + %s);' % VAR[side], 1)
            self.b.parts[i] = p

    def put(self, name, x, y, side=None, **o):
        if name in ('Home', 'Guide') and name not in self.ctl: return  # (Home is in the page's bar now, not on a face: gen_pads btn)
        if name not in self.ctl: raise KeyError('%s: no control "%s" left (have %s)' % (self.src.bkey, name, list(self.ctl)))
        c = self.ctl.pop(name); fn, a, old = c['fn'], dict(c['a']), c['spec'][0]
        b = self.b; p0, n0 = len(b.parts), len(b.spec)
        if self.src.bkey != 'Switch':   # (frozen: no Switch control moves)
            hw = {'btn': lambda: o.get('d', a.get('d', 0)) / 2 + (6 if a.get('well', 1) is not None else 0), 'pill': lambda: o.get('w', a.get('w', 64)) / 2 + 5,
                  'shoulder': lambda: o.get('w', a['w']) / 2 + 5, 'key': lambda: o.get('w', a['w']) / 2, 'dpad': lambda: o.get('s', a['s']) / 2 + DPAD_WELL / 2,
                  'stick': lambda: o.get('B', a['B']) / 2, 'arcstick': lambda: o.get('B', a['B']) / 2, 'trackpad': lambda: o.get('w', old.get('w', old.get('d', 0))) / 2}.get(fn)
            if hw and not o.get('angle', a.get('angle', 0)): x = min(max(x, SIDE + hw()), W - SIDE - hw())
        if fn == 'btn':
            d0, h0 = a['d'], a['h']; d = o.get('d', d0); a['d'] = d
            if h0: a['h'] = o.get('h', round(h0 * d / d0))
            if 'fs' in o: a['fs'] = o['fs']
            elif a.get('fs') and d != d0: a['fs'] = max(12, round(a['fs'] * d / d0))
            a['x'], a['y'] = x, y; b.btn(**a)
        elif fn == 'pill':
            a.update(x=x, y=y, **{k: o[k] for k in ('w', 'h', 'angle', 'under', 'above') if k in o}); b.pill(**a)
        elif fn in ('shoulder', 'key'):
            a.update(x=x, y=y, w=o.get('w', a['w']), h=o.get('h', a['h'])); getattr(b, fn)(**a)
        elif fn == 'dpad':
            # its socket 7 round the pad (as a button's is 6), not 11: the left hand gets its margin back with no control
            # smaller (review N4; the part kit's D-pad well is the same s + 14): b.dpad_sk
            a.update(x=x, y=y, s=o.get('s', a['s'])); b.dpad(**a)
        elif fn in ('stick', 'arcstick'):
            a.update(x=x, y=y, B=o.get('B', a['B'])); getattr(b, fn)(**a)
        elif fn == 'kidney':
            a.update(cx=x, cy=y, **{k: o[k] for k in ('r', 'w', 'mid', 'span') if k in o}); b.kidney(**a)
        elif fn == 'trackpad':                              # a mouse pad, the PS4's touchpad
            wk = 'd' if old['t'] == 'btn' else 'w'
            a.update(x=x, y=y, w=o.get('w', old[wk]), h=o.get('h', old['h'])); b.trackpad(**a)
        new = b.spec[n0]
        for k, v in old.items():
            if k not in new: new[k] = v                    # e.g. "digital" set after the call
        if side is None:
            bx = bbox(new); mx = (bx[0] + bx[2]) / 2          # a button belongs to the hand on whose half its centre lies
            side = 'c' if fn in ('pill', 'key', 'trackpad') else 'l' if mx < W / 2 - 5 else 'r' if mx > W / 2 + 5 else 'c'
        new['side'] = side
        self._side(p0, side)
        self.new[name] = new; self.side_of[name] = side
        return new

    # decorations, drawn with the sideways generator's own brushes
    def d(self, fn, *a, side='l', span=False, **k):
        p0 = len(self.b.parts); getattr(self.b, fn)(*a, **k); self._side(p0, side, span)
    def panel(self, i, x, y, w, h, side='l', span=False, **o):
        a = dict(self.deco['panel'][i]['a']); a.update(x=x, y=y, w=w, h=h, **o)
        self.d('panel', side=side, span=span, **a)
    def text(self, x, y, s, *a, side='l', **k): self.d('text', x, y, s, *a, side=side, **k)
    def raw(self, html, side='l'):
        p0 = len(self.b.parts); self.b.add(html); self._side(p0, side)

    # shared rows: shoulders in the top corners, their sockets EDGE in from the edges (review N4)
    def sh2(self, l, r, w=150, h=40):   # (156 before: 150 keeps the gap between the hands the hands had)
        x, y = SIDE + 5 + w / 2, EDGE + 5 + h / 2
        self.put(l, x, y, w=w, h=h); self.put(r, W - x, y, w=w, h=h)
    def sh4(self, l2, l1, r1, r2, h=40):
        # triggers 80, bumpers 74, sockets 6 apart (they were 88 / 80, the sockets 2 into each other)
        y = EDGE + 5 + h / 2
        self.put(l2, 58, y, w=78, h=h); self.put(l1, 150, y, w=74, h=h)     # (triggers 78: their sockets SIDE from the edges)
        self.put(r1, 240, y, w=74, h=h); self.put(r2, 332, y, w=78, h=h)
    def dia(self, top, right, bottom, left, cx, cy, gap, d, **k):
        for n, (dx, dy) in zip((top, right, bottom, left), ((0, -gap), (gap, 0), (0, gap), (-gap, 0))):
            self.put(n, cx + dx, cy + dy, d=d, **k)
    def row(self, names, y, h, widths, gap=6, side='c', cx=W / 2):
        if isinstance(widths, (int, float)): widths = [widths] * len(names)
        room = W - 2 * SIDE - gap * (len(names) - 1)          # a row keeps SIDE from both edges: its pieces narrow alike
        if cx == W / 2 and sum(widths) > room: widths = [max(44, math.floor(w * room / sum(widths))) for w in widths]
        x = cx - (sum(widths) + gap * (len(names) - 1)) / 2
        for n, w in zip(names, widths):
            self.put(n, round(x + w / 2), y, w=w, h=h, side=side); x += w + gap
    def grid(self, names, cols, x0, y0, w, h, gx=6, gy=6, side='c'):
        for i, n in enumerate(names):
            r, c = divmod(i, cols)
            self.put(n, x0 + w / 2 + c * (w + gx), y0 + h / 2 + r * (h + gy), w=w, h=h, side=side)

    def finish(self):
        if self.ctl: raise ValueError('%s: not placed: %s' % (self.src.bkey, list(self.ctl)))
        # printed labels follow the control they belonged to on the sideways face
        for c in self.deco.get('text', []):
            a = dict(c['a']); s = a['s']
            if s in self.text_at:
                if self.text_at[s] is None: continue
                a['x'], a['y'] = self.text_at[s][:2]; side = (self.text_at[s] + ('l',))[2]
            else:
                def dist(n):
                    x0, y0, x1, y1 = bbox(self.old[n])
                    return math.hypot(max(x0 - a['x'], 0, a['x'] - x1), max(y0 - a['y'], 0, a['y'] - y1))
                n = min(self.old, key=dist)
                ob, nb = bbox(self.old[n]), bbox(self.new[n])
                sx, sy = (nb[2] - nb[0]) / (ob[2] - ob[0]), (nb[3] - nb[1]) / (ob[3] - ob[1])
                a['x'] = (nb[0] + nb[2]) / 2 + (a['x'] - (ob[0] + ob[2]) / 2) * sx
                a['y'] = (nb[1] + nb[3]) / 2 + (a['y'] - (ob[1] + ob[3]) / 2) * sy
                side = self.side_of[n]
            self.d('text', side=side, **a)
        self.b.finish()   # one ink per cluster (gen_pads Board.finish)
        return self

    def html(self):
        # the sideways faces' own backdrop (gen_pads backdrop(): one smooth tone of the shell, the console's one finish)
        return NS['backdrop'](self.src.shell, getattr(self.src, 'tall_trims', self.src.trims)) + ''.join(self.b.parts)

    def ink(self):
        # what is drawn, for check_tall.py (out/_ink.json, not copied to the app): every socket, ring, collar, cap,
        # caption, printed word and engraving as a rounded rectangle (gen_pads Board.drawn), and the plates
        sp = self.b.spec
        def own(o): return o if not isinstance(o, int) else sp[o]['n'] if o < len(sp) else None
        return {'drawn': [dict(d, own=own(d['own'])) for d in self.b.drawn], 'plates': self.b.plates}

    def json(self):
        return {'shell': self.src.shell, 'name': self.src.title_short, 'w': W, 'h': self.H, 'controls': self.b.spec,
                'ink': NS['drawn_boxes'](self.b.parts, self.b.spec, W, self.b.drawn)}  # what each hand draws (pill sockets and captions too): pad_touch.js room()

# ---- the layouts -------------------------------------------------------------------------------------------
# x, y = centre, in a stage 390 wide. o = where the body starts when a shoulder row sits on top.
# One inset for everything drawn (review N4, S7): sockets, rings, collars, caps, captions, printed words, plates and
# trays keep EDGE (12) from all four edges of the stage; check_tall.py measures it on the drawings. In numbers: a
# button's socket is its size + 12, a D-pad's + 14 (DPAD_WELL), a pill's or a shoulder's + 10, a stick's collar is
# its size, a key's cap has a 4 px ledge under it, and a pill's caption ends 18 under the pill's foot.
LAY, GROUP = {}, {}
FOOT = 2            # added under every face (not the frozen Switch): what was 12 clear of the foot is SIDE (14) clear
def lay(key, H, group):
    def deco(fn): LAY[key] = (H + (0 if key == 'Switch' else FOOT), fn); GROUP[key] = group; return fn
    return deco
O = 63              # where the body starts under a shoulder row (its sockets end at 62)

def keypad(t, rows, y, w=52, h=44, gap=6, pitch=52, side='c'):
    # a keypad of rows of keys on its tray (review A5: upright Intellivision, Arcadia and SCV had none): one key size,
    # the tray the sideways face's own keypad panel, 8 round the keys and 8 under their ledge
    n = max(len(r) for r in rows); span = n * w + (n - 1) * gap
    top, bottom = y - h / 2 - 8, y + (len(rows) - 1) * pitch + h / 2 + 4 + 8
    t.panel(0, W / 2, (top + bottom) / 2, span + 16, bottom - top, side=side)
    for i, r in enumerate(rows): t.row(['k:' + c for c in r], y + i * pitch, h, w, gap=gap, side=side)

def spine(t, o, home, sel, start, ys=(172, 226, 288), x=195):
    # the middle column between the two lower pieces: Home on top, then Select, then Start (62 apart: a caption
    # 10 clear of the next socket, review C8). x: its middle, half way between the pieces either side of it
    t.put(home, x, o + ys[0], d=44, side='c')
    t.put(sel, x, o + ys[1], side='c', **({'d': 44} if t.old[sel]['t'] == 'btn' else {'w': 56}))
    t.put(start, x, o + ys[2], side='c', **({'d': 44} if t.old[start]['t'] == 'btn' else {'w': 56}))

@lay('GameMaster', 272, 'plain')
def _(t):
    t.put('dpad', 94, 104, s=150)
    t.put('B', 242, 122, d=74); t.put('A', 330, 76, d=74)
    t.put('Select', 152, 218); t.put('Start', 236, 218)
    t.d('grille', 338, 228, 4, side='r')

@lay('PV1000', 272, 'plain')
def _(t):
    t.put('dpad', 93, 116, s=146)
    t.put('1', 236, 116, d=74); t.put('2', 334, 116, d=74)
    t.put('Select', 152, 226); t.put('Start', 238, 226)

@lay('SuperACan', 327, 'shoulders')
def _(t):
    o = O
    t.sh2('L', 'R')
    t.put('dpad', 92, o + 100, s=146)
    t.dia('X', 'A', 'B', 'Y', 294, o + 100, 51, 54)
    t.put('Select', 152, o + 213); t.put('Start', 238, o + 213)   # tilted: below the D-pad, so the hands can still come in

@lay('VSmile', 300, 'plain')
def _(t):
    # the four colours one evenly spaced row across the top, as on the console, moving as one (split between the
    # hands, the middle gap shrank on a narrow phone: check_tall "rows")
    for x, n in ((54, 'Red'), (148, 'Yellow'), (242, 'Green'), (336, 'Blue')):
        t.put(n, x, 47, d=58, side='c')
    t.put('stick', 90, 196, B=126)
    t.put('OK', 300, 196, d=92)
    # the stack 12 clear of the stick's plate and of OK (review round 2: 8)
    t.put('Help', 198, 126, w=56, side='c'); t.put('ABC', 198, 188, w=56, side='c'); t.put('Quit', 198, 250, w=56, side='c')

@lay('Loopy', 320, 'shoulders')
def _(t):
    o = O
    t.sh2('L', 'R')
    t.put('dpad', 92, o + 100, s=146)
    t.dia('D', 'B', 'A', 'C', 294, o + 100, 51, 54)
    t.put('Start', 195, o + 212, side='c')

@lay('AdvVision', 272, 'plain')
def _(t):
    t.put('stick', 92, 136, B=140)
    # the four 12 apart, socket to socket (review round 2: they nearly touched)
    t.put('1', 238, 88, d=70); t.put('2', 332, 88, d=70)
    t.put('3', 238, 182, d=70); t.put('4', 332, 182, d=70)

@lay('GameCom', 340, 'plain')
def _(t):
    t.put('dpad', 92, 104, s=146)
    t.dia('D', 'B', 'A', 'C', 294, 104, 51, 54)
    t.put('k:Cartridge', 195, 230, w=200, h=42, side='c')   # a touch on the home screen's Cartridge icon: starts the game
    t.row(['Menu', 'Sound', 'Pause', 'Reset'], 294, 28, 64, gap=26)   # one row, moving as one (review C4: two hands merged it)

# -- plain pads: D-pad, two buttons ---------------------------------------------------------------------------
@lay('NES', 285, 'plain')
def _(t):
    # the black plate 14 in from the sides and 12 from top and foot, following both hands on a wide screen (review N3);
    # every control 14 inside it (review round 2: 8), B and A on the D-pad's line, SELECT / START printed over their
    # pills in the grey panel (no stripe bars upright: each row of them costs the picture its height)
    t.panel(0, 195, 142.5, 362, 261, span=True)
    t.panel(1, 195, 225, 190, 68, side='c')
    # the squares 78 and 10 apart, the D-pad's well 152 and 11 over the grey panel, the outer insets as they were
    # (review round 3: squares 4 apart read as one block, the well 7 over the panel)
    t.put('dpad', 104, 104, s=138)
    t.panel(2, 235, 104, 78, 78, side='r'); t.panel(3, 323, 104, 78, 78, side='r')   # (B and A's light grey squares)
    t.put('B', 235, 104, d=62); t.put('A', 323, 104, d=62)   # 62 on a 78 square, the cap's foot 4 inside it
    t.put('Select', 152, 232, w=64); t.put('Start', 238, 232, w=64)

@lay('GameBoy', 272, 'plain')
def _(t):
    t.put('dpad', 94, 104, s=150)
    t.put('B', 242, 116, d=74); t.put('A', 330, 70, d=74)
    t.put('Select', 152, 218); t.put('Start', 236, 218)
    t.d('grille', 336, 228, 6, pitch=10, w=6, side='r')   # the DMG's six slots, finer: the room four had (review round 2)

@lay('MasterSystem', 272, 'plain')
def _(t):
    t.put('dpad', 93, 106, s=146)
    t.put('1', 231, 106, d=76); t.put('2', 330, 106, d=76)
    t.put('Pause', 195, 226)

@lay('SG1000', 272, 'plain')
def _(t):
    t.put('dpad', 93, 116, s=146)
    t.put('1', 236, 116, d=74); t.put('2', 334, 116, d=74)
    t.put('Pause', 195, 226)

@lay('Supervision', 272, 'plain')
def _(t):
    t.put('dpad', 93, 104, s=148)
    t.put('B', 242, 130, d=74); t.put('A', 330, 84, d=74)
    t.put('Select', 152, 226); t.put('Start', 236, 226)
    t.d('grille', 338, 238, 4, side='r')

@lay('Lynx', 272, 'plain')
def _(t):
    t.put('dpad', 94, 104, s=150)
    t.put('B', 240, 132, d=80); t.put('A', 330, 82, d=80)
    t.put('Option 1', 86, 226, w=72, side='l'); t.put('Pause', 195, 226, w=72); t.put('Option 2', 304, 226, w=72, side='r')

@lay('PCEngine', 272, 'plain')
def _(t):
    t.panel(0, 280, 136, 192, 248, side='r')
    t.put('dpad', 93, 136, s=144)   # its well 12 clear of the black panel (review round 3: 6, it looked stuck to it)
    for x, on in ((236, False), (324, True)):                 # the turbo switches: printed, with their captions (review round 2 / S9)
        t.d('engrave', x, 40, 66, 26, 13, side='r')
        t.d('knob', x + (14 if on else -14), 40, side='r')
    t.put('II', 236, 130, d=70); t.put('I', 324, 130, d=70)
    t.put('Select', 236, 210, w=60, side='r'); t.put('Run', 324, 210, w=60, side='r')
    t.text(236, 66, 'Turbo II', side='r', deco=True); t.text(324, 66, 'Turbo I', side='r', deco=True)

@lay('NGP', 272, 'plain')
def _(t):
    t.put('stick', 95, 112, B=150)
    t.put('A', 238, 138, d=76); t.put('B', 328, 90, d=76)
    t.put('Option', 195, 226)

@lay('ChannelF', 294, 'plain')
def _(t):
    t.put('dpad', 89, 110, s=140)
    t.dia('Pull', 'Twist R', 'Push', 'Twist L', 282, 112, 60, 60)
    t.put('k:Console buttons', 102, 242, w=176, h=42); t.put('k:Swap hands', 288, 242, w=176, h=42)
    t.text_at['Pick with ◀ ▶'] = (102, 206, 'c')    # over the key it explains

@lay('Vectrex', 240, 'plain')
def _(t):
    t.panel(0, 284, 124, 184, 204, side='r')
    t.put('stick', 91, 122, B=150)
    for n, x, y in (('1', 238, 92), ('2', 330, 92), ('3', 238, 180), ('4', 330, 180)):
        t.put(n, x, y, d=64)
    t.text_at['Vectrex'] = (284, 40, 'r')

# -- pads with a shoulder row ------------------------------------------------------------------------------
@lay('SNES', 326, 'shoulders')
def _(t):
    # the letters sit on the caps, as on the sideways face (owner, 2026-12-14: on the buttons both ways up)
    o = O; cx, cy, k = 290, o + 100, .95
    t.sh2('L', 'R')
    t.put('dpad', 92, o + 100, s=146)
    t.panel(0, cx, cy, 172, 172, side='r')
    for gx, gy in ((-22, -26), (22, 26)):
        t.d('engrave', cx + gx * k, cy + gy * k, 150 * k, 70 * k, 35 * k, angle=-40, depth=1.2, side='r')
    for n, dx, dy in (('Y', -50, -3), ('X', 6, -49), ('B', -6, 49), ('A', 50, 3)):
        t.put(n, round(cx + dx * k), round(cy + dy * k), d=54)
    t.put('Select', 152, o + 212); t.put('Start', 238, o + 212)

@lay('GBA', 333, 'shoulders')
def _(t):
    o = O
    t.sh2('L', 'R')
    t.put('dpad', 94, o + 100, s=150)
    t.put('B', 240, o + 128, d=80); t.put('A', 330, o + 78, d=80)
    t.put('Select', 152, o + 222, w=64); t.put('Start', 238, o + 222, w=64)

@lay('PokemonMini', 311, 'shoulders')
def _(t):
    o = O
    t.sh2('Shake', 'C')
    t.put('dpad', 93, o + 100, s=148)
    t.put('B', 238, o + 132, d=72); t.put('A', 326, o + 82, d=84)
    t.put('Power', 195, o + 202)

@lay('3DO', 325, 'shoulders')
def _(t):
    # review round 3: A's socket was 6 from the D-pad's well and 8 over the pills, A / B / C 7 to 9 apart, the pills'
    # sockets 6 apart. The D-pad 132, the three 58 on a slightly steeper line (sockets 10 apart, A's 13 from the well),
    # the pills 12 apart and 4 lower (the face 4 taller for it)
    o = O
    t.sh2('L', 'R')
    t.put('dpad', 89, o + 100, s=132)
    t.put('A', 198, o + 152, d=58, side='r'); t.put('B', 269, o + 118, d=58); t.put('C', 340, o + 84, d=58)
    t.put('X · Stop', 147, o + 216, w=72); t.put('P · Play', 241, o + 216, w=72)

@lay('VirtualBoy', 321, 'shoulders')
def _(t):
    # B's socket off the foot (review, missed: it ran over the bottom outline), A clear of the right D-pad's
    o = O
    t.sh2('L', 'R')
    # review round 3: the wells were 7 under L / R, A's socket 9 under the right one, the pills' sockets 6 apart.
    # The D-pads 132 at y 148 (13 under the shoulders), A 3 lower (12 under the well), the pills 56 wide, 10 apart
    t.put('dpad', 89, o + 85, s=132); t.put('dpad#2', 301, o + 85, s=132)
    t.put('B', 252, o + 210, d=60); t.put('A', 334, o + 201, d=60)
    t.put('Select', 58, o + 204, w=56, side='l'); t.put('Start', 134, o + 204, w=56, side='l')

@lay('Pico', 333, 'shoulders')
def _(t):
    o = O
    t.sh2('Page back', 'Next page')
    t.put('dpad', 92, o + 92, s=146)
    t.put('Red', 320, o + 72, d=98); t.put('Pen', 236, o + 142, d=78)
    t.panel(0, 195, o + 227, 362, 62, side='c')
    t.row(['k:On book', 'k:On tablet', 'k:Up / down'], o + 225, 42, 98, gap=7, cx=214)
    t.text_at['Pen'] = (36, o + 225, 'c')   # one printed PEN before its three keys (review round 2: 'Pen' four times)

# -- six face buttons ---------------------------------------------------------------------------------------
def six(t, o, top, bottom, dt=50, db=58):
    # two rows of three, the middle one higher as on the pad; sockets 6 or more apart (review S8's rule upright)
    t.put('dpad', 85, o + 110, s=132)
    for n, x, y in zip(top, (197, 268, 339), (74, 58, 74)): t.put(n, x, o + y, d=dt, side='r')
    for n, x, y in zip(bottom, (193, 268, 343), (156, 140, 156)): t.put(n, x, o + y, d=db, side='r')

@lay('Genesis', 264, 'six')
def _(t):
    six(t, 0, 'XYZ', 'ABC')
    t.put('Mode', 150, 218, w=64); t.put('Start', 238, 218, w=64)

@lay('Saturn', 327, 'six')
def _(t):
    t.sh2('L', 'R')
    six(t, O - 6, 'XYZ', 'ABC')      # 6 higher, Start 2 lower: Start's socket 14 under A's (review round 2: 7, it hung off A)
    t.put('Start', 195, O + 218)

# -- two sticks ----------------------------------------------------------------------------------------------
R1, R2 = 100, 258                                            # the two rows of a two-stick pad, below the shoulder row

@lay('Default', 405, 'twin')
def _(t):
    t.sh4('LT', 'LB', 'RB', 'RT')
    t.put('stick', 86, O + R1, B=128)
    t.dia('Y', 'B', 'A', 'X', 290, O + R1, 54, 56)
    # the pills' sockets 10 and 9 clear of the D-pad's well and the stick's collar, half way between them (review
    # round 3: 4 and 9, the pair jammed against the well and off the middle). The D-pad stays 130, the least a thumb
    # steers well (check_tall MIN), so the room comes from the right stick: 104, 3 to the right
    t.put('dpad', 84, O + R2, s=130); t.put('stick#2', 295, O + R2, B=104)
    spine(t, O, 'Home', 'Select', 'Start', x=201)

@lay('Xbox', 405, 'twin')
def _(t):
    t.sh4('LT', 'LB', 'RB', 'RT')
    t.put('stick', 86, O + R1, B=128)
    t.dia('Y', 'B', 'A', 'X', 290, O + R1, 54, 56)
    # the pills' sockets 10 and 9 clear of the D-pad's well and the stick's collar, half way between them (review
    # round 3: 4 and 9, the pair jammed against the well and off the middle). The D-pad stays 130, the least a thumb
    # steers well (check_tall MIN), so the room comes from the right stick: 104, 3 to the right
    t.put('dpad', 84, O + R2, s=130); t.put('stick#2', 295, O + R2, B=104)
    spine(t, O, 'Guide', 'Back', 'Start', x=201)

@lay('PlayStation', 399, 'twin')
def _(t):
    t.sh4('L2', 'L1', 'R1', 'R2')
    t.put('dpad', 92, O + R1, s=146)
    t.dia('Triangle', 'Circle', 'Cross', 'Square', 290, O + R1, 54, 56)
    t.put('stick', 98, O + R2, B=110); t.put('stick#2', 292, O + R2, B=110)
    spine(t, O, 'Home', 'Select', 'Start')

@lay('PS4', 438, 'twin')
def _(t):
    o = O + 61
    t.sh4('L2', 'L1', 'R1', 'R2')
    # SHARE and OPTIONS printed over their buttons, as on the pad (review round 2: OPTIONS' caption sat on the triangle)
    t.put('Share', 49, O + 42, w=60, side='l'); t.put('Touchpad', 195, O + 38, w=192, h=40); t.put('Options', 337, O + 42, w=68, side='r')
    t.d('lightbar', 195, O + 18.5, 140, 3, side='c')     # the light bar on the touchpad's top edge
    t.put('dpad', 92, o + 92, s=146)
    t.dia('Triangle', 'Circle', 'Cross', 'Square', 282, o + 92, 54, 56)   # left of Options' caption
    t.put('stick', 98, o + 247, B=110); t.put('stick#2', 292, o + 247, B=110)
    t.put('Home', 195, o + 165, d=44, side='c')

@lay('Wii', 391, 'twin')
def _(t):
    t.sh4('ZL', 'L', 'R', 'ZR')
    t.put('dpad', 89, O + R1, s=140)
    t.dia('x', 'a', 'b', 'y', 290, O + R1, 54, 54)
    t.put('stick', 98, O + R2, B=110); t.put('stick#2', 292, O + R2, B=110)
    t.put('−', 160, O + 190, side='c'); t.put('+', 230, O + 190, side='c'); t.put('Home', 195, O + 250, d=44, side='c')

@lay('WiiU', 378, 'twin')
def _(t):
    o = O
    t.sh4('ZL', 'L', 'R', 'ZR')
    t.put('stick', 76, o + 70, B=112); t.put('stick#2', 314, o + 70, B=112)
    t.put('−', 163, o + 40, side='c'); t.put('+', 227, o + 40, side='c'); t.put('Home', 195, o + 100, d=44, side='c')
    t.put('dpad', 89, o + 222, s=140)
    t.dia('X', 'A', 'B', 'Y', 293, o + 218, 52, 54)

@lay('Switch', 398, 'twin')
def _(t):
    # frozen (Michael): no Switch control moves or changes size, so this keeps the first upright shoulder row and
    # body line (o 56); only its look follows the rest
    o = 56
    t.put('ZL', 54, 30, w=88, h=40); t.put('L', 146, 30, w=80, h=40); t.put('R', 244, 30, w=80, h=40); t.put('ZR', 336, 30, w=88, h=40)
    t.put('stick', 82, o + 92, B=120)
    t.dia('X', 'A', 'B', 'Y', 302, o + 92, 52, 52)
    t.put('−', 187, o + 60, side='c'); t.put('+', 187, o + 124, side='c')
    t.put('dpad', 84, o + 258, s=130); t.put('stick#2', 292, o + 258, B=110)
    t.put('Home', 195, o + 280, d=44, side='c')

# -- one stick and more: N64, GameCube, Dreamcast, PSP ------------------------------------------------------
@lay('N64', 409, 'stick')
def _(t):
    o = O
    # three shoulders 8 apart; the C diamond under R with its socket 13 clear, as the other families' clusters
    # (review N5: it ran into R's; 8 still read as touching on a phone, owner 2026-12-13)
    t.put('L', 67, 37, w=100, h=40); t.put('Z', 195, 37, w=120, h=40, side='l'); t.put('R', 323, 37, w=100, h=40)   # Z is the left hand's, as sideways: on a wide screen it stayed alone in the middle (review round 3)
    t.put('dpad', 84, o + 88, s=130)                      # D-pad above the stick, as on the real pad
    t.dia('C▲', 'C▶', 'C▼', 'C◀', 292, o + 96, 54, 52)   # 46 was about 7 mm on a phone (2026-12-11)
    t.put('stick', 88, o + 250, B=140)
    t.put('B', 238, o + 216, d=62); t.put('A', 320, o + 260, d=76)
    t.put('Start', 201, o + 289, side='c')   # under B, not beside it: the right hand can still come in; 20 clear of the stick's collar (review round 2: 10)

@lay('GameCube', 397, 'stick')
def _(t):
    o = O
    t.put('L', 69, 38, w=104, h=42); t.put('Z', 211, 38, w=84, h=42, side='r'); t.put('R', 321, 38, w=104, h=42)
    t.put('stick', 86, o + 90, B=136)
    t.put('A', 276, o + 107, d=76, fs=30)  # A a little smaller and X / Y on a wider arc: their sockets no longer run into A's
    t.put('X', 276, o + 107, r=75, w=38); t.put('Y', 276, o + 107, r=75, w=38)
    t.put('B', 212, o + 173, d=54)  # its ring clear of A's
    t.put('dpad', 86, o + 248, s=130)
    t.put('stick#2', 300, o + 260, B=112)
    t.put('Start', 200, o + 274, side='c')

@lay('Dreamcast', 387, 'stick')
def _(t):
    o = O
    t.sh2('L', 'R', w=150, h=42)
    t.put('stick', 84, o + 86, B=130)
    t.dia('Y', 'B', 'A', 'X', 291, o + 124, 54, 54)
    t.put('dpad', 84, o + 236, s=130)
    t.raw('<div style="position: absolute; left: 300px; top: %dpx; width: 0; height: 0; transform: scale(.8)">' % (o + 262), side='r')
    t.b.vmu(0, 0, scale=.8); t.b.add('</div>')
    t.b.drawn[-1].update(cx=300, cy=o + 262)          # its slot's drawing, where the wrapper puts it (for the checks)
    t.put('Start', 195, o + 262, side='c')

@lay('PSP', 353, 'stick')
def _(t):
    o = O
    t.sh2('L', 'R')
    t.put('dpad', 92, o + 90, s=146)
    t.dia('Triangle', 'Circle', 'Cross', 'Square', 293, o + 90, 52, 54)
    t.put('stick', 88, o + 228, B=100)
    t.put('Select', 222, o + 222, w=60, side='r'); t.put('Start', 302, o + 222, w=60, side='r')

@lay('PSVita', 379, 'twin')
def _(t):
    o = O
    t.sh2('L', 'R')
    t.put('dpad', 90, o + 90, s=142)
    t.dia('Triangle', 'Circle', 'Cross', 'Square', 296, o + 90, 50, 52)
    # the sticks 108 (the Vita's are much smaller than a DualShock's) and the pills 56: their sockets 10 clear of the
    # collars, the cross's socket 13 over the right one (review round 3: 4 to 6, and 7)
    t.put('stick', 98, o + 238, B=108); t.put('stick#2', 292, o + 238, B=108)
    t.put('Select', 195, o + 204, w=56, side='c'); t.put('Start', 195, o + 266, w=56, side='c')

# -- arcade stick and a few buttons --------------------------------------------------------------------------
@lay('NeoGeo', 284, 'joystick')
def _(t):
    t.put('joy', 91, 110, B=150)
    t.put('A', 232, 156, d=64); t.put('B', 318, 144, d=64); t.put('C', 246, 70, d=64); t.put('D', 332, 58, d=64)
    t.put('Select', 150, 238); t.put('Start', 236, 238)

@lay('Arcade', 276, 'joystick')
def _(t):
    # the purple panel 12 in from every edge, following both hands on a wide screen (review C3); everything 8 or
    # more inside it. The stick a little smaller (150 -> 140) so the six buttons keep their size and clear it.
    t.panel(0, 195, 138, 362, 252, span=True)
    t.put('Coin', 160, 48, side='c'); t.put('Start', 230, 48, side='c')    # up top, as on a cabinet
    # the stick's plate 18 inside the panel, the six 8 apart socket to socket (review round 2: 6 and 3)
    t.put('joy', 96, 178, B=128)
    for n, x, y in (('Button 1', 196, 150), ('Button 2', 265, 136), ('Button 3', 334, 148), ('Button 4', 196, 220), ('Button 5', 265, 206), ('Button 6', 334, 218)):
        t.put(n, x, y, d=50, side='r')

@lay('Atari', 272, 'joystick')
def _(t):
    t.put('joy', 91, 108, B=150)
    t.put('Fire', 298, 104, d=112)
    t.row(['k:Game Select', 'k:Game Reset'], 232, 44, 178, gap=10)

@lay('Atari7800', 276, 'joystick')
def _(t):
    t.put('joy', 91, 108, B=150)
    t.put('1', 236, 146, d=78); t.put('2', 326, 84, d=90)
    t.row(['k:Reset', 'k:Select', 'k:Pause'], 236, 42, 114, gap=12)

@lay('Atari5200', 338, 'joystick')
def _(t):
    t.put('joy', 91, 108, B=150)
    t.put('Fire 2', 238, 146, d=74); t.put('Fire', 326, 84, d=92)
    t.row(['k:Start', 'k:Pause', 'k:TV keypad'], 228, 42, [106, 106, 136], gap=8)
    t.panel(0, 195, 292, 344 + 16, 64, side='c')   # the keypad's keys on one tray, as sideways (review round 2)
    t.row(['k:1', 'k:3', 'k:5', 'k:7', 'k:*', 'k:0', 'k:#'], 290, 44, 44, gap=6)

@lay('Spectrum', 272, 'joystick')
def _(t):
    t.put('joy', 91, 108, B=150)
    t.put('Fire', 298, 114, d=108)
    # (the rainbow is the backdrop's: gen_pads TALL_TRIMS)
    t.row(['k:Enter', 'k:Space', 'k:Keyboard'], 234, 44, 114, gap=12)

@lay('WonderSwan', 344, 'plain')
def _(t):
    # Y pad above, X pad below, as on the console; each plate the sideways one's turned square, wrapping its
    # sockets with 8 to spare (review C14)
    # the Y pad 8 to the right: 12 between the two plates, as sideways (review round 3: 6, they read as one blob)
    t.panel(1, 178, 95, 139, 139, r=37)
    t.panel(0, 103, 240, 148, 148, r=39)
    t.dia('Y1', 'Y2', 'Y3', 'Y4', 178, 95, 46, 46, side='l')
    t.dia('X1', 'X2', 'X3', 'X4', 103, 240, 50, 50, side='l')
    t.put('B', 254, 214, d=74); t.put('A', 332, 150, d=74)   # B below the Y pad, so the hands can come in
    t.put('Rotate', 252, 290, side='r'); t.put('Start', 334, 290, side='r')

# -- number keypads ---------------------------------------------------------------------------------------
@lay('Keypad', 322, 'keypad')
def _(t):
    # as the Atari 5200: stick and fire on top, the keypad in rows below (fire under the thumb, Michael 2026-12-11)
    t.put('joy', 91, 100, B=150)
    t.put('Fire L', 222, 134, d=80); t.put('Fire R', 312, 70, d=80)    # one size, as the pad's side buttons (review round 2)
    keypad(t, ['123456', '789*0#'], 224)

@lay('Intellivision', 382, 'keypad')
def _(t):
    # as the Atari 5200: stick and fire on top, the keypad in rows below (fire under the thumb, Michael 2026-12-11)
    t.put('stick', 91, 100, B=150)
    t.put('Top', 268, 54, d=68); t.put('Side L', 228, 144, d=68); t.put('Side R', 328, 130, d=68)   # one size, 14 over the tray (review round 2)
    keypad(t, ['123456', ['7', '8', '9', 'Clear', '0', 'Enter']], 228)
    t.row(['k:Pause', 'k:Swap hands'], 346, 40, 140, gap=12)   # 12 under the tray, as every group (review round 3: 6)

@lay('Arcadia', 382, 'keypad')
def _(t):
    # as the Atari 5200: stick and fire on top, the keypad in rows below (fire under the thumb, Michael 2026-12-11)
    t.put('stick', 91, 100, B=150)
    t.put('Fire', 282, 100, d=108)
    keypad(t, ['123456', ['7', '8', '9', 'CL', '0', 'EN']], 228)
    t.row(['k:Option A', 'k:Option B', 'k:Start'], 346, 40, 114, gap=12)   # 12 under the tray, as every group (review round 3: 6)

@lay('SCV', 382, 'keypad')
def _(t):
    # as the Atari 5200: stick and fire on top, the keypad in rows below (fire under the thumb, Michael 2026-12-11).
    # Its digits in order, its own last row 0 CL EN after 7 8 9 (review A2: the rows were 7 8 9 4 5 6 / 1 2 3 ...)
    t.put('stick', 91, 100, B=150)
    t.put('Fire L', 226, 142, d=74); t.put('Fire R', 312, 80, d=92)
    keypad(t, ['123456', ['7', '8', '9', '0', 'CL', 'EN']], 228)
    t.row(['k:Start', 'k:Pause', 'k:TV keypad'], 346, 40, 114, gap=12)   # 12 under the tray, as every group (review round 3: 6)

@lay('Jaguar', 357, 'keypad')
def _(t):
    # Pause and Option apart, their sockets 16 clear and off the rim (review A20: one figure-of-eight socket under
    # the stripe), over C B A; 16 taller, so C stands 14 over the keypad's tray and the D-pad's well clear of Pause
    # (review round 2: 8 and 6)
    t.put('dpad', 89, 134, s=140)
    t.put('C', 203, 179, d=60); t.put('B', 272, 140, d=60); t.put('A', 341, 101, d=60)
    t.put('Pause', 190, 34, w=68, side='l'); t.put('Option', 274, 34, w=68, side='r')   # one each side: over the D-pad's well, Pause moves with it
    keypad(t, ['123456', '789*0#'], 259)

@lay('Odyssey2', 336, 'keypad')
def _(t):
    t.put('joy', 91, 100, B=150)
    t.put('Action', 298, 84, d=100)
    t.put('k:Keyboard', 298, 172, w=104, h=40, side='r')
    keypad(t, ['123456', ['7', '8', '9', 'Clear', '0', 'Enter']], 238)   # 12 under the Keyboard key (review round 2: 7)

@lay('StudioII', 318, 'keypad')
def _(t):
    # Reset off the rim, each keypad's heading inside its tray, the trays 12 off every edge (review A11)
    t.put('k:Reset', 195, 34, w=150, h=44, side='c')
    for keys, cx, side, head in ((['1', '2', '3', '4', '5', '6', '7', '8', '9', '0'], 103, 'l', 'Keypad A'),
                                 (['1#2', '2#2', '3#2', '4#2', '5#2', '6#2', '7#2', '8#2', '9#2', '0#2'], 287, 'r', 'Keypad B')):
        t.panel(0, cx, 186, 166, 240, side=side)             # 20 from the sides, 18 apart (review round 2: 12 and 10)
        t.text_at[head] = (cx, 80, side)
        for i, k in enumerate(keys):
            r, c = divmod(i, 3)
            t.put('k:' + k, cx + (c - 1) * 52 if i < 9 else cx, 115 + r * 52, w=46, h=46, side=side)

# -- home computers and the pointer -----------------------------------------------------------------------
@lay('Computer', 370, 'computer')
def _(t):
    t.put('joy', 91, 104, B=150)
    t.put('Fire', 312, 84, d=96); t.put('2', 226, 150, d=70)
    # Joy port at the end of the F row, wide enough for its words (review round 2: it was 66, its legend to the edges)
    t.row(['k:F1', 'k:F3', 'k:F5', 'k:F7', 'k:Joy port'], 228, 42, [62] * 4 + [82], gap=7)
    t.row(['k:Space', 'k:Return', 'k:Run/Stop'], 280, 42, [140, 104, 104], gap=8)
    t.row(['k:Y', 'k:N', 'k:1', 'k:2', 'k:3', 'k:4'], 332, 42, 52, gap=8)

def mousepart(t, y):
    t.put('trackpad', 195, y, w=362, h=100)
    t.put('k:Left click', 102, y + 80, w=176, h=40); t.put('k:Right click', 288, y + 80, w=176, h=40)

@lay('Amiga', 460, 'computer')
def _(t):
    # keys on top, mouse pad in the middle, stick and fire at the bottom where the thumbs are
    t.row(['k:Space', 'k:Return', 'k:Esc', 'k:Play'], 34, 42, [124, 88, 62, 64], gap=8)
    t.row(['k:F1', 'k:F2', 'k:Y', 'k:N', 'k:1', 'k:2'], 84, 42, 54, gap=8)
    mousepart(t, 166)
    t.put('joy', 85, 352, B=140)
    t.put('1', 292, 328, d=84); t.put('2', 200, 402, d=56, side='r'); t.put('3', 272, 416, d=52); t.put('4', 342, 398, d=52)

@lay('AtariST', 460, 'computer')
def _(t):
    t.row(['k:Space', 'k:Return', 'k:Esc', 'k:F1'], 34, 42, [124, 88, 62, 64], gap=8)
    t.row(['k:F10', 'k:Y', 'k:N', 'k:1', 'k:2', 'k:3'], 84, 42, 54, gap=8)
    mousepart(t, 166)
    t.put('joy', 85, 352, B=140)
    t.put('Fire', 300, 334, d=96)
    t.put('k:Mouse', 239, 418, w=70, h=40, side='r'); t.put('k:Keyboard', 328, 418, w=96, h=40, side='r')   # the longer word on the wider key (review round 3)

@lay('MSX', 406, 'computer')
def _(t):
    # keys on top (arrows as an upside-down T), stick and the two buttons at the bottom where the thumbs are
    t.row(['k:F1', 'k:F2', 'k:F3', 'k:F4', 'k:F5', 'k:Keyboard'], 34, 40, [47] * 5 + [97], gap=6)   # Keyboard ends the F row, as sideways (review round 2), its word 14 clear of the key's sides (round 3: 4)
    t.put('k:▲', 104, 92, w=56, h=40, side='c')
    for n, x in (('k:◀', 42), ('k:▼', 104), ('k:▶', 166)): t.put(n, x, 138, w=56, h=40, side='c')
    t.put('k:Esc', 247, 92, w=82, h=40); t.put('k:Stop', 335, 92, w=82, h=40)
    t.put('k:Y', 247, 138, w=82, h=40); t.put('k:N', 335, 138, w=82, h=40)
    t.row(['k:Space', 'k:Return', 'k:1', 'k:2', 'k:3'], 186, 42, [120, 82, 46, 46, 46])
    t.put('joy', 88, 306, B=146)
    t.put('A', 322, 278, d=86); t.put('B', 230, 338, d=70)

@lay('Pointer', 300, 'computer')
def _(t):
    t.put('trackpad', 195, 94, w=362, h=164)
    t.put('k:Left click', 102, 208, w=176, h=46); t.put('k:Right click', 288, 208, w=176, h=46)
    t.row(['k:Esc', 'k:Space', 'k:F5 · Menu', 'k:Enter'], 262, 42, [70, 80, 104, 80], gap=8)   # (review round 2: F5 · Menu ran to its key's edges)

# -- two screens --------------------------------------------------------------------------------------------
@lay('DS', 327, 'twoscreen')
def _(t):   # the DS's buttons only (review idea 19): the touch screen is the picture's Touch, or the bar's beside a TV
    o = O
    t.sh2('L', 'R')
    t.put('dpad', 91, o + 98, s=144)
    t.dia('X', 'A', 'B', 'Y', 291, o + 98, 53, 56)   # X's socket 12 under R's (review round 2: 6)
    t.put('Select', 104, o + 218, w=60, side='l'); t.put('Screens', 195, o + 218, w=60, side='c'); t.put('Start', 286, o + 218, w=60, side='r')

@lay('3DS', 381, 'twoscreen')
def _(t):   # the 3DS's buttons only (review idea 19): the touch screen is the picture's Touch, or the bar's beside a TV
    o = O   # a New 3DS (2026-12-11): ZL / ZR beside L / R, the C-Stick up and to the left of X as on the console
    t.sh4('ZL', 'L', 'R', 'ZR')
    t.put('stick', 82, o + 66, B=116)
    t.put('stick#2', 220, o + 56, B=100)
    t.text_at['C'] = (178, o + 78, 'r')   # beside the nub upright (sideways it is above it, clear of the phone's lower screen)
    t.dia('X', 'A', 'B', 'Y', 296, o + 156, 50, 52)
    t.put('dpad', 84, o + 212, s=130)
    t.put('Select', 252, o + 270, w=58, side='r'); t.put('Start', 332, o + 270, w=58, side='r')   # 13 under B's socket (review round 2: 5)

# ---- the picture shape each family's placeholder gets on the board (an assumption, not the app's table) --
SHAPE = {'Default': (16, 9), 'Wii': (16, 9), 'WiiU': (16, 9), 'Switch': (16, 9), 'PS4': (16, 9), 'Xbox': (16, 9), 'PSP': (16, 9), 'PSVita': (16, 9),
         'GameBoy': (10, 9), 'GBA': (3, 2), 'DS': (4, 3), '3DS': (5, 3), 'VirtualBoy': (12, 7), 'NGP': (20, 19), 'Lynx': (8, 5),
         'WonderSwan': (14, 9), 'Vectrex': (5, 6), 'PokemonMini': (3, 2), 'Supervision': (1, 1)}
GROUPS = [('plain', 'Plain pads', 'A D-pad or stick on the left, the buttons on the right, Start and Select underneath.'),
          ('shoulders', 'Pads with shoulder buttons', 'The same body with the shoulder buttons in a row on top.'),
          ('six', 'Six face buttons', 'Two rows of three on the right.'),
          ('twin', 'Two sticks', 'Shoulders and triggers in one row on top. Upper row: the left stick or D-pad (as on the real pad) and the face buttons. Lower row: the other two, set wide apart. Home, Select and Start in the middle. Wii U keeps its own order, sticks on top. The lower row sits low; only your thumbs can judge it.'),
          ('stick', 'One stick and more', 'N64, GameCube, Dreamcast, PSP: each keeps its own shape.'),
          ('joystick', 'Joysticks and arcade', 'An arcade stick on the left, the fire buttons on the right, the console\'s own keys underneath.'),
          ('keypad', 'Number keypads', 'The keypad sits beside the stick when the right side is free, otherwise as two rows of six underneath.'),
          ('computer', 'Home computers and the pointer', 'The Commodore face has stick and fire on top, keys below. Amiga, Atari ST and MSX are taller, so they turn it round: keys on top, the mouse pad (Amiga, Atari ST) in the middle, stick and fire at the bottom where the thumbs are. The point-and-click face is mouse pad and keys only.'),
          ('twoscreen', 'DS and 3DS', 'Only the top screen is shown, cut out of the picture the same way as the black bars, so the picture is full width. The lower screen is not shown; the touch controls still reach it.')]

def build():
    os.makedirs(OUT, exist_ok=True)
    meta, faces, inks = [], {}, {}
    for bd in BOARDS:
        if bd.bkey not in LAY: raise SystemExit('no upright layout for ' + bd.bkey)
        H, fn = LAY[bd.bkey]
        t = Tall(bd, H); fn(t); t.finish()
        bad = t.b.ink_problems()   # every label reads on what it sits on (gen_pads Board.ink_problems)
        if bad: raise SystemExit('%s upright:\n  ' % bd.bkey + '\n  '.join(bad))
        with open(os.path.join(OUT, 'pad_%s_tall.html' % bd.bkey), 'w', encoding='utf-8', newline='\n') as f: f.write(t.html())
        with open(os.path.join(OUT, 'pad_%s_tall.json' % bd.bkey), 'w', encoding='utf-8') as f:
            json.dump(t.json(), f, separators=(',', ':'), ensure_ascii=False)
        meta.append({'key': bd.bkey, 'title': bd.title.replace('Pad · ', ''), 'short': bd.title_short, 'systems': bd.systems, 'shell': bd.shell,
                     'h': H, 'group': GROUP[bd.bkey], 'shape': SHAPE.get(bd.bkey, (4, 3))})
        faces[bd.bkey] = t; inks[bd.bkey] = t.ink()
    with open(os.path.join(OUT, '_meta.json'), 'w', encoding='utf-8') as f: json.dump({'groups': GROUPS, 'families': meta}, f, indent=1, ensure_ascii=False)
    with open(os.path.join(OUT, '_ink.json'), 'w', encoding='utf-8') as f: json.dump(inks, f, separators=(',', ':'), ensure_ascii=False)
    print('%d upright faces -> %s' % (len(meta), OUT))
    return meta

if __name__ == '__main__':
    build()
    import make_board
    make_board.main()
