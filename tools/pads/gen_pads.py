# Generates the phone-controller boards (Pad*.dc.html) for the "Arcade TV redesign" canvas and pads.json,
# the spec the phone page (app/assets/phone.html) is built from. Design size 844x390 (landscape phone).
# Usage: python gen_pads.py <out_root>   -> <out_root>/project/Pad*.dc.html + pads.json beside this file
import json, os, re, sys, math
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import kit   # the part kit: every part's drawing (kit.py, beside this file) and the shared stylesheet (app/assets/pad_kit.css)

W, H = 844, 390
OUT = sys.argv[1] if len(sys.argv) > 1 else '.'

# ---- colour ---------------------------------------------------------------------------------------------------
def rgb(h): h = h.lstrip('#'); return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))
def hexc(t): return '#%02X%02X%02X' % tuple(max(0, min(255, int(round(v)))) for v in t)
def shade(h, f):
    r, g, b = rgb(h)
    if f >= 0: return hexc((r + (255 - r) * f, g + (255 - g) * f, b + (255 - b) * f))
    return hexc((r * (1 + f), g * (1 + f), b * (1 + f)))
def mix(a, b, f): return hexc(tuple(x + (y - x) * f for x, y in zip(rgb(a), rgb(b))))
def lum(h):
    r, g, b = [v / 255 for v in rgb(h)]
    f = lambda c: c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b)
def contrast(a, b):
    la, lb = lum(a), lum(b)
    return (max(la, lb) + .05) / (min(la, lb) + .05)

def _lin(c): return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
def _gam(c): return 12.92 * c if c <= 0.0031308 else 1.055 * c ** (1 / 2.4) - 0.055
def oklab(h):
    r, g, b = [_lin(v / 255) for v in rgb(h)]
    l = (0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b) ** (1 / 3)
    m = (0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b) ** (1 / 3)
    s = (0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b) ** (1 / 3)
    return (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s, 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
def from_oklab(L, a, b):
    l, m, s = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3, (L - 0.1055613458 * a - 0.0638541728 * b) ** 3, (L - 0.0894841775 * a - 1.2914855480 * b) ** 3
    lin = (4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
           -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)
    return hexc([_gam(max(0., min(1., v))) * 255 for v in lin])

# Light consoles toned down (Michael, 2026-12-13: "Tone the light consoles down to a soft grey-tinted version, so they
# don't glare"). One rule for every colour a face is drawn in (its shell, and every cap, key, plate and trackpad, so
# the light parts keep their order against the body): above a lightness knee, lightness is compressed toward it in
# OKLab, keeping the hue and the chroma, so a white shell becomes a soft grey of its own tint. Greys, creams and pastels
# (low chroma) get the whole rule; saturated colours (Pico yellow, a yellow Y) only a touch of it. Dark and mid colours
# are untouched. Applied once, where a colour enters the drawing (board(), each primitive: Board.calm); the json keeps
# the family's own colour for its controls, and the calmed shell (the page's bar and its edges are painted in it).
# A part on a dark or a coloured body (cream keys on the Pico's yellow, white caps on black) is only taken off pure
# white (PART_KNEE): calmed to the body's grey it would go dull against a body that was not calmed.
# Knee .72, slope .55 (part 2, 2026-12-13: a white shell had come out a flat mid-grey, OKLab L .82, an Xbox .79): white
# now sits at L .87, the Xbox .84, the Wii .85, the SNES .78; still well under white. BODY_MIN: which shells count as
# calmed (their parts take the whole rule), kept where it was so the same consoles are calmed.
CALM_KNEE, CALM_SLOPE, PART_KNEE, BODY_MIN = .72, .55, .84, .62
def calm(h, knee=CALM_KNEE):
    if not isinstance(h, str) or not re.match(r'#[0-9A-Fa-f]{6}$', h): return h
    L, a, b = oklab(h)
    if L <= knee: return h.upper()
    w = max(.25, min(1., (.10 - math.hypot(a, b)) / .06))
    return from_oklab(L - w * (L - knee) * (1 - CALM_SLOPE), a, b)

def calmed_body(shell):
    # a shell that calm() toned down (light and low in chroma): its parts take the whole rule
    L, a, b = oklab(shell)
    return L > BODY_MIN and math.hypot(a, b) < .07

# The ink for a label on a surface: a deep or a pale tone of the surface's own hue (as a console's own print is),
# whichever polarity reads better, stepped further until it reaches 4.5:1 (pure black or white at worst: one of them
# always does). Review 2026-12-13 X3: the old rule switched to dark text only above luminance .33, so mid-tone caps
# (a yellow Y, pink Loopy caps) got white text under 3:1.
def ink(bg):
    dark = [shade(bg, -f) for f in (.76, .82, .88, .94)] + ['#000000']
    light = [shade(bg, f) for f in (.90, .95)] + ['#FFFFFF']
    order = (dark, light) if contrast(dark[0], bg) >= contrast(light[0], bg) else (light, dark)
    for steps in order:
        for c in steps:
            if contrast(c, bg) >= 4.5: return c
    return '#000000' if contrast('#000000', bg) >= contrast('#FFFFFF', bg) else '#FFFFFF'
def soft(c, bg, target=7.0):
    # the same ink, quieter: blended toward the surface while it keeps `target` (printed captions, not button letters)
    best = c
    for i in range(1, 20):
        t = mix(c, bg, i * .05)
        if contrast(t, bg) < target: break
        best = t
    return best
def reach(c, bg, need=4.5):
    # a requested colour (a console's own printed colour), moved toward the ink until it reads: the hue stays
    if contrast(c, bg) >= need: return c
    toward = ink(bg)
    for i in range(1, 21):
        t = mix(c, toward, i * .05)
        if contrast(t, bg) >= need: return t
    return toward
def emboss(fg): return '0 1px 0 rgba(255,255,255,.30)' if lum(fg) < 0.3 else '0 1px 2px rgba(0,0,0,.40)'

# ---- type: one voice on every face (review 2026-12-13: X2, B5, C1, N12, A4, S6) ---------------------------------------
# The pages draw the faces in Roboto (Android's own; phone.html and touchpad.html name it), so the faces name it too.
FONT = 'Roboto, system-ui, sans-serif'
BTN_RESET = 'border: 0; padding: 0; margin: 0; cursor: pointer; font-family: %s; font-weight: 700; display: flex; align-items: center; justify-content: center; ' % FONT
# Every label is drawn in one of these roles, and only through them (Board.text, pill, key, btn, shoulder, kidney).
# Case: words printed on the shell in capitals; words on keys and buttons in Title Case; letters and symbols as the
# console has them. Sizes are design px, tracking em.
CAPTION = dict(size=11, track=.12, upper=True)    # printed on the shell: pill captions, Start under a round Start, panel titles
MARK = dict(size=13, track=.30, upper=True)       # a console's wordmark (VECTREX): a logo, decoration only
LEGEND = dict(size=16, track=.04, upper=False)    # a button's letter printed beside it on the shell (NES B A, SNES, Game Boy)
KEY = dict(size=14, track=.04, upper=False)       # on keys and inside pills: one size, shrinking only where a word cannot fit
SHOULDER = dict(size=14, track=.06, upper=False)  # on shoulder buttons and triggers
WORD = (15, 15)              # a word on a round button: one size (review round 2: Fire was 17 on the 2600, 15 on the 5200)
GLYPHS = (18, 22, 26, 30)    # a letter or digit on a round button: the step nearest .40 of the cap
CAP_INK = 4.5                # contrast every label needs under 19 px (3:1 at 19 and over; a drawn symbol 3:1)
# A key that switches something of the app or the emulator (Board.key role 'util'): one deep, quiet violet of the app's
# own family on every face, its legend in its ink. Quiet on purpose: the only bright key a face may have besides its main
# buttons is the one that starts a game (review X11).
UTIL = '#4A4468'
SMALLW = {'a', 'an', 'and', 'at', 'by', 'for', 'in', 'of', 'on', 'or', 'the', 'to', 'with'}
def title(s):
    return ' '.join(w if (i and w.lower() in SMALLW) else w[:1].upper() + w[1:] for i, w in enumerate(s.split(' ')))
def glyph_step(px):
    return min(GLYPHS, key=lambda g: (abs(g - px), g))
# advance widths (em) of a bold sans, Segoe UI Bold (a little wider than Roboto Bold, so a fit here fits on a phone)
ADV = {'a': .538, 'b': .62, 'c': .48, 'd': .619, 'e': .541, 'f': .383, 'g': .619, 'h': .602, 'i': .284, 'j': .284, 'k': .559,
       'l': .284, 'm': .916, 'n': .605, 'o': .611, 'p': .62, 'q': .619, 'r': .398, 's': .44, 't': .389, 'u': .605, 'v': .542,
       'w': .797, 'x': .552, 'y': .538, 'z': .479, 'A': .703, 'B': .641, 'C': .624, 'D': .737, 'E': .532, 'F': .52, 'G': .711,
       'H': .766, 'I': .317, 'J': .445, 'K': .649, 'L': .511, 'M': .957, 'N': .79, 'O': .758, 'P': .614, 'Q': .758, 'R': .653,
       'S': .561, 'T': .586, 'U': .723, 'V': .667, 'W': 1.005, 'X': .655, 'Y': .607, 'Z': .607, ' ': .276, '/': .443,
       '·': .271, '.': .271, '-': .404, '+': .707, '*': .455, '#': .592, "'": .293}
def text_w(s, fs, track=0., upper=False):
    s = s.upper() if upper else s
    return sum(ADV.get(ch, .58) for ch in s) * fs + track * fs * len(s)

# Arrows are drawn, never taken from a font (review X7, B14, N10: ▲▶▼◀ came from a fallback font, unlike the D-pad's
# drawn arrows): ARROWS maps each to a SYMS entry in the D-pad's triangle proportions (base 1.25 x height).
ARROWS = {'▲': 'au', '▶': 'ar', '▼': 'ad', '◀': 'al'}
NOFONT = re.compile('[←-⇿■-◿]')   # arrow and geometric-shape characters: never in a drawn label

# A console's own finish, drawn in the backdrop under every control. At most one per console, and only one a player
# would name (Michael, 2026-12-13: "Keep at most one signature detail per console where it's iconic: the Atari
# woodgrain, the NES black panel, the SNES purple"); the plates, the light bar and the grille are the faces' own pieces.
#   ('wood', from_bottom_px, height_px)          a woodgrain band, edge to edge (Atari 2600: its switches sit on it)
#   ('stripe', colour, from_bottom_px, height_px) a painted band, edge to edge (Virtual Boy: red on black)
#   ('flash', corner, w, h, at)                   the ZX Spectrum's rainbow: four abutting stripes, red, yellow, green,
#                                                 cyan, leaning 24 degrees, across a corner box (corner 'br' / 'tr'),
#                                                 starting `at` % along it and running off the stage's edges (review C16)
FLASH = ('#D8302F', '#E0B526', '#3E9B4F', '#2EA8D0')
def trim_css(trims):
    out = []
    for t in trims:
        k = t[0]
        if k == 'flash':
            corner, w, h, at = t[1:5]; st = 6.5
            stops = ', '.join('%s %.1f%% %.1f%%' % (c, at + i * st, at + (i + 1) * st) for i, c in enumerate(FLASH))
            # 'br': leaning as on the case, off the foot and the right edge. 'tr': a sash across the corner, from the top
            # edge to the right edge (review round 2: leaning the same way there it ran off the top only and ended in
            # mid-air, a free parallelogram); its stripes lie along the box's diagonal
            out.append('linear-gradient(%s, rgba(0,0,0,0) %.1f%%, %s, rgba(0,0,0,0) %.1f%%) right 0 %s 0 / %dpx %dpx no-repeat'
                       % ('114deg' if corner == 'br' else 'to top right', at, stops, at + 4 * st, 'bottom' if corner == 'br' else 'top', w, h))
        elif k == 'stripe':
            out.append('linear-gradient(%s, %s) left 0 bottom %dpx / 100%% %dpx no-repeat' % (t[1], t[1], t[2], t[3]))
        elif k == 'wood':
            out.append('linear-gradient(180deg, rgba(255,255,255,.16) 0 1px, rgba(0,0,0,.30) 1px 2px, rgba(0,0,0,0) 2px, rgba(0,0,0,0) 70%%, rgba(0,0,0,.22) calc(100%% - 2px), rgba(0,0,0,.45) calc(100%% - 1px)) left 0 bottom %dpx / 100%% %dpx no-repeat' % (t[1], t[2]))
            # one smooth walnut tone with a few long soft streaks, nothing repeating (review round 2: the repeating
            # stripes showed a seam every 40 px, the most code-drawn surface left)
            out.append('linear-gradient(179.2deg, #6A4021 0%%, #5C361A 16%%, #6F4524 31%%, #61391C 47%%, #6B4222 63%%, #58331A 80%%, #633A1D 100%%) left 0 bottom %dpx / 100%% %dpx no-repeat' % (t[1], t[2]))
        else:
            raise ValueError('unknown trim %r' % (k,))
    return ''.join(c + ', ' for c in out)

# The face's backdrop (Michael, 2026-12-13: "Make each background a smooth tone of the console's colour ... Drop the
# invisible grain, the edge shading"): one gentle top-lit tone of the shell, under the console's one finish. No side
# lobes, no vignette, no grain, no outline line (it ran into the shoulder sockets: review N13, C17). The same for the
# sideways faces (Board.phone_html) and the upright ones (gen_tall Tall.html).
def backdrop(shell, trims):
    return ('<div class="stagebg" style="position: absolute; inset: 0; background: %slinear-gradient(180deg, %s, %s 46%%, %s)"></div>'
            % (trim_css(trims), shade(shell, .05), shell, shade(shell, -.07)))

class Board:
    def __init__(self, key, title, shell, accent='#C08CFF'):
        self.bkey, self.title, self.shell, self.accent = key, title, shell, accent
        self.parts, self.spec, self.boxes = [], [], []
        self.trims = []   # the console's own finish, drawn in the backdrop: trim_css()
        self.surf = []    # what is drawn where, in drawing order (plates, caps, keys): surface()
        self.labels = []  # every label drawn, for the contrast check in check(): {what, fs, fg, bg[, need]}
        self.caps = []    # the lettered round buttons, sized together per cluster: _retype()
        self.knee = CALM_KNEE if calmed_body(shell) else PART_KNEE   # self.calm(): how far this body's parts are toned down
        self.drawn = []   # what is drawn round each control (sockets, rings, collars, caps, captions): drawn_problems()
        self.plates = []  # the plates controls sit on (panel()): no plate's edge runs through a control's drawing
        self.hands = {}   # a key that belongs to one hand (its n -> 'l' / 'r'): it moves with that hand (sided_parts)
        self.kit = kit.Kit(shell, prefix='k%s_' % re.sub(r'[^A-Za-z0-9]', '', key))   # draws every part (svg ids unique per face)
        self.inkq = []    # each cap's legend, its ink settled per cluster once the face is drawn: finish()
        self.finished = False
        self.dpad_sk = 11   # the D-pad's well round it (today's s + 22); gen_tall draws upright faces with 7
        self.sheen = 0.0    # a soft sheen on the face buttons where the real ones are glossy (the SNES: .10)
        self.keysys = False # the console's keys are low system keys (the Atari 2600's switches)
        # the sideways shoulder row: its sockets start 12 under the page's bar (review round 2: 6 under it, every row
        # looked jammed against the bar). A bar of height h sits at SHOULDER_ROW + (h - 34) / 2 or lower; gen_tall: 0
        self.shoulder_row = SHOULDER_ROW

    def calm(self, c):
        return calm(c, self.knee)

    # one drawn shape, as a rounded rectangle: centre, size, corner radius, turn (degrees). own: the control it belongs
    # to (its n; by default the control being drawn, whose spec comes next), None for printed text (the nearest control
    # owns it), 'deco' for an engraving or a printed detail. kind: 'sock' (a socket, ring, well, collar or plate round
    # a control), 'cap' (the control itself), 'cap-text' (a caption printed with its control), 'text', 'deco'.
    def ink_at(self, kind, cx, cy, w, h, r=0, ang=0, own=-1):
        r = max(0., min(float(r), w / 2, h / 2))
        self.drawn.append(dict(own=len(self.spec) if own == -1 else own, kind=kind, cx=cx, cy=cy, hw=w / 2 - r, hh=h / 2 - r, ang=ang, r=r))

    def add(self, html, box=None, spec=None, name=''):
        if spec:
            spec['n'] = len(self.spec)
            html = html.replace('<button ', '<button data-c="%d" ' % spec['n'], 1)
        self.parts.append(html)
        if box: self.boxes.append((name, box))
        if spec: self.spec.append(spec)

    # what a point of the face is drawn on: (colour, the cap's size if it is a round cap); the shell if nothing
    def surface(self, x, y):
        for kind, (cx, cy, w, h, ang), col, capd in reversed(self.surf):
            a = math.radians(-ang); dx, dy = x - cx, y - cy
            lx, ly = dx * math.cos(a) - dy * math.sin(a), dx * math.sin(a) + dy * math.cos(a)
            if (kind == 'ell' and (lx / (w / 2)) ** 2 + (ly / (h / 2)) ** 2 <= 1) or (kind == 'box' and abs(lx) <= w / 2 and abs(ly) <= h / 2):
                return col, capd
        return self.shell, None

    # drawn arrows in a label (ARROWS), sized to its type
    def glyphs(self, s, fs, color):
        return ''.join((SYMS[ARROWS[ch]] % {'c': color, 's': round(fs * 1.15)}).replace('<svg ', '<svg style="display: inline-block; vertical-align: -.16em; margin: 0 .06em" ', 1)
                       if ch in ARROWS else ch for ch in s)

    # ---- primitives (x, y = centre) ----
    # Every part is drawn by the part kit (kit.py: "Tactile", matte, Michael 2026-12-13): one light from the top, 12
    # degrees left; matte plastics shaded by form; a socket cut round each control in the colour under it. The kit's
    # shared rules are app/assets/pad_kit.css (written below); a part carries only its colours, as CSS variables. What
    # this class adds round it is the face's own bookkeeping: the json spec, data-c (Board.add), what is drawn where
    # (ink_at: the socket the kit cuts, sk round the cap), the colour each point sits on (surface), the labels' type
    # (_retype) and their ink (finish: one ink per cluster, every label read against what it sits on).
    def under(self, x, y):
        # the colour a part sits on: the shell, a plate, a dish or a groove
        return self.surface(x, y)[0]

    def kit_vars(self, html):
        # the ink and its emboss a part was drawn with (its root's --ink / --ts)
        m = re.search(r'--ink:([^;]+);--ts:([^;]+);', html)
        return {'ink': m.group(1), 'ts': m.group(2)} if m else {'ink': '#000000', 'ts': ''}

    def _inkq(self, part, color, group, fixed, lab, v):
        # a cap's legend ink, settled in finish() once the whole face is drawn (kit.cluster_pol needs the cluster)
        self.inkq.append(dict(part=part, color=color, group=group, fixed=fixed, lab=lab, ink=v['ink'], ts=v['ts']))

    def finish(self):
        # One ink per cluster (the face buttons with letters and the kidneys, the N64 C buttons, the shoulders): the
        # polarity whose worst cap reads best (kit.cluster_pol), so no cluster mixes black and white letters. A console's
        # own coloured print stays (fixed). Every legend then reads against its cap, or takes today's ink() (4.5:1).
        if self.finished: return self
        self.finished = True
        # A jewel cap (one of a colour a player names: the red, green, blue and yellow face buttons) takes the jewel rule
        # on every face (review round 2, S5: green caps had white letters on one face and black on the next): a white
        # letter with a dark emboss where white reads, else a deep shade of the cap's own hue (yellow: a deep amber).
        def jewel(q):
            return q['group'] and not q['fixed'] and kit.coloured(q['color'])
        groups = {}
        for q in self.inkq:
            if q['group'] and not q['fixed'] and not jewel(q): groups.setdefault(q['group'], []).append(q)
        pols = {g: kit.cluster_pol([q['color'] for q in qs]) for g, qs in groups.items()}
        for q in self.inkq:
            lab = q['lab']
            need = (lab.get('need') or (CAP_INK if lab['fs'] < 19 else 3.0)) if lab is not None else 3.0
            if jewel(q):
                L_, C_, h_ = kit.lch(q['color'])
                new = '#FFFFFF' if contrast('#FFFFFF', q['color']) >= need else kit.from_lch(.27, min(C_, .09), h_)
            else:
                new = q['fixed'] or (kit.ink_pol(q['color'], pols[q['group']]) if pols.get(q['group']) else kit.ink_for(q['color']))
            if lab is not None and not q['fixed']:
                if contrast(new, q['color']) < need: new = ink(q['color'])
            if lab is not None: lab['fg'] = new
            if new != q['ink']:
                old = '--ink:%s;--ts:%s;' % (q['ink'], q['ts'])
                assert old in self.parts[q['part']], (self.bkey, old)
                self.parts[q['part']] = self.parts[q['part']].replace(old, '--ink:%s;--ts:%s;' % (new, kit.ink_ts(new, q['color'])), 1)
        return self

    def panel(self, x, y, w, h, color, r=16, angle=0, inset=True, extra='', kind=None, og=None):
        # a plate the controls sit on, in its own colour: recessed (kit 'in', today's inset) or raised ('up'). Not drawn
        # over the game; og='line': a faint outline there (the WonderSwan's plates: each group of four reads as one pad).
        # Such a plate is not "deco": the pages hide every .deco over the game (touchpad.html), which hid its outline
        # too (review round 3); pad_kit.css draws it as a line there (.ogo)
        color = self.calm(color)
        self.add(self.kit.panel(x, y, w, h, color, r, angle, kind or ('in' if inset else 'up'), sh=self.under(x, y), cls=' ogo' if og == 'line' else ' deco'))
        self.surf.append(('ell' if r == '50%' else 'box', (x, y, w, h, angle), color, None))
        self.plates.append(dict(cx=x, cy=y, w=w, h=h, r=min(w, h) / 2 if r == '50%' else float(r), ang=angle))

    def text(self, x, y, s, size=None, color=None, weight=None, spacing=None, angle=0, deco=False, role=None, og=True):
        # Printed on the face, in a type role: size, weight and tracking come from the role, never from the call
        # (size / weight / spacing are kept for the old calls and ignored). Role by default: the letter of a cap when it
        # sits on one (the upright SNES), a button's letter (LEGEND) when one or two characters, else a CAPTION. Colour:
        # the ink of what it sits on, softer for captions; a requested colour is the console's own print, moved toward
        # the ink until it reads. deco: an instruction, a wordmark or a panel's title, not a control's own label: the
        # pages hide it over the game (class "deco"), with the backdrop. og=False: printed on the shell only and hidden
        # over the game, where its control shows it on its cap instead (the SNES letters: btn ogl). Over the game every
        # printed label turns white (class "prn", pad_kit.css).
        bg, capd = self.surface(x, y)
        if role is None: role = 'cap' if capd else LEGEND if len(s) <= 2 else CAPTION
        st = dict(size=glyph_step(.40 * capd), track=0, upper=False) if role == 'cap' else role
        fs = st['size']; need = CAP_INK if fs < 19 else 3.0
        color = reach(color, bg, need) if color else ink(bg) if role == 'cap' else soft(ink(bg), bg)
        rot = ' rotate(%sdeg)' % angle if angle else ''
        cls = 'prn' + (' deco' if deco else '') + ('' if og else ' shl')
        self.add('<span class="%s" aria-hidden="true" style="position: absolute; left: %dpx; top: %dpx; transform: translate(-50%%, -50%%)%s; font-family: %s; font-size: %dpx; font-weight: 700; letter-spacing: %sem; color: %s; white-space: nowrap%s">%s</span>'
                 % (cls, x, y, rot, FONT, fs, st['track'], color, '; text-transform: uppercase' if st['upper'] else '', self.glyphs(s, fs, 'currentColor')))
        self.labels.append(dict(what='text "%s"' % s, fs=fs, fg=color, bg=bg))
        self.ink_at('deco' if deco else 'text', x, y, text_w(s, fs, st['track'], st['upper']), fs * (.74 if st['upper'] or s.isupper() or s.isdigit() else .9), ang=angle, own='deco' if deco else None)
        self.drawn[-1]['s'] = s

    def well(self, x, y, w, h, r='50%', depth=1.0):
        # a recess cut in what it is on (kit well); a control's own socket is drawn with the control
        self.ink_at('sock', x, y, w, h, min(w, h) / 2 if '%' in r else min(float(v) for v in re.findall(r'[\d.]+', r)))
        self.add(self.kit.well(x, y, w, h, r, sh=self.under(x, y), depth=depth))

    def btn(self, x, y, d, color, label, idx, lc=None, shape='round', pressed=False, sym=None, ring=None, well='round', fs=None, h=None, angle=0, aria=None, ogl=None, glyph=False):
        # Home (16) is the app's game menu, never the game's: it lives in each page's bar (Menu), not on the face
        # (Michael, 2026-12-09: "shouldnt it just go in the action bar?")
        if idx == 16: return
        hgt = h or d
        spec_color, color = color, self.calm(color)
        sh = self.under(x, y)
        m, small = min(d, hgt), d <= 48
        # 'pressed' showed a press on the design boards; on a real controller a button never looks held while it is not
        # (touchpad.html / phone.html light the one under the finger)
        # Its socket (kit): 4 round a small cap, d * .085 between 5 and 7 round a larger one, never wider than the well
        # this face was laid out with (6 round; a square well 8), so every gap the faces keep stays. A ring (a bezel) is
        # a socket too. No well and no ring: the cap sits straight on the shell or in a groove (the SNES).
        has_sock = well is not None or ring is not None
        sq = shape == 'square' or well == 'square'
        sk = 8 if well == 'square' else min(6, 4 if small else max(5, min(7, d * .085)))
        if has_sock: self.ink_at('sock', x, y, d + 2 * sk, hgt + 2 * sk, 18 if sq else (m + 2 * sk) / 2)
        self.ink_at('cap', x, y + 2, d, hgt + 4, 14 if shape == 'square' else m / 2, angle)   # the cap and its wall
        # the label: a drawn symbol (PlayStation, - +, Capture), the N64's C and its drawn arrow, a drawn letter (the
        # Wii's rounded lowercase, glyph=True), or a letter or a word whose size _retype() sets for its whole cluster
        ksym = kit.SYM_OF.get(label) if label else None
        if not label and aria == 'Capture': ksym = 'cap'
        if not label and aria in ('Home', 'Guide'): ksym = 'home'
        if sym and not lc: lc = ink(color)
        coloured = bool(lc) and kit.hls(lc)[2] > .35 and .25 < kit.hls(lc)[1] < .85
        fixed = lc if (sym or coloured) else None      # a console's own coloured print (PlayStation symbols, the Default's letters)
        kind, content, group = None, '', None
        if sym: content = kit.sym_svg(sym, lc, m * .46, ink=False)
        elif ksym in ('cu', 'cr', 'cd', 'cl'): content = kit.sym_svg(ksym, '', m * .24); group = 'c'
        elif ksym: content = kit.sym_svg(ksym, '', m * (.46 if small else .44))
        elif label:
            kind = 'word' if len(label) > 2 else 'glyph' if label.isalnum() else 'sign'
            group = 'face'
            if glyph and label in kit.GLYPHS:
                content = '<span class="lb" style="font-size: %dpx; letter-spacing: 0">%s</span>' % (GLYPHS[0], kit.glyph_svg(label))
            else:
                content = '<span class="lb" style="font-size: %dpx; letter-spacing: %sem">%s</span>' % (GLYPHS[0], .02 if kind == 'word' else 0, title(label) if kind == 'word' else label)
        part = len(self.parts)
        html = self.kit.btn(x, y, d, color, content, 'concave' if shape == 'concave' else 'convex', sh=sh, sock=has_sock, h=hgt,
                            sheen=self.sheen, sk=sk, ink=fixed, aria=aria or label or sym, radius='14px' if shape == 'square' else None,
                            sock_r='18px' if sq else None, ogl=ogl, angle=angle)
        v = self.kit_vars(html)
        self.add(html, box=(x - d / 2, y - hgt / 2, x + d / 2, y + hgt / 2), name=label or sym,
                 spec={'t': 'btn', 'x': x, 'y': y, 'd': d, 'h': hgt, 'shape': shape, 'color': spec_color, 'label': label, 'sym': sym, 'idx': idx, 'angle': angle})
        self.surf.append(('box' if shape == 'square' else 'ell', (x, y, d, hgt, 0), color, m))
        lab = None
        if sym or ksym:
            lab = dict(what='btn %s' % (aria or label or sym), fs=0, fg=fixed or v['ink'], bg=color, need=3.0)
            self.labels.append(lab)
        if kind:
            lab = dict(what='btn "%s"' % label, fs=GLYPHS[0], fg=v['ink'], bg=color)
            self.labels.append(lab)
            self.caps.append(dict(part=part, x=x, y=y, d=m, r=max(d, hgt) / 2, label=label, kind=kind, lab=lab))
            self._retype()
        if not sym: self._inkq(part, color, group, fixed, lab, v)

    def _retype(self):
        # Letters on round buttons, one size per cluster (review X2: "give every cap in one cluster the same size"): a
        # cluster is lettered buttons less than 50 apart and of like size (at most 1.35 x; - and + only with each other,
        # never with the face buttons beside them). Its size comes from its
        # smallest cap: letters the GLYPHS step nearest .40 of it (a sign, - or +, of .50), words WORD; where words and
        # letters share a cluster (the C64's 2 beside Fire), the letters stop at the second step, so neither shouts.
        cs = self.caps; grp = list(range(len(cs)))
        def root(i):
            while grp[i] != i: i = grp[i]
            return i
        for i in range(len(cs)):
            for j in range(i + 1, len(cs)):
                a, b = cs[i], cs[j]
                if (a['kind'] == 'sign') == (b['kind'] == 'sign') and math.hypot(a['x'] - b['x'], a['y'] - b['y']) - a['r'] - b['r'] <= 50 \
                        and max(a['d'], b['d']) / min(a['d'], b['d']) <= 1.35:
                    grp[root(i)] = root(j)
        for g in set(root(i) for i in range(len(cs))):
            ms = [c for i, c in enumerate(cs) if root(i) == g]
            dmin = min(c['d'] for c in ms); words = [c for c in ms if c['kind'] == 'word']
            wfs = WORD[1] if dmin >= 84 else WORD[0]
            for c in words:
                while wfs > 11 and text_w(title(c['label']), wfs, .02) > .74 * c['d']: wfs -= 1
            for c in ms:
                if c['kind'] == 'word': fs = wfs
                elif words: fs = min(GLYPHS[1], glyph_step(.40 * dmin))
                else: fs = glyph_step((.50 if c['kind'] == 'sign' else .40) * dmin)
                while fs > GLYPHS[0] and text_w(c['label'], fs) > .74 * c['d']: fs = max(g2 for g2 in GLYPHS if g2 < fs)
                c['lab']['fs'] = fs
                self.parts[c['part']] = re.sub(r'font-size: \d+px', 'font-size: %dpx' % fs, self.parts[c['part']], count=1)

    def pill(self, x, y, label, idx, color='#3A3A40', w=64, h=28, angle=0, under=True, lcol=None, ccol=None, shape=None, above=False):
        # one turned group (a zero-size wrapper: its place, its side and its turn): socket, pill and printed label turn
        # together. The label: printed under it on the shell as a CAPTION (in the ink of what it is printed on: the
        # shell, or a plate; it does not sink with the pill), or inside it as a KEY word
        spec_color, color = color, self.calm(color)
        sh = self.under(x, y)
        self.ink_at('sock', x, y, w + 10, h + 10, (h + 10) / 2, angle)
        if under:   # the caption, turned with the pill: its capitals' box
            a, cy0 = math.radians(angle), (h / 2 + 14.3) * (-1 if above else 1)   # above: printed over it (the NES, the DualShock 4)
            self.ink_at('cap-text', x - cy0 * math.sin(a), y + cy0 * math.cos(a), text_w(label, CAPTION['size'], CAPTION['track'], True), 8.2, 0, angle)
        fs = KEY['size']
        while not under and fs > 10 and text_w(title(label), fs, KEY['track']) > w - 12: fs -= 1
        inside, after = '', ''
        if not under:
            inside = '<span class="lb" style="font-size: %dpx; letter-spacing: %sem">%s</span>' % (fs, KEY['track'], title(label))
        else:
            a = math.radians(angle); ly = (h / 2 + 8 + CAPTION['size'] * .6) * (-1 if above else 1)   # the caption's middle, turned with the group
            bg, _ = self.surface(x - ly * math.sin(a), y + ly * math.cos(a))
            cc = reach(ccol, bg, CAP_INK) if ccol else soft(ink(bg), bg)   # ccol: the console's print (the DMG's navy)
            after = ('<span class="cpt" aria-hidden="true" style="%s; font-family: %s; font-size: %dpx; letter-spacing: %sem; color: %s">%s</span>'
                     % ('top: auto; bottom: calc(100% + 8px)' if above else 'top: calc(100% + 8px)', FONT, CAPTION['size'], CAPTION['track'], cc, self.glyphs(label, CAPTION['size'], 'currentColor')))
            self.labels.append(dict(what='pill caption "%s"' % label, fs=CAPTION['size'], fg=cc, bg=bg))
        part = len(self.parts)
        html = self.kit.pill(0, 0, w, h, color, angle, sh=sh, sk=5, inside=inside, after=after, turn=False, ink=lcol, aria=label, shape=shape)
        v = self.kit_vars(html)
        rot = 'transform: rotate(%sdeg); ' % angle if angle else ''
        self.add('<div style="position: absolute; left: %dpx; top: %dpx; width: 0; height: 0; %s">%s</div>' % (x, y, rot, html),
                 box=(x - w / 2, y - h / 2, x + w / 2, y + h / 2), name=label,
                 spec={'t': 'pill', 'x': x, 'y': y, 'w': w, 'h': h, 'color': spec_color, 'label': label, 'idx': idx, 'angle': angle})
        self.surf.append(('box', (x, y, w, h, angle), color, None))
        if not under:
            lab = dict(what='pill "%s"' % label, fs=fs, fg=v['ink'], bg=color)
            self.labels.append(lab)
            self._inkq(part, color, None, lcol, lab, v)

    def shoulder(self, x, y, w, h, label, idx, color, side='L', trig=False, pressed=False):
        # one plain rounded bar (a bumper or a trigger: only the corners differ), in a calm socket 4 round it
        if self.shoulder_row: y = max(y, self.shoulder_row + (h - 34) / 2)
        spec_color, color = color, self.calm(color)
        fs = SHOULDER['size']
        while fs > 11 and text_w(title(label), fs, SHOULDER['track']) > w - 16: fs -= 1
        self.ink_at('sock', x, y, w + 8, h + 8, 12 if trig else 10)
        part = len(self.parts)
        shown = title(label) if ' ' in label else label.upper()   # one word: capitals, as L, ZR and C (review round 2: "Shake")
        html = self.kit.shoulder(x, y, w, h, color, '<span class="lb" style="font-size: %dpx; letter-spacing: %sem">%s</span>' % (fs, SHOULDER['track'], shown),
                                 side, trig, sh=self.under(x, y), sk=4, aria=label)
        v = self.kit_vars(html)
        self.add(html, box=(x - w / 2, y - h / 2, x + w / 2, y + h / 2), name=label,
                 spec={'t': 'shoulder', 'x': x, 'y': y, 'w': w, 'h': h, 'color': spec_color, 'label': label, 'idx': idx, 'trigger': trig})
        self.surf.append(('box', (x, y, w, h, 0), color, None))
        lab = dict(what='shoulder "%s"' % label, fs=fs, fg=v['ink'], bg=color)
        self.labels.append(lab)
        self._inkq(part, color, 'sh', None, lab, v)

    def dpad(self, x, y, s, color, style='cross', pressed=None, idx=(12, 13, 14, 15)):
        # the kit's D-pads: a cross (or the Master System's, in a square-cornered well) in its round well, the Genesis /
        # Saturn disc, the PlayStation's four keys in a cross-shaped recess. Its well: dpad_sk round it (11 sideways,
        # today's s + 22; gen_tall 7). The page lights it: class "on" and data-dir (pad_touch.js dpadSet).
        color = self.calm(color)
        sk = self.dpad_sk
        if style == 'ps':   # the recess: two crossing bars (kit: arms .19 s each side of the middle, 1.05 s long)
            for w_, h_ in ((s * 1.05, s * .38), (s * .38, s * 1.05)): self.ink_at('sock', x, y, w_, h_, s * .065)
        else: self.ink_at('sock', x, y, s + 2 * sk, s + 2 * sk, 24 if style == 'square' else s / 2 + sk)
        self.add(self.kit.dpad(x, y, s, color, style, sh=self.under(x, y), sk=sk, attrs=' data-dpad="%d"' % len(self.spec)),
                 box=(x - s / 2, y - s / 2, x + s / 2, y + s / 2), name='dpad',
                 spec={'t': 'dpad', 'x': x, 'y': y, 's': s, 'color': color, 'style': style, 'idx': list(idx)})

    def stick(self, x, y, B, cap, axes=(0, 1), click=10, gate=None, tilt=(0, 0), base=None, label=None, small=False, disc=False, knurl=False, show_gate=True,
              nub=False, notches=0, knob=False):
        # an analog stick in its collar (kit stick: the collar, its opening, the stem's dome, the cap and its dish; the
        # octagonal gate where the console has one, show_gate=False where the face draws none: the N64), or a flat disc
        # (disc=True: the Intellivision's, kit circle pad). knurl: a ridged rim (GameCube, N64). The page tilts the cap
        # ([data-cap], pad_touch.js); tilt here is ignored, as before.
        # nub: the New 3DS C-Stick, a small rubber nub drawn NUB of its touch box (review round 2 / N8: it was drawn as a
        # full stick beside the Circle Pad, a twin-stick pad); notches: a disc's directions round its rim
        cap = self.calm(cap)
        sh, n = self.under(x, y), len(self.spec)
        self.ink_at('sock', x, y, NUB if nub else B, NUB if nub else B, NUB / 2 if nub else B / 2)
        if nub: html = self.kit.nub(x, y, B, cap, sh=sh, n=n, drawn=NUB / B)
        elif disc: html = self.kit.circlepad(x, y, B, cap, sh=sh, n=n, notches=notches)
        else:
            lfs = max(13, int(B * .42 * .30)) if label else None
            html = self.kit.stick(x, y, B, cap, knurl=knurl, gate=gate if show_gate else None, label=label, capr=.42 if label else .48, sh=sh, n=n, lfs=lfs, knob=knob)
            if label: self.labels.append(dict(what='stick "%s"' % label, fs=lfs, fg=self.kit_vars(html)['ink'], bg=cap))
        self.add(html, box=(x - B / 2, y - B / 2, x + B / 2, y + B / 2), name='stick',
                 spec={'t': 'stick', 'x': x, 'y': y, 'B': B, 'cap': cap, 'axes': list(axes), 'click': click, 'gate': gate, 'label': label})

    def arcstick(self, x, y, ball, plate=None, B=150, round_=False):
        # an arcade ball-top seen from above: its faceted octagonal plate (the touch area), the dust washer, the glossy
        # ball (the one soft sheen the kit allows). plate: the console's own plate colour
        ball = self.calm(ball)
        self.ink_at('sock', x, y + 2, B, B + 4, B / 2)   # the octagon plate and its drop, as the circle through its flats
        self.add(self.kit.arcstick(x, y, B, ball, self.calm(plate) if plate else None, sh=self.under(x, y), n=len(self.spec), round_=round_),
                 box=(x - B / 2, y - B / 2, x + B / 2, y + B / 2), name='joystick',
                 spec={'t': 'stick', 'x': x, 'y': y, 'B': B, 'cap': ball, 'axes': [0, 1], 'click': None, 'gate': 'oct', 'style': 'arcade', 'digital': True})

    def kidney(self, cx, cy, r, mid, span, w, color, label, idx, lc='#3B3566'):
        # a curved button hugging a centre button (GameCube X / Y): a round tube along an arc with round ends, in its
        # own socket 6 round it. Its letter takes the face cluster's ink (finish)
        spec_color, color = color, self.calm(color)
        fs = glyph_step(.44 * w)
        a1, a2 = math.radians(mid - span / 2), math.radians(mid + span / 2)
        for i in range(9):   # its socket: a round-ended band along the arc, as nine discs
            ai = a1 + (a2 - a1) * i / 8
            self.ink_at('sock', cx + r * math.cos(ai), cy + r * math.sin(ai), w + 12, w + 12, (w + 12) / 2)
        mx, my = cx + r * math.cos(math.radians(mid)), cy + r * math.sin(math.radians(mid))
        part = len(self.parts)
        html = self.kit.kidney(cx, cy, r, mid, span, w, color, label, sh=self.under(mx, my), sk=6, fs=fs, attrs=' data-kid="%d"' % len(self.spec))
        v = self.kit_vars(html)
        x1, y1, x2, y2 = cx + r * math.cos(a1), cy + r * math.sin(a1), cx + r * math.cos(a2), cy + r * math.sin(a2)
        bx = [x1, x2, mx]; by = [y1, y2, my]
        L, T, Rr, B = min(bx) - w / 2, min(by) - w / 2, max(bx) + w / 2, max(by) + w / 2
        self.add(html, box=(L, T, Rr, B), name='kidney ' + label,
                 spec={'t': 'kidney', 'cx': cx, 'cy': cy, 'r': r, 'mid': mid, 'span': span, 'w': w, 'color': spec_color, 'label': label, 'idx': idx})
        lab = dict(what='kidney "%s"' % label, fs=fs, fg=v['ink'], bg=color)
        self.labels.append(lab)
        self._inkq(part, color, 'face', None, lab, v)

    def key(self, x, y, w, h, label, idx, color, legend=None, role=None, hand=None):
        # a keycap (kit key: a skirt and a flat top face; low console keys where the face says keysys: the Atari's): its
        # legend in the KEY role (one size on every key; only a word that cannot fit is set smaller), in Title Case; an
        # arrow key's arrow drawn. legend: the console's own print colour, else the key's ink.
        # role 'util': a switch of the app or the emulator, not a console's key (open the computer's keyboard or the TV
        # keypad, mouse or stick, the joystick port, swap hands): one look on every face, UTIL (review C7: it was a dark
        # key, a blue pill with a caption and two grey pills). hand: the key sits with one hand and moves with it.
        if role == 'util': color, legend = UTIL, None
        if hand: self.hands[len(self.spec)] = hand
        spec_color, color = color, self.calm(color)
        arrow = ARROWS.get(label)
        fs = KEY['size']
        if arrow: content = '<span class="lb">%s</span>' % (SYMS[arrow] % {'c': 'currentColor', 's': round(fs * 1.3)})
        elif label == '*':   # a centred six-armed asterisk (review round 2: the font's sat small and high)
            arms = ''.join('<path d="M50 50L%s %s"/>' % (kit.f1(50 + 34 * math.cos(math.radians(a))), kit.f1(50 + 34 * math.sin(math.radians(a)))) for a in range(-90, 270, 60))
            # its strokes in the legend's colour (currentColor), so over the game it turns white with the other legends,
            # over a dark halo (.gh, as the Wii's drawn letters): class "ink" filled it, and a stroke has nothing to fill
            # (review round 3: a thin dark star, a blank key on the 5200's black bar)
            content = ('<span class="lb"><svg class="sym" viewBox="0 0 100 100" width="%d" height="%d">'
                       '<g class="gh" fill="none" stroke="rgba(0,0,0,.62)" stroke-width="24" stroke-linecap="round">%s</g>'
                       '<g fill="none" stroke="currentColor" stroke-width="13" stroke-linecap="round">%s</g></svg></span>' % (round(fs * 1.15), round(fs * 1.15), arms, arms))
        else:
            while fs > 10 and text_w(title(label), fs, KEY['track']) > w - 12: fs -= 1
            content = '<span class="lb" style="font-size: %dpx; letter-spacing: %sem">%s</span>' % (fs, KEY['track'], title(label))
        self.ink_at('cap', x, y + 2, w, h + 4, 7)   # the key and its wall
        part = len(self.parts)
        html = self.kit.key(x, y, w, h, color, content, sys=self.keysys, sh=self.under(x, y), ink=legend, aria=label)
        v = self.kit_vars(html)
        self.add(html, box=(x - w / 2, y - h / 2, x + w / 2, y + h / 2), name=label,
                 spec={'t': 'key', 'x': x, 'y': y, 'w': w, 'h': h, 'color': spec_color, 'label': label, 'idx': idx})
        self.surf.append(('box', (x, y, w, h, 0), color, None))
        lab = dict(what='key "%s"' % label, fs=fs, fg=v['ink'], bg=color, **({'need': 3.0} if arrow else {}))
        self.labels.append(lab)
        self._inkq(part, color, None, legend, lab, v)

    def trackpad(self, x, y, w, h, idx, aria, label='', btn=False, r=14, glyph=False):
        # a touch surface (the computers' mouse pad, the PS4's touchpad): a shallow recess of the shell (kit trackpad),
        # its word printed in its middle. btn: the PS4's, a button shaped as a pad (json: a btn of shape 'pad')
        sh = self.under(x, y)
        light = kit.hls(sh)[1] > .5
        floor = mix(kit.tone(sh, -.12 if light else -.18), kit.tone(sh, -.22 if light else -.32), .5)
        cc = soft(ink(floor), floor) if (label or glyph) else None
        self.ink_at('cap', x, y, w, h, r)
        spec = ({'t': 'btn', 'x': x, 'y': y, 'd': w, 'h': h, 'shape': 'pad', 'label': label, 'idx': idx} if btn
                else {'t': 'trackpad', 'x': x, 'y': y, 'w': w, 'h': h, 'idx': idx})
        self.add(self.kit.trackpad(x, y, w, h, label, sh=sh, aria=aria, r=r, lcol=cc, lfs=CAPTION['size'], glyph=glyph),
                 box=(x - w / 2, y - h / 2, x + w / 2, y + h / 2), name=aria.lower(), spec=spec)
        self.surf.append(('box', (x, y, w, h, 0), floor, None))
        if label: self.labels.append(dict(what='trackpad label', fs=CAPTION['size'], fg=cc, bg=floor))
        if glyph: self.labels.append(dict(what='trackpad pointer', fs=0, fg=cc, bg=floor, need=3.0))

    def lightbar(self, x, y, w, h=4):
        # the PS4's light bar on its touchpad's top edge: a thin slot glowing a soft blue (a light, not a part: decoration,
        # hidden over the game)
        self.add('<div class="deco" aria-hidden="true" style="position: absolute; left: %spx; top: %spx; width: %spx; height: %spx; border-radius: %spx; background: linear-gradient(90deg, rgba(77,139,255,0), #4D8BFF 20%%, #7FB0FF 50%%, #4D8BFF 80%%, rgba(77,139,255,0)); box-shadow: 0 0 5px rgba(77,139,255,.45)"></div>'
                 % (kit.f1(x - w / 2), kit.f1(y - h / 2), kit.f1(w), kit.f1(h), kit.f1(h / 2)))

    # ---- crafted system details (decorative), in the kit's one light and matte finish ----
    def engrave(self, x, y, w, h, r=None, angle=0, depth=1.0):
        # a groove or a slot cut in what it is on (kit panel 'in', a step darker than it): the NES lines, the SNES
        # grooves (its face buttons sit in them), a speaker grille's slots, the turbo switches' tracks
        r = h / 2 if r is None else r
        sh = self.under(x, y)
        g = kit.tone(sh, -.10 * depth)
        self.ink_at('deco', x, y, w, h, r, angle, own='deco')
        self.add(self.kit.panel(x, y, w, h, g, r, angle, 'in', sh=sh))
        self.surf.append(('box', (x, y, w, h, angle), g, None))

    def vmu(self, x, y, scale=1):
        # the memory unit in the pad's window, PRINTED: an outline, its small screen and its marks in one flat ink, no
        # slot, no raised body, no shading (review round 2 / X13: a raised mini device in a socket read as a button).
        # scale: what a wrapper round it draws it at (the drawing itself is unscaled), for the gap check
        self.ink_at('deco', x, y, 120, 80, 12, 0, own='deco')
        self.drawn[-1].update(hw=self.drawn[-1]['hw'] * scale, hh=self.drawn[-1]['hh'] * scale, r=self.drawn[-1]['r'] * scale)
        bg, _ = self.surface(x, y)
        line, fill = kit.rgba(kit.tone(bg, -.60), .50), kit.rgba(kit.tone(bg, -.60), .16)
        def flat(l, t, w, h, r, css):
            self.add('<div class="deco" aria-hidden="true" style="position: absolute; left: %spx; top: %spx; width: %spx; height: %spx; border-radius: %s; %s"></div>'
                     % (kit.f1(l), kit.f1(t), kit.f1(w), kit.f1(h), r, css))
        flat(x - 60, y - 40, 120, 80, '12px', 'box-shadow: inset 0 0 0 2px %s' % line)
        flat(x - 48, y - 28, 58, 38, '4px', 'background: %s; box-shadow: inset 0 0 0 1.5px %s' % (fill, line))
        for (w_, h_) in ((6, 18), (18, 6)): flat(x + 30 - w_ / 2, y - 12 - h_ / 2, w_, h_, '2px', 'background: %s' % line)
        for dx, dy in ((22, 18), (40, 10)): flat(x + dx - 5, y + dy - 5, 10, 10, '50%', 'background: %s' % line)

    def slider(self, x, y, label, on=False):
        # a turbo switch: a track cut in the shell, a matte knob
        self.engrave(x, y, 66, 26, 13)
        self.knob(x + 14 if on else x - 14, y)
        self.text(x, y + 26, label, deco=True)

    def knob(self, x, y):
        # a slide switch's knob, raised in its track (the PC Engine's turbo switches)
        # flat and flush (review round 2: raised, it read as a working toggle; it is the pad's print, it does nothing)
        self.add(self.kit.panel(x, y, 30, 18, kit.tone(self.under(x, y), .30), 9, 0, 'flat', sh=self.under(x, y)))

    def screen(self, x, y, w, h, msg=''):
        # dark glass in a matte bezel (no reflection: matte everywhere)
        self.add(self.kit.panel(x, y, w + 20, h + 20, '#26272C', 14, 0, 'up', sh=self.under(x, y)))
        self.add(self.kit.panel(x, y, w, h, '#15171B', 6, 0, 'in', sh='#26272C'))

    def screen_outline(self, x, y, w, h, r=10):
        bg, _ = self.surface(x, y)
        self.add('<div class="deco" aria-hidden="true" style="position: absolute; left: %spx; top: %spx; width: %spx; height: %spx; border-radius: %spx; '
                 'box-shadow: inset 0 0 0 1.5px %s, inset 0 2px 0 %s, 0 1px 0 %s"></div>'
                 % (kit.f1(x - w / 2), kit.f1(y - h / 2), kit.f1(w), kit.f1(h), r, kit.rgba(kit.tone(bg, -.55), .55), kit.rgba(kit.tone(bg, -.7), .35), kit.rgba(kit.tone(bg, .5), .12)))

    def grille(self, x, y, n=6, angle=-30, pitch=16, w=9):
        for i in range(n):
            self.engrave(x - 24 + i * pitch, y, w, 44, w / 2, angle)

    # ---- output ----
    def check(self):
        self.finish()
        bad = []
        for c in self.spec:
            if c['t'] == 'btn' and c.get('shape') != 'pad' and min(c['d'], c['h']) < 44: bad.append('%s too small (%d)' % (c['label'] or c.get('sym') or c['idx'], min(c['d'], c['h'])))
            if c['t'] == 'key' and (c['w'] < 44 or c['h'] < 36): bad.append('key %s too small' % c['label'])
            if c['t'] == 'pill' and (c['w'] < 56 or c['h'] < 28): bad.append('pill %s too small' % c['label'])
        for i, (a, ba) in enumerate(self.boxes):
            if ba[0] < 18 or ba[2] > W - 18 or ba[1] < 46 or ba[3] > H - 28: bad.append('%s off safe area %s' % (a, [round(v) for v in ba]))
            for b, bb in self.boxes[i + 1:]:
                if ba[0] < bb[2] - 2 and bb[0] < ba[2] - 2 and ba[1] < bb[3] - 2 and bb[1] < ba[3] - 2:
                    bad.append('%s overlaps %s' % (a, b))
        return bad + self.ink_problems() + self.drawn_problems()

    def drawn_problems(self):
        # Fails generation (review 2026-12-13 S8, N5, C8, missed Arcade): the drawings keep clear of each other, as
        # drawn, not only their touch boxes. Rules and numbers above ink_gap().
        bad, D = [], self.drawn
        def nm(o):   # a control's name as its aria label says it (an unlettered button has only that)
            c = self.spec[o]
            m = next((re.search(r'aria-label="([^"]*)"', p) for p in self.parts if 'data-c="%d"' % o in p and 'aria-label="' in p), None)
            return c.get('label') or c.get('sym') or (m and m.group(1)) or '%s %s' % (c['t'], c.get('idx'))
        ctl = [d for d in D if isinstance(d['own'], int)]
        seen = {}
        for i, a in enumerate(ctl):
            for b in ctl[i + 1:]:
                if a['own'] == b['own'] or (self.spec[a['own']]['t'] == 'key' and self.spec[b['own']]['t'] == 'key' and 'sock' not in (a['kind'], b['kind'])): continue
                need = TEXT_GAP + 4 if 'cap-text' in (a['kind'], b['kind']) else INK_GAP   # a caption: 10 clear of the next control
                g = ink_gap(a, b)
                if g < need - .05:
                    k = (min(a['own'], b['own']), max(a['own'], b['own']))
                    if k not in seen or g < seen[k][0]: seen[k] = (g, need, a, b)
        for (g, need, a, b) in seen.values():
            bad.append('drawn: %s (%s) and %s (%s) are %.1f apart, least %d' % (nm(a['own']), a['kind'], nm(b['own']), b['kind'], g, need))
        # printed words: a label belongs to the control nearest it and sits clearly nearer that one than any other;
        # a wordmark or a panel's title keeps clear of every control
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
        # engravings and printed details keep clear of the controls (a groove a control sits in is its seat: by design)
        for t in D:
            if t['own'] != 'deco' or 's' in t: continue
            gs = [(ink_gap(t, c), c) for c in ctl]
            if any(g < -10 for g, c in gs): continue
            for g, c in gs:
                if g < TEXT_GAP - .05: bad.append('drawn: a %dx%d detail at %d,%d is %.1f from %s, least %d' % (2 * (t['hw'] + t['r']), 2 * (t['hh'] + t['r']), t['cx'], t['cy'], g, nm(c['own']), TEXT_GAP)); break
        # the stage's edges (sideways the bar covers the top 44: shoulders may come within 4 of it)
        for d in D:
            pts = _outline(d)
            l, r, t, b = min(p[0] for p in pts), max(p[0] for p in pts), min(p[1] for p in pts), max(p[1] for p in pts)
            if l < INK_EDGE or r > W - INK_EDGE or b > H - INK_EDGE or t < 48:
                bad.append('drawn: %s reaches %s, inside %d of the edges' % (nm(d['own']) if isinstance(d['own'], int) else '"%s"' % d.get('s', 'a detail'), [round(l), round(t), round(r), round(b)], INK_EDGE))
        # no plate's edge through a control: on it, or clear of it
        for pl in self.plates:
            for d in ctl:
                sd = [plate_sdf(p, pl) for p in _outline(d)]
                if min(sd) < PLATE_GAP and max(sd) > -PLATE_GAP:
                    bad.append('drawn: the %dx%d plate at %d,%d runs through %s (%s)' % (pl['w'], pl['h'], pl['cx'], pl['cy'], nm(d['own']), d['kind'])); break
        return sorted(set(bad))

    def ink_problems(self):
        # Fails generation (review 2026-12-13 X3, A13, C15): every label reads against what it sits on (its cap, its
        # key, or the shell or plate it is printed on): 4.5:1 under 19 px, 3:1 at 19 and over and for a drawn symbol.
        # And no label draws an arrow or shape from a font (review X7: ARROWS draws them).
        bad = []
        for l in self.labels:
            need = l.get('need') or (CAP_INK if l['fs'] < 19 else 3.0)
            c = contrast(l['fg'], l['bg'])
            if c < need: bad.append('ink: %s reads %.2f:1 on its surface, needs %.1f (%s on %s, %d px)' % (l['what'], c, need, l['fg'], l['bg'], l['fs']))
        for p in self.parts:
            if NOFONT.search(re.sub(r'<[^>]*>', '', p)): bad.append('font: a label draws an arrow or shape from a font: %s' % NOFONT.findall(re.sub(r'<[^>]*>', '', p)))
        return bad

    def topbar(self, game, player='P1'):
        icon = lambda d: '<svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="#E9E2FF" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">%s</svg>' % d
        gear = icon('<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/>')
        chat = icon('<path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>')
        pb = 'height: 30px; padding: 0 12px; border-radius: 15px; border: 0; background: #2A1846; color: #F4EEFF; font-family: Inter, sans-serif; font-size: 13px; font-weight: 600; display: inline-flex; align-items: center; gap: 6px; cursor: pointer'
        return ('<div style="position: absolute; left: 0; right: 0; top: 0; height: 44px; display: flex; align-items: center; gap: 10px; padding: 0 18px; box-sizing: border-box; background: rgba(20,10,34,.94); box-shadow: 0 1px 0 rgba(255,255,255,.06), 0 4px 12px rgba(0,0,0,.35); font-family: Inter, sans-serif; color: #F4EEFF; z-index: 2">'
                '<span style="width: 28px; height: 28px; border-radius: 14px; background: #C08CFF; color: #140A22; font-weight: 800; font-size: 12px; display: inline-flex; align-items: center; justify-content: center">%s</span>'
                '<span style="font-size: 14px; font-weight: 600">Sam · %s</span>'
                '<button type="button" aria-label="Controller options" style="%s; margin-left: auto">%s %s</button>'
                '<button type="button" aria-label="Chat, 2 unread" style="%s">%s 2</button>'
                '<button type="button" style="%s">Leave</button></div>') % (player, game, pb, gear, self.title_short, pb, chat, pb)

    def phone_html(self):
        return backdrop(self.shell, self.trims) + ''.join(self.parts)

    def html(self, game, caption):
        bg = backdrop(self.shell, self.trims)
        body = '\n  '.join(self.parts)
        return '''<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>%(t)s</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
<link rel="preconnect" href="https://fonts.googleapis.com">
<link href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;800&amp;family=Space+Grotesk:wght@500;600;700&amp;display=swap" rel="stylesheet">
<style>
body{margin:0}
a{color:#C08CFF}a:hover{color:#E2CCFF}
</style>
</helmet>
<div style="width: 844px; height: 390px; position: relative; overflow: hidden; color: #F4EEFF; font-family: Inter, system-ui, sans-serif">
  %(bg)s
  %(bar)s
  %(body)s
</div>
</x-dc>
<script type="text/x-dc" data-dc-script data-props='{"$preview":{"width":844,"height":390}}'>
class Component extends DCLogic {
  renderVals() {
    return {};
  }
}
</script>
</body>
</html>
''' % {'t': self.title, 'bg': bg, 'bar': self.topbar(game), 'body': body}

SYMS = {
    'tri': '<svg aria-hidden="true" width="%(s)d" height="%(s)d" viewBox="0 0 24 24" fill="none" stroke="%(c)s" stroke-width="2.6" stroke-linejoin="round"><path d="M12 4 21 19H3z"/></svg>',
    'cir': '<svg aria-hidden="true" width="%(s)d" height="%(s)d" viewBox="0 0 24 24" fill="none" stroke="%(c)s" stroke-width="2.6"><circle cx="12" cy="12" r="8"/></svg>',
    'x': '<svg aria-hidden="true" width="%(s)d" height="%(s)d" viewBox="0 0 24 24" fill="none" stroke="%(c)s" stroke-width="2.6" stroke-linecap="round"><path d="M5 5l14 14M19 5 5 19"/></svg>',
    'home': '<svg aria-hidden="true" width="%(s)d" height="%(s)d" viewBox="0 0 24 24" fill="none" stroke="%(c)s" stroke-width="2.4" stroke-linejoin="round" stroke-linecap="round"><path d="M4 11 12 4l8 7"/><path d="M6 10v9h12v-9"/></svg>',
    'cap': '<svg aria-hidden="true" width="%(s)d" height="%(s)d" viewBox="0 0 24 24" fill="none" stroke="%(c)s" stroke-width="2.6"><circle cx="12" cy="12" r="5"/></svg>',
    'sq':'<svg aria-hidden="true" width="%(s)d" height="%(s)d" viewBox="0 0 24 24" fill="none" stroke="%(c)s" stroke-width="2.6"><rect x="5" y="5" width="14" height="14" rx="1.5"/></svg>',
}
# arrows: a filled triangle with the D-pad's proportions (Board.dpad tri(): base 1.25 x its height), pointing up, right,
# down, left; drawn where a label has ▲ ▶ ▼ ◀ (ARROWS)
for _k, _r in (('au', 0), ('ar', 90), ('ad', 180), ('al', 270)):
    SYMS[_k] = ('<svg aria-hidden="true" width="%%(s)d" height="%%(s)d" viewBox="0 0 24 24"><path d="M12 6.4 18.9 17.4H5.1z" fill="%%(c)s" '
                'stroke="%%(c)s" stroke-width=".8" stroke-linejoin="round" transform="rotate(%d 12 12)"/></svg>' % _r)

# ---- the gap check: drawings, not touch boxes (review 2026-12-13 S8, N5, C8) -----------------------------------
# Board.drawn holds every socket, ring, collar, cap and caption as a rounded rectangle; two of them belong to different
# controls must keep INK_GAP apart, a caption must sit nearer its own control than any other, nothing drawn comes
# nearer the stage's edge than INK_EDGE (the bar covers the top 44 sideways), and no plate's edge runs through a
# control's drawing (a control sits on a plate, or clear of it). Board.check fails on any of them.
INK_GAP, TEXT_GAP, INK_EDGE, PLATE_GAP = 6, 6, 12, 4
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
    # the clear space between two drawn shapes (below 0: they overlap)
    P, Q = _corners(a), _corners(b)
    areaP, areaQ = a['hw'] * a['hh'] > 0, b['hw'] * b['hh'] > 0
    if (areaQ and any(_inside(p, Q) for p in P)) or (areaP and any(_inside(q, P) for q in Q)) or any(_segx(P[i], P[(i + 1) % 4], Q[j], Q[(j + 1) % 4]) for i in range(4) for j in range(4)):
        d = 0.
    else:
        d = min(min(_pseg(p, Q[j], Q[(j + 1) % 4]) for p in P for j in range(4)), min(_pseg(q, P[i], P[(i + 1) % 4]) for q in Q for i in range(4)))
    return d - a['r'] - b['r']
def _outline(d, n=24):
    # points round a drawn shape
    a = math.radians(d['ang']); c, s = math.cos(a), math.sin(a); out = []
    for i in range(n):
        t = 2 * math.pi * i / n; ux, uy = math.cos(t), math.sin(t)
        x, y = math.copysign(d['hw'], ux) + d['r'] * ux, math.copysign(d['hh'], uy) + d['r'] * uy
        out.append((d['cx'] + x * c - y * s, d['cy'] + x * s + y * c))
    return out
def plate_sdf(p, pl):
    # signed distance from a point to a plate's edge (below 0: inside)
    a = math.radians(-pl['ang']); dx, dy = p[0] - pl['cx'], p[1] - pl['cy']
    lx, ly = abs(dx * math.cos(a) - dy * math.sin(a)), abs(dx * math.sin(a) + dy * math.cos(a))
    r = min(pl['r'], pl['w'] / 2, pl['h'] / 2); qx, qy = lx - (pl['w'] / 2 - r), ly - (pl['h'] / 2 - r)
    return math.hypot(max(qx, 0), max(qy, 0)) + min(max(qx, qy), 0) - r

# ---- ink: where each hand's pieces are drawn ---------------------------------------------------------------
# A control's touch box is smaller than what is drawn round it: a D-pad's well, a button's socket, the SNES
# plate, an engraving. pad_touch.js room() keeps the hands this far apart, so it must see the drawings, not only
# the boxes (Michael, 2026-12-10: the upright SNES D-pad ran into the button plate once Auto pulled the hands in).
# A control (the part kit draws its socket round its box, outside it): what Board.drawn holds for it, its socket, cap
# and the caption printed with it (review S8: the Neo Geo's Start socket touched A, and room() saw only the bare pill).
# A kidney: the ring round its centre with its socket, from its spec. Every other piece that moves with one hand (its
# left adds --tl / --tc / --tr: a plate, a groove, a grille) and is narrower than half the stage, as a box; a turned
# piece as the box round it as it is drawn, turned and with its round corners (the WonderSwan's plates stand on a
# corner: as "the square round it" each was 15 narrower a side than drawn, and a hand that came in ran one plate's
# corner into the other's, which shows now that they keep an outline over the game). A box inside another of its hand
# is dropped. -> [[side, l, t, r, b], ...]
INK_SIDE = {'--tl': 'l', '--tc': 'c', '--tr': 'r'}
CONTROL = re.compile(r'data-(?:c|dpad|kid)="\d+"')
def drawn_boxes(parts, spec, stage_w, drawn=()):
    def num(tag, key):
        m = re.search(r'(?<![-\w])' + key + r': (?:calc\()?(-?[\d.]+)px', tag)
        return float(m.group(1)) if m else None
    boxes = []
    for p in parts:
        tag = p[:p.index('>') + 1] if '>' in p else p
        if CONTROL.search(tag): continue
        sm = re.search(r'left: calc\(-?[\d.]+px \+ var\((--t[lcr])', tag)
        if not sm: continue
        l, t, w, h = num(tag, 'left'), num(tag, 'top'), num(tag, 'width'), num(tag, 'height')
        if None in (l, t, w, h) or w >= stage_w * .5 or w <= 0 or h <= 0: continue
        if 'rotate(' in tag:
            a = math.radians(float(re.search(r'rotate\((-?[\d.]+)deg\)', tag).group(1)))
            rm = re.search(r'border-radius: ([\d.]+)px', tag); rr = min(float(rm.group(1)) if rm else 0, w / 2, h / 2)
            ca, sa = abs(math.cos(a)), abs(math.sin(a)); cx, cy = l + w / 2, t + h / 2
            hx, hy = (w / 2 - rr) * ca + (h / 2 - rr) * sa + rr, (w / 2 - rr) * sa + (h / 2 - rr) * ca + rr
            l, t, w, h = cx - hx, cy - hy, 2 * hx, 2 * hy
        boxes.append([INK_SIDE[sm.group(1)], l, t, l + w, t + h])
    for c in spec:
        if c['t'] == 'kidney':
            e = c['r'] + c['w'] / 2 + 6
            boxes.append([c.get('side', 'r'), c['cx'] - e, c['cy'] - e, c['cx'] + e, c['cy'] + e])
    for d in drawn:
        if isinstance(d['own'], int) and d['own'] < len(spec) and spec[d['own']]['t'] != 'kidney' and d['kind'] in ('sock', 'cap', 'cap-text'):
            pts = _outline(d)
            boxes.append([spec[d['own']].get('side', 'c'), min(p[0] for p in pts), min(p[1] for p in pts), max(p[0] for p in pts), max(p[1] for p in pts)])
    inside = lambda a, b: a[0] == b[0] and b[1] <= a[1] and b[2] <= a[2] and a[3] <= b[3] and a[4] <= b[4]
    boxes = [a for i, a in enumerate(boxes) if not any(inside(a, b) and (a != b or j < i) for j, b in enumerate(boxes) if j != i)]
    return [[b[0]] + [round(v) for v in b[1:]] for b in boxes]

BOARDS = []
def board(key, title, short, shell, game, caption, systems):
    b = Board(key, title, calm(shell)); b.title_short = short; b.game = game; b.caption = caption; b.systems = systems
    BOARDS.append(b); return b

# Sideways the four face buttons are drawn 10 % larger than first laid out (and spread to match), about 9 mm on a phone:
# 8 mm was small for a thumb that is not looking (Michael, 2026-12-11). The Switch keeps its own (grow=1): its face is fixed.
# The Wii U and 3DS have no room for it (a stick, the touch pad). Upright faces lay their own diamonds out (gen_tall t.dia) and have no room to grow.
GROW = 1.10
def diamond(b, cx, cy, gap, d, top, right, bottom, left, grow=GROW, **kw):
    # each: (label, color, idx, opts)
    gap, d = round(gap * grow), round(d * grow)
    for (lab, col, idx, o), (dx, dy) in zip((top, right, bottom, left), ((0, -gap), (gap, 0), (0, gap), (-gap, 0))):
        b.btn(cx + dx, cy + dy, d, col, lab, idx, **dict(kw, **o))

def keyrow(b, y, keys, color, legend=None, h=40, gap=8, cx=422, **kw):
    # a row of keys centred on cx (the stage's middle): keys = [(label, width, idx), ...] (review, missed: the C64, Amiga
    # and MSX rows were laid by hand from the left and sat off the middle). One b.key per key, so gen_tall sees each.
    x = cx - (sum(k[1] for k in keys) + gap * (len(keys) - 1)) / 2
    for k in keys:
        lab, w, idx = k[:3]; o = dict(dict(color=color, legend=legend), **kw); o.update(k[3] if len(k) > 3 else {})
        b.key(x + w / 2, y, w, h, lab, idx, **o); x += w + gap

SHOULDER_ROW = 78   # Board.shoulder_row
NUB = 56            # a nub's drawn collar, px: its touch box is the larger (Board.stick nub)

def shoulders4(b, c, ltl='L2', lbl='L1', rbl='R1', rtl='R2', trig=True, lc=None):
    b.shoulder(84, 72, 124, 34, ltl, 6, c, 'L', trig)
    b.shoulder(220, 72, 116, 34, lbl, 4, c, 'L')
    b.shoulder(624, 72, 116, 34, rbl, 5, c, 'R')
    b.shoulder(760, 72, 124, 34, rtl, 7, c, 'R', trig)

# 1 Default --------------------------------------------------------------------------------------
b = board('Default', 'Pad · Default (every button, any console)', 'Default pad', '#1E1A27', 'Any game',
          'Default pad · works for every console · pick it in the gear menu', ['*'])
shoulders4(b, '#3A3350', 'LT', 'LB', 'RB', 'RT')
b.stick(166, 204, 128, '#4A4260')
b.dpad(300, 300, 110, '#3A3350')
g = '#2E2840'
diamond(b, 678, 204, 52, 54, ('Y', g, 3, {'lc': '#FFD34E'}), ('B', g, 1, {'lc': '#FF6B81'}), ('A', g, 0, {'lc': '#3DDC97', 'pressed': True}), ('X', g, 2, {'lc': '#7FB2FF'}))
b.stick(544, 300, 116, '#4A4260', axes=(2, 3), click=11)
b.pill(374, 196, 'Select', 8, '#3A3350')
b.pill(470, 196, 'Start', 9, '#3A3350')
b.btn(422, 268, 46, '#7B3FE4', '', 16, ring='#C08CFF', well=None, aria='Home')

# 2 NES / Famicom --------------------------------------------------------------------------------
b = board('NES', 'Pad · NES / Famicom / Disk System', 'NES', '#C9C8C3', 'Super Mario Bros.',
          'NES · Famicom · Famicom Disk System', ['nes', 'famicom', 'fds', 'new-style-nes'])
# the black plate even all round (24 from the sides, the bar and the foot) and every control on its centre line, y 217
# (review N14: it sat 70 under the bar and 28 over the foot, the row below its middle)
b.panel(422, 217, 796, 298, '#1C1C1E', 20)
b.panel(422, 217, 176, 128, '#8F8E90', 12)
for yy in (167, 181, 195):
    b.engrave(422, yy, 150, 6, 3)
b.dpad(160, 217, 140, '#1A1A1C')
b.pill(380, 247, 'Select', 8, '#36363A', w=60, ccol='#C8102E', above=True)   # printed in the pad's red, as B / A, over the pills (review round 2)
b.pill(464, 247, 'Start', 9, '#36363A', w=60, ccol='#C8102E', above=True)
# B and A each on its light grey square, as on the real pad: the cap straight on the square, no socket (the kit cuts a
# socket in the colour under it: on the black plate alone they sat in black squares, 2026-12-13)
b.panel(622, 217, 96, 96, '#BDBCB8', 16, inset=False); b.panel(728, 217, 96, 96, '#BDBCB8', 16, inset=False)
b.btn(622, 217, 78, '#C8102E', '', 0, well=None, aria='B', ogl='B')   # over the game the letter on the cap (review round 2)
b.btn(728, 217, 78, '#C8102E', '', 1, well=None, pressed=True, aria='A', ogl='A')
b.text(622, 281, 'B', color='#F4505F', og=False); b.text(728, 281, 'A', color='#F4505F', og=False)

# 3 SNES -----------------------------------------------------------------------------------------
b = board('SNES', 'Pad · SNES / Super Famicom (US colours)', 'SNES', '#C7C5CB', 'Super Metroid',
          'Super NES · Super Famicom · tweak later: four-colour Super Famicom / Europe face',
          ['snes', 'sfam', 'super-nintendo-original-european-version', 'super-famicom-shvc-001', 'super-famicom-jr-model-shvc-101', 'new-style-super-nes-model-sns-101'])
b.shoulder(124, 72, 196, 36, 'L', 4, '#A9A7AE', 'L')
b.shoulder(720, 72, 196, 36, 'R', 5, '#A9A7AE', 'R')
b.dpad(160, 250, 140, '#2A2A2D')   # 4 lower with the shoulder row (review round 2): X's letter is X's, not R's
b.pill(376, 260, 'Select', 8, '#8C8A92', w=60, angle=-25)
b.pill(466, 260, 'Start', 9, '#8C8A92', w=60, angle=-25)
lav, pur = '#B7ADDB', '#5B3F99'
cx, cy = 680, 250   # on the D-pad's centre line
# the dish the buttons sit in: a lavender-slate of the shell (part kit: same hue, more colour, darker), its two grooves
# a step darker; the buttons sit in the grooves with no socket of their own, glossy as the real ones (a soft sheen)
_h, _l, _s = kit.hls(b.shell)
b.panel(cx, cy, 196, 196, kit.from_hls(_h, _l * .80, min(1, _s * 1.2 + .05)), '50%')
for gx, gy in ((-22, -26), (22, 26)):
    b.engrave(cx + gx, cy + gy, 150, 70, 35, angle=-40)
b.sheen = .10
for lab, (dx, dy), col, idx, o in (('Y', (-50, -3), lav, 2, {'shape': 'concave', 'lc': '#4A3482'}), ('X', (6, -49), lav, 3, {'shape': 'concave', 'lc': '#4A3482'}),
                                   ('B', (-6, 49), pur, 0, {'lc': '#EDE6FF', 'pressed': True}), ('A', (50, 3), pur, 1, {'lc': '#EDE6FF'})):
    b.btn(cx + dx, cy + dy, 58, col, lab, idx, well=None, **o)   # the letter on the cap, both ways up (owner, 2026-12-14: he prefers it to the shell print)

# 4 N64 ------------------------------------------------------------------------------------------
b = board('N64', 'Pad · Nintendo 64 / iQue', 'N64', '#9DA0A6', 'Super Mario 64',
          'Nintendo 64 · iQue Player · C buttons = right stick', ['n64', 'ique-player'])
b.shoulder(82, 72, 116, 34, 'L', 4, '#7E8188', 'L')
b.shoulder(236, 72, 150, 34, 'Z', 6, '#5F6269', 'L', trig=True)
b.shoulder(762, 72, 116, 34, 'R', 5, '#7E8188', 'R')
b.stick(158, 252, 136, '#8E9198', gate='oct', knurl=True, show_gate=False)
b.dpad(300, 165, 84, '#5E6168')   # its well 13 under Z's socket (review round 3: 10)
b.btn(422, 176, 48, '#C8102E', '', 9, aria='Start'); b.text(422, 216, 'Start', 11)
cy = '#F2C230'
for lab, (dx, dy), ax in (('C▲', (0, -46), 'a3-'), ('C▶', (46, 0), 'a2+'), ('C▼', (0, 46), 'a3+'), ('C◀', (-46, 0), 'a2-')):
    b.btn(730 + dx * 54 // 46, 196 + dy * 54 // 46, 46, cy, lab, ax, lc='#3A2E05')   # the arrow is drawn (ARROWS); the label stays C▲ ...
b.btn(646, 300, 76, '#1E4FC2', 'A', 0, pressed=True)
b.btn(556, 244, 62, '#1F9D55', 'B', 2)

# 5 GameCube -------------------------------------------------------------------------------------
b = board('GameCube', 'Pad · GameCube', 'GameCube', '#4E4590', 'Super Mario Sunshine',
          'GameCube · L and R are analog · C-stick = right stick', ['ngc'])
b.shoulder(96, 72, 150, 38, 'L', 6, '#A9A6BC', 'L', trig=True)
b.shoulder(748, 72, 150, 38, 'R', 7, '#A9A6BC', 'R', trig=True)
b.shoulder(606, 72, 96, 38, 'Z', 5, '#7A74E0', 'R')   # its socket 9 clear of R's
b.stick(162, 210, 132, '#B9B6C9', gate='oct', knurl=True)
b.dpad(300, 314, 86, '#A9A6BC')
b.btn(422, 214, 46, '#B9B6C9', '', 9, aria='Start'); b.text(422, 250, 'Start / Pause', 11)
b.btn(690, 238, 84, '#2DB55D', 'A', 0, pressed=True)
b.kidney(690, 238, 80, 6, 64, 40, '#D4D1E0', 'X', 1)  # r 80: a clear gap between their sockets and A's (72 merged them)
b.kidney(690, 238, 80, -112, 64, 40, '#D4D1E0', 'Y', 3)
b.btn(624, 308, 52, '#E0373D', 'B', 2)  # its ring clear of A's
b.stick(520, 306, 108, '#F4C243', axes=(2, 3), click=None, label='C', small=True, gate='oct')   # 92 read as tiny on a phone (2026-12-11)

# 6 Wii (Classic Controller) ---------------------------------------------------------------------
b = board('Wii', 'Pad · Wii (Classic Controller)', 'Wii', '#ECEDF0', 'Mario Kart Wii',
          'Wii · Classic Controller layout · tweak later: sideways Wii Remote', ['wii'])
shoulders4(b, '#D3D6DC', 'ZL', 'L', 'R', 'ZR')
b.dpad(150, 204, 116, '#CDD0D6')
b.stick(272, 304, 108, '#DADDE2')
b.stick(572, 304, 108, '#DADDE2', axes=(2, 3), click=11)
w_ = '#F7F8FA'
diamond(b, 696, 204, 56, 52, ('x', w_, 3, {}), ('a', w_, 1, {'pressed': True}), ('b', w_, 0, {}), ('y', w_, 2, {}), ring='#B4B8C0', well=None, glyph=True)   # x's ring 7 under R's socket (review N5)
b.btn(382, 204, 44, '#E2E4E8', '−', 8)   # a pair either side of the middle: Home sat between them (review, missed)
b.btn(462, 204, 44, '#E2E4E8', '+', 9)
b.btn(422, 198, 48, '#F7F8FA', '', 16, ring='#3B8DDE', well=None, aria='Home')

# 7 Wii U ----------------------------------------------------------------------------------------
b = board('WiiU', 'Pad · Wii U (GamePad)', 'Wii U', '#1E1F22', 'Pikmin 3',
          'Wii U GamePad · its screen stays dark: the game is on the TV', ['wiiu'])
shoulders4(b, '#3A3B40', 'ZL', 'L', 'R', 'ZR')
b.stick(154, 158, 92, '#4A4B52')   # the collars 13 under the shoulders' sockets and X's socket 10 under the right one (review N11, round 3: 7 and 8)
b.dpad(156, 290, 100, '#2E2F34')
b.stick(690, 158, 92, '#4A4B52', axes=(2, 3), click=11)
k = '#2B2C31'
diamond(b, 690, 290, 48, 48, ('X', k, 3, {'lc': '#F0F0F2'}), ('A', k, 1, {'lc': '#F0F0F2', 'pressed': True}), ('B', k, 0, {'lc': '#F0F0F2'}), ('Y', k, 2, {'lc': '#F0F0F2'}), grow=1)   # on the D-pad's line, X's socket 6 under the stick
b.btn(382, 290, 44, '#3A3B40', '−', 8)   # low, a pair either side of the middle: Home sat between them (review, missed)
b.btn(462, 290, 44, '#3A3B40', '+', 9)
b.btn(422, 306, 46, '#2E2F34', '', 16, ring='#5B9BFF', well=None, aria='Home')
b.screen_outline(422, 160, 132, 76)   # the GamePad's screen: an outline only, hidden over the game; no wider than − and + under it, so Close pulls the hands in as far as before (review round 2)

# 8 Switch ---------------------------------------------------------------------------------------
b = board('Switch', 'Pad · Switch (Pro Controller)', 'Switch', '#2C2D31', 'Mario Kart 8 Deluxe',
          'Switch · Pro Controller layout (Nintendo A/B positions)',
          ['switch'])
shoulders4(b, '#45464C', 'ZL', 'L', 'R', 'ZR')
b.stick(150, 184, 116, '#3E3F45', tilt=(10, 8))
b.dpad(292, 300, 100, '#3E3F45')
b.stick(560, 300, 104, '#3E3F45', axes=(2, 3), click=11)
k = '#1E1F22'
diamond(b, 702, 196, 56, 50, ('X', k, 3, {'lc': '#F0F0F2'}), ('A', k, 1, {'lc': '#F0F0F2', 'pressed': True}), ('B', k, 0, {'lc': '#F0F0F2'}), ('Y', k, 2, {'lc': '#F0F0F2'}), grow=1)
b.btn(376, 156, 44, '#45464C', '−', 8)
b.btn(468, 156, 44, '#45464C', '+', 9)
b.btn(468, 220, 46, '#2E2F34', '', 16, ring='#9A9BA3', well=None, aria='Home')

# 9 Game Boy -------------------------------------------------------------------------------------
b = board('GameBoy', 'Pad · Game Boy / Pocket / Color', 'Game Boy', '#C6C3BC', 'Link\'s Awakening DX',
          'Game Boy · Pocket · Color · tweak later: Color teal / berry shells', ['gb', 'game-boy-pocket', 'game-boy-light', 'gbc'])
# the whole group raised 28 in all: the top 110 sat empty (review N15, round 2); SELECT / START printed in the DMG's
# navy as B / A are; over the game B / A go onto their caps (ogl), as the SNES's
b.dpad(160, 212, 132, '#1E1E22')
b.pill(388, 272, 'Select', 8, '#8F8E95', w=60, angle=-25, ccol='#2B3A8C')
b.pill(466, 272, 'Start', 9, '#8F8E95', w=60, angle=-25, ccol='#2B3A8C')
b.btn(640, 248, 70, '#9B1B4F', '', 0, aria='B', ogl='B')
b.btn(732, 202, 70, '#9B1B4F', '', 1, pressed=True, aria='A', ogl='A')
b.text(640, 302, 'B', 16, '#2B3A8C', og=False); b.text(732, 256, 'A', 16, '#2B3A8C', og=False)
b.grille(744, 326, 6)

# 10 GBA -----------------------------------------------------------------------------------------
b = board('GBA', 'Pad · Game Boy Advance (+SP / Micro)', 'GBA', '#4B3F93', 'Mario Kart: Super Circuit',
          'Game Boy Advance · SP · Micro', ['gba', 'game-boy-adavance-sp', 'game-boy-micro'])
b.shoulder(108, 72, 168, 34, 'L', 4, '#A8A6B5', 'L')
b.shoulder(736, 72, 168, 34, 'R', 5, '#A8A6B5', 'R')
b.dpad(160, 238, 148, '#2A2638')
b.pill(380, 300, 'Select', 8, '#34304A', w=60)
b.pill(464, 300, 'Start', 9, '#34304A', w=60)
b.btn(626, 270, 84, '#CFCBE4', 'B', 0, lc='#3B3566')
b.btn(732, 210, 84, '#CFCBE4', 'A', 1, lc='#3B3566', pressed=True)

# 11 DS ------------------------------------------------------------------------------------------
# melonDS DS: the touch screen is the right stick (moves a cursor) with R2 as the touch; R3 = next screen layout.
# No left stick (the DS has none), and nothing on L2 + Y (closes the lid). The face is the DS's buttons only, as the
# Switch's (Michael, 2026-12-11, review idea 19): the touch screen is the bar's Touch, which drives that same pointer
# (PadTouch.touchSurface: right stick and R2), or the picture itself on the phone's own game screen.
b = board('DS', 'Pad · Nintendo DS / DSi', 'DS', '#2E3239', 'New Super Mario Bros.',
          'DS · DSi · the touch screen: Touch in the bar (drag to move the pointer, tap to touch)',
          ['nds', 'nintendo-ds-lite', 'nintendo-dsi', 'nintendo-dsi-xl'])
b.shoulder(108, 72, 168, 34, 'L', 4, '#4A4F58', 'L')
b.shoulder(736, 72, 168, 34, 'R', 5, '#4A4F58', 'R')
b.dpad(160, 236, 134, '#1E2127')
wb = '#EDEFF2'
diamond(b, 684, 230, 58, 54, ('X', wb, 3, {}), ('A', wb, 1, {'pressed': True}), ('B', wb, 0, {}), ('Y', wb, 2, {}))
b.pill(422, 214, 'Screens', 11, '#4A4F58', w=62)
b.pill(380, 300, 'Select', 8, '#4A4F58', w=58)
b.pill(464, 300, 'Start', 9, '#4A4F58', w=58)

# 11b 3DS -----------------------------------------------------------------------------------------
# Azahar: the lower screen is touched with the mouse. The face is the 3DS's buttons only, as the Switch's (Michael,
# 2026-12-11, review idea 19): the touch screen is the bar's Touch (the TV's ring and mouse: PadTouch.touchSurface),
# or the picture itself on the phone's own game screen.
# A New 3DS (Michael, 2026-12-11: "New Nintendo 3DS has a nub?"): the seats' Azahar runs as one (is_new_3ds) and its
# profile binds the C-Stick to the pad's right stick and ZL / ZR to the triggers (qt-config.ini, read on all three
# seats 2026-12-11). The C-Stick sits up and to the left of X, as on the console; games for the first 3DS ignore all three.
b = board('3DS', 'Pad · Nintendo 3DS (New 3DS)', '3DS', '#22262D', 'Super Mario 3D Land',
          '3DS · New 3DS: C-Stick, ZL, ZR · the lower screen: Touch in the bar (drag to move the ring on the TV, tap to touch)',
          ['3ds', 'new-nintendo-3ds'])
shoulders4(b, '#4A4F58', 'ZL', 'L', 'R', 'ZR')
b.stick(150, 178, 112, '#5A5F69', small=True, click=None, disc=True)   # the Circle Pad: a flat sliding disc (review round 2)
b.dpad(190, 304, 92, '#1E2127')
b.stick(588, 158, 88, '#8A8F99', axes=(2, 3), click=None, small=True, nub=True)   # the C-Stick: a small nub in a thumb's box, clear of R's touch (review N8)
b.text(588, 120, 'C')   # above the nub: beside it, it narrowed the phone's lower screen (second-screen view)
wb = '#EDEFF2'
diamond(b, 716, 230, 58, 54, ('X', wb, 3, {}), ('A', wb, 1, {'pressed': True}), ('B', wb, 0, {}), ('Y', wb, 2, {}))  # (the size they had before the C-Stick; no lower: Select and Start go under them beside a touch screen, pad_touch.js tuck)
b.pill(380, 300, 'Select', 8, '#4A4F58', w=58)
b.pill(464, 300, 'Start', 9, '#4A4F58', w=58)

# 12 Virtual Boy ---------------------------------------------------------------------------------
b = board('VirtualBoy', 'Pad · Virtual Boy (twin D-pads)', 'Virtual Boy', '#26262A', 'Mario\'s Tennis',
          'Virtual Boy · twin D-pads', ['virtualboy'])
b.shoulder(112, 72, 176, 34, 'L', 4, '#3A3A3F', 'L')
b.shoulder(732, 72, 176, 34, 'R', 5, '#3A3A3F', 'R')
b.dpad(156, 198, 120, '#3A3A40')
b.dpad(690, 198, 120, '#3A3A40', idx=(6, 10, 7, 11))   # mednafen_vb: right D-pad up / down / left / right = L2 / L3 / R2 / R3
# the letters sit on the caps (owner, 2026-12-14: on the buttons, as on the SNES; the real pad prints them on the shell)
b.btn(746, 314, 56, '#B3141E', 'A', 1, lc='#FFE6E6')
b.btn(652, 326, 56, '#B3141E', 'B', 0, lc='#FFE6E6', pressed=True)
b.pill(126, 306, 'Select', 8, '#3A3A40', w=60)
b.pill(206, 306, 'Start', 9, '#3A3A40', w=60)

# 13 Master System / Game Gear --------------------------------------------------------------------
b = board('MasterSystem', 'Pad · Master System / Game Gear / Mark III', 'Master System', '#1B1B1D', 'Sonic the Hedgehog',
          'Master System · Mark III · Game Gear', ['sms', 'sega-mark-iii', 'gamegear', 'sega-game-box-9', 'sega-master-system-ii', 'master-system-super-compact', 'master-system-girl'])
# one centre line, y 220 (review S10: the D-pad, Start and 1 / 2 sat on three; round 2: on the middle of what shows
# under the bar, no shoulder row above it); the pill with its caption centred on it. The pad has no Start: Pause is the
# console's (a Game Gear's Start), in the pad's own dark grey (review round 2: a blue Start)
b.dpad(170, 220, 132, '#2C2C31', style='square')
b.btn(626, 220, 80, '#3C3C42', '1', 0, shape='square', well='square', lc='#F2F2F4')
b.btn(734, 220, 80, '#3C3C42', '2', 1, shape='square', well='square', lc='#F2F2F4', pressed=True)
b.pill(422, 213, 'Pause', 9, '#3C3C42', w=68)   # (review round 3: 'PAUSE / START' was 90 wide under a 68 pill and ran into a phone's corner over the game)

# 14 Genesis -------------------------------------------------------------------------------------
b = board('Genesis', 'Pad · Genesis / Mega Drive / Sega CD / 32X (6-button)', 'Genesis', '#151517', 'Streets of Rage 2',
          'Genesis · Mega Drive · Sega CD · 32X · 3-button games just ignore X Y Z',
          ['genesis', 'sega-mega-drive-2-slash-genesis', 'sega-mega-jet', 'mega-pc', 'tera-drive', 'sega-nomad', 'segacd', 'sega32'])
b.dpad(166, 232, 148, '#26262A', style='disc')
b.pill(464, 236, 'Start', 9, '#26262A', w=64)
b.pill(380, 236, 'Mode', 8, '#26262A', w=64)
k = '#2A2A2E'
for lab, x, y, idx in (('X', 598, 176, 4), ('Y', 674, 166, 3), ('Z', 750, 176, 5)):
    b.btn(x, y, 52, k, lab, idx, lc='#C9C9CF')
for lab, x, y, idx, p in (('A', 590, 262, 2, False), ('B', 674, 250, 0, True), ('C', 758, 262, 1, False)):
    b.btn(x, y, 64, k, lab, idx, lc='#E6E6EA', pressed=p)

# 15 Saturn --------------------------------------------------------------------------------------
b = board('Saturn', 'Pad · Saturn', 'Saturn', '#C9C9CF', 'NiGHTS into Dreams',
          'Saturn · six face buttons, L and R', ['saturn'])
b.shoulder(112, 72, 176, 34, 'L', 6, '#77777F', 'L')
b.shoulder(732, 72, 176, 34, 'R', 7, '#77777F', 'R')
b.dpad(162, 236, 136, '#6E6E77', style='disc')
b.pill(422, 262, 'Start', 9, '#3E59B8')
for lab, x, y, idx in (('X', 598, 178, 2), ('Y', 674, 168, 3), ('Z', 750, 178, 5)):
    b.btn(x, y, 54, '#6A6A76', lab, idx, lc='#F4F4F8')   # a shade deeper: white letters read on it upright (18 px)
for lab, x, y, idx, p in (('A', 590, 260, 0, True), ('B', 674, 248, 1, False), ('C', 758, 260, 4, False)):
    b.btn(x, y, 64, '#5F5F6B', lab, idx, lc='#F4F4F8', pressed=p)

# 16 Dreamcast -----------------------------------------------------------------------------------
b = board('Dreamcast', 'Pad · Dreamcast', 'Dreamcast', '#EEEDE7', 'Crazy Taxi',
          'Dreamcast · L and R are analog triggers', ['dc', 'dreamcast'])
b.shoulder(96, 72, 150, 38, 'L', 6, '#D3D1C8', 'L', trig=True)
b.shoulder(748, 72, 150, 38, 'R', 7, '#D3D1C8', 'R', trig=True)
b.stick(156, 182, 118, '#D8D6CD', tilt=(-10, -6))
b.dpad(178, 310, 92, '#2E2E31')
b.add('<div style="position: absolute; left: 0; top: 0; width: 844px; height: 390px; transform-origin: 422px 188px; transform: scale(.78)">')
b.vmu(422, 188, scale=.78)
b.add('</div>')
b.btn(422, 296, 46, '#3A3A3D', '', 9, aria='Start'); b.text(422, 332, 'Start', 11)
diamond(b, 696, 238, 56, 52, ('Y', '#2EA05A', 3, {}), ('B', '#2C5CC7', 1, {}), ('A', '#D8302F', 0, {'pressed': True}), ('X', '#E9B520', 2, {'lc': '#3A2E05'}))

# 17 PlayStation 1/2/3 ---------------------------------------------------------------------------
# the first DualShock's light grey body (SCPH-1200), toned soft as every light console: mid-grey D-pad keys and
# shoulders, dark caps with the coloured symbols, black sticks (review round 2: four charcoal PlayStation faces alike)
b = board('PlayStation', 'Pad · PlayStation 1 / 2 / 3 (DualShock)', 'PlayStation', '#C3C3C8', 'Crash Bandicoot',
          'PlayStation 1 · 2 · 3 · DualShock layout', ['psx', 'ps2', 'ps3'])
shoulders4(b, '#8E8F97')
b.dpad(150, 208, 124, '#8A8B93', style='ps')   # D-pad, Select / Start and the buttons on one line, the triangle's socket 12 under R2's (review round 3: 8)
b.stick(282, 306, 104, '#2A2B30')
b.stick(562, 306, 104, '#2A2B30', axes=(2, 3), click=11, tilt=(8, -8))
k = '#3A3B42'
diamond(b, 696, 208, 56, 54, ('', k, 3, {'sym': 'tri', 'lc': '#3DDC97', 'aria': 'Triangle'}), ('', k, 1, {'sym': 'cir', 'lc': '#FF5A6E', 'aria': 'Circle'}),
        ('', k, 0, {'sym': 'x', 'lc': '#7FB2FF', 'pressed': True, 'aria': 'Cross'}), ('', k, 2, {'sym': 'sq', 'lc': '#E28CFF', 'aria': 'Square'}))
b.pill(373, 208, 'Select', 8, '#4A4B52', w=58, shape='rect')   # 98 apart: Start's socket keeps the right hand's room
b.pill(471, 208, 'Start', 9, '#4A4B52', w=58, shape='arrow')   # the first DualShock's: SELECT a flat rectangle, START pointing right (review round 2)
b.btn(422, 262, 46, '#202126', '', 16, ring='#5A5B63', well=None, aria='Home')

# 18 PS4 -----------------------------------------------------------------------------------------
# The seat runs shadPS4 with an Xbox 360 pad, which has no touchpad: shadPS4 reads the pad's Back (select, 8) as
# the touchpad press, so the Touchpad sends 8. (17 never left the app.) Share sends 8 too: no PS4 game reads Share.
b = board('PS4', 'Pad · PlayStation 4 (DualShock 4)', 'PS4', '#1C2030', 'Bloodborne',
          'PlayStation 4 · touchpad works as one big button', ['ps4'])
shoulders4(b, '#343A4F')
b.trackpad(422, 166, 204, 96, 8, 'Touchpad', label='Touchpad', btn=True)
# the light bar on the touchpad's top edge, drawn over it, as on the upright face (review S15: it floated 20 above)
b.lightbar(422, 122, 146, 4)
b.dpad(150, 204, 120, '#2A2F3F', style='ps')
b.stick(290, 300, 104, '#2A2F3F')
b.stick(554, 300, 104, '#2A2F3F', axes=(2, 3), click=11)
k = '#262B3B'
diamond(b, 698, 204, 54, 52, ('', k, 3, {'sym': 'tri', 'lc': '#5BE3A8', 'aria': 'Triangle'}), ('', k, 1, {'sym': 'cir', 'lc': '#FF7A8A', 'aria': 'Circle'}),
        ('', k, 0, {'sym': 'x', 'lc': '#93BEFF', 'pressed': True, 'aria': 'Cross'}), ('', k, 2, {'sym': 'sq', 'lc': '#EEA2FF', 'aria': 'Square'}))
b.pill(262, 144, 'Share', 8, '#343A4F', w=56, above=True)    # printed over their buttons, as on the DualShock 4 (review round 2)
b.pill(574, 144, 'Options', 9, '#343A4F', w=64, above=True)
b.btn(422, 262, 46, '#151826', '', 16, ring='#4A5270', well=None, aria='Home')

# 19 PSP -----------------------------------------------------------------------------------------
b = board('PSP', 'Pad · PSP', 'PSP', '#121316', 'Lumines',
          'PSP · analog nub on the left', ['psp'])
b.shoulder(108, 70, 168, 32, 'L', 4, '#2E2F35', 'L')
b.shoulder(736, 70, 168, 32, 'R', 5, '#2E2F35', 'R')

b.dpad(160, 196, 124, '#2E2F35', style='ps')
b.stick(178, 318, 84, '#3A3B40', small=True, disc=True)   # a flat slide pad in a shallow recess (review round 2)
k = '#25262B'
diamond(b, 690, 206, 54, 50, ('', k, 3, {'sym': 'tri', 'lc': '#3DDC97', 'aria': 'Triangle'}), ('', k, 1, {'sym': 'cir', 'lc': '#FF5A6E', 'aria': 'Circle', 'pressed': True}),
        ('', k, 0, {'sym': 'x', 'lc': '#7FB2FF', 'aria': 'Cross'}), ('', k, 2, {'sym': 'sq', 'lc': '#E28CFF', 'aria': 'Square'}))
b.pill(380, 306, 'Select', 8, '#2E2F35', w=56)
b.pill(464, 306, 'Start', 9, '#2E2F35', w=56)

# 19b PS Vita (Michael, 2026-12-09: "do we have a phone controller for ps vita? in theme") ---------------------
# The Vita's look and buttons: the D-pad and the face buttons high on each side, a stick under each; L and R only
# (no L2 / R2, and its sticks don't click: a quick tap sends nothing). No screen drawn in the middle (Michael:
# "remove that shitty screen"); Select and Start sit there instead. Its PS button is the app's Home, so it is not
# here (each page's bar has Menu). The front touch screen and the rear touch pad are not on the face.
b = board('PSVita', 'Pad · PS Vita', 'PS Vita', '#0F1013', 'Gravity Rush',
          'PS Vita · two small sticks, L and R only', ['psvita'])
b.shoulder(108, 70, 168, 32, 'L', 4, '#2B2C32', 'L')
b.shoulder(736, 70, 168, 32, 'R', 5, '#2B2C32', 'R')
b.dpad(152, 205, 124, '#2B2C32', style='ps')   # all three on one line, the triangle's socket 12 under R's (review round 3: 7)
b.stick(286, 300, 108, '#34353B', click=None)
k = '#23242A'
diamond(b, 692, 205, 56, 52, ('', k, 3, {'sym': 'tri', 'lc': '#3DDC97', 'aria': 'Triangle'}), ('', k, 1, {'sym': 'cir', 'lc': '#FF5A6E', 'aria': 'Circle'}),
        ('', k, 0, {'sym': 'x', 'lc': '#7FB2FF', 'aria': 'Cross', 'pressed': True}), ('', k, 2, {'sym': 'sq', 'lc': '#E28CFF', 'aria': 'Square'}))
b.stick(558, 300, 108, '#34353B', axes=(2, 3), click=None)
b.pill(372, 205, 'Select', 8, '#2B2C32', w=60)
b.pill(472, 205, 'Start', 9, '#2B2C32', w=60)

# 20 Xbox ----------------------------------------------------------------------------------------
b = board('Xbox', 'Pad · Xbox 360 (original Xbox: black/white = LB/RB)', 'Xbox 360', '#E7E8EA', 'Halo 3',
          'Xbox · Xbox 360 · the original\'s black and white buttons are LB and RB', ['xbox', 'xbox360'])
shoulders4(b, '#C9CBD0', 'LT', 'LB', 'RB', 'RT')
b.stick(150, 186, 116, '#3A3C41', tilt=(-8, 10))
b.dpad(292, 304, 100, '#56585E')
b.stick(560, 304, 104, '#3A3C41', axes=(2, 3), click=11)
diamond(b, 702, 204, 56, 52, ('Y', '#E9B520', 3, {}), ('B', '#E0373D', 1, {}), ('A', '#2EA05A', 0, {'pressed': True}), ('X', '#2F6FDB', 2, {}))
b.pill(362, 186, 'Back', 8, '#B9BBC1', w=56)
b.pill(482, 186, 'Start', 9, '#B9BBC1', w=56)
b.btn(422, 252, 48, '#C9CBD0', '', 16, ring='#7FD18B', well=None, aria='Guide')

# 21 PC Engine / TurboGrafx ----------------------------------------------------------------------
b = board('PCEngine', 'Pad · PC Engine / TurboGrafx-16 / CD / SuperGrafx / PC-FX', 'PC Engine', '#EDEDEA', 'Bonk\'s Adventure',
          'PC Engine · TurboGrafx-16 · CD · SuperGrafx · PC-FX', ['tg16', 'turbografx-cd', 'supergrafx', 'pc-fx'])
b.panel(578, 240, 500, 236, '#1E1E20', 18)
b.dpad(160, 238, 136, '#2A2A2D')
b.pill(442, 282, 'Select', 8, '#2E2E31', w=60)
b.pill(522, 282, 'Run', 9, '#2E2E31', w=60)
b.slider(634, 166, 'Turbo II')
b.slider(726, 166, 'Turbo I', on=True)
b.btn(634, 256, 68, '#3A3A3E', 'II', 0, lc='#F2F2F4')
b.btn(726, 256, 68, '#3A3A3E', 'I', 1, lc='#F2F2F4', pressed=True)

# 22 Neo Geo AES/MVS/CD --------------------------------------------------------------------------
b = board('NeoGeo', 'Pad · Neo Geo AES / MVS / CD (arcade stick)', 'Neo Geo', '#141416', 'Metal Slug',
          'Neo Geo AES · MVS · CD · four buttons in a row', ['neogeoaes', 'neogeomvs', 'neo-geo-cd'])
b.arcstick(170, 226, '#D8302F')   # 20 higher: on the middle of what shows under the bar (review round 2)
for lab, x, y, col, idx, p in (('A', 534, 256, '#D8302F', 0, True), ('B', 612, 238, '#E9B520', 1, False), ('C', 690, 226, '#2EA05A', 2, False), ('D', 768, 220, '#2C5CC7', 3, False)):
    b.btn(x, y, 60, col, lab, idx, shape='arcade', ring='#2A2A2E', well=None, pressed=p)   # 78 apart: the rings 6 clear
b.pill(352, 272, 'Select', 8, '#2A2A2E', w=60)   # under the gap between the stick and A (review S8: Start's socket touched A's ring)
b.pill(432, 272, 'Start', 9, '#2A2A2E', w=60)

# 23 Neo Geo Pocket -------------------------------------------------------------------------------
b = board('NGP', 'Pad · Neo Geo Pocket / Color', 'NGP', '#C9CCD1', 'SNK vs. Capcom: Match of the Millennium',
          'Neo Geo Pocket · Color · clicky micro-switch stick', ['neo-geo-pocket', 'neo-geo-pocket-color'])
b.stick(200, 220, 140, '#9EA2AA', gate='oct', small=True, click=None); b.spec[-1]['digital'] = True   # mednafen_ngp reads the D-pad only
b.btn(626, 250, 78, '#34363C', 'A', 0, lc='#F2F2F4')   # 16 higher: on the middle of what shows (review round 2)
b.btn(718, 204, 78, '#34363C', 'B', 1, lc='#F2F2F4', pressed=True)
b.pill(422, 284, 'Option', 9, '#8E9198', w=64)

# 24 Arcade --------------------------------------------------------------------------------------
b = board('Arcade', 'Pad · Arcade (joystick + six buttons)', 'Arcade', '#121214', 'Street Fighter II',
          'Arcade · two rows of three · Coin and Start up top', ['arcade', 'cps1', 'cps2', 'cps3'])
b.panel(422, 217, 796, 298, '#1B1530', 18)   # 24 from the sides, the bar and the foot; Coin and Start inside it (they straddled its edge)
b.arcstick(166, 262, '#D8302F')
for lab, x, y, col, idx, p in (('1', 566, 218, '#D8302F', 2, False), ('2', 644, 202, '#E9B520', 3, False), ('3', 722, 208, '#2EA05A', 4, False),
                               ('4', 572, 302, '#2C5CC7', 0, True), ('5', 650, 286, '#EDEDED', 1, False), ('6', 728, 292, '#8A4FD8', 5, False)):   # 78 apart: rings 8 clear
    # no numbers on the caps: fbneo numbers the buttons differently per game (fighters: punches on top, kicks below;
    # everything else: buttons 1 and 2 are the bottom-left pair), so any printed number would be wrong for half of them
    b.btn(x, y, 58, col, '', idx, shape='arcade', ring='#2A2A2E', well=None, pressed=p, aria='Button ' + lab)
b.btn(386, 126, 44, '#EDEDED', '', 8, shape='arcade', ring='#2A2A2E', well=None, aria='Coin'); b.text(386, 166, 'Coin')
b.btn(458, 126, 44, '#EDEDED', '', 9, shape='arcade', ring='#2A2A2E', well=None, aria='Start'); b.text(458, 166, 'Start')

# 25 Atari 2600 -----------------------------------------------------------------------------------
# stella: fire = B; the console's Game Reset = Start and Game Select = Select (most games start with Reset)
b = board('Atari', 'Pad · Atari 2600', 'Atari 2600', '#151515', 'Pitfall!',
          'Atari 2600 · Game Reset starts most games', ['atari2600', 'atari-2600-plus'])
b.keysys = True   # its switches: low console keys (part kit)
b.arcstick(150, 212, '#1E1E20', plate='#2A2A2D')   # 10 higher: the plate 10 clear of the wood (review round 2: 3)
b.key(714, 338, 130, 46, 'Game Reset', 9, '#C97A2B', '#1A1208')
b.key(130, 338, 130, 46, 'Game Select', 8, '#3A3A3E', '#ECECEC')
b.btn(694, 212, 104, '#D8302F', 'Fire', 0, pressed=True)

# 25b Atari 7800 ----------------------------------------------------------------------------------
# prosystem: left / right fire = B / A, Pause = Start, Select = Select, Reset = X
b = board('Atari7800', 'Pad · Atari 7800', 'Atari 7800', '#1A1A1C', 'Ninja Golf',
          'Atari 7800 · two fire buttons · Reset starts most games', ['atari7800'])
b.arcstick(170, 240, '#1E1E20', plate='#2A2A2D')
b.key(410, 170, 124, 40, 'Reset', 3, '#C97A2B', '#1A1208')
b.key(410, 224, 124, 40, 'Select', 8, '#3A3A3E', '#ECECEC')
b.key(410, 278, 124, 40, 'Pause', 9, '#3A3A3E', '#ECECEC')
b.btn(604, 284, 82, '#D8302F', '1', 0)   # one red for the pair, told apart by their numbers (review round 2)
b.btn(716, 226, 92, '#D8302F', '2', 1, pressed=True)

# 25c Atari 5200 ----------------------------------------------------------------------------------
# a5200: top fire = A, lower fire = B, Start = Start, Pause = Select, L = its on-screen keypad;
# keypad keys it has on buttons: 1 = R2, 3 = L2, 5 = R3, 7 = L3, * = Y, 0 = R, # = X
b = board('Atari5200', 'Pad · Atari 5200', 'Atari 5200', '#1B1B1E', 'Ms. Pac-Man',
          'Atari 5200 · Start begins a game · TV keypad shows every key', ['atari5200'])
# Two groups, one under each hand, each in one tray, both on one baseline (review A10: the keys sat in four places).
# Left, under the stick: Start and Pause over * 0 #; right, under the fire pair: TV keypad over 1 3 5 7. Over the game
# they stay in the black bars, as drawn (a hand's move would carry them over the picture at Close).
b.arcstick(140, 170, '#1E1E20', plate='#2A2A2D', round_=True)   # its round rubber boot: no octagon gate (review round 2)
b.panel(140, 317, 174, 110, '#141416', 12)    # each tray 12 round its keys
b.panel(704, 317, 226, 110, '#141416', 12)
keyrow(b, 294, [('Start', 72, 9, {'color': '#C97A2B', 'legend': '#1A1208'}), ('Pause', 72, 8)], '#3A3A3E', '#ECECEC', gap=6, cx=140)
keyrow(b, 340, [('*', 46, 2), ('0', 46, 5), ('#', 46, 3)], '#D9D9DC', '#1A1622', gap=6, cx=140)
b.key(704, 294, 104, 40, 'TV keypad', 4, '#3A3A3E', role='util')
keyrow(b, 340, [('1', 46, 7), ('3', 46, 6), ('5', 46, 11), ('7', 46, 10)], '#D9D9DC', '#1A1622', gap=6, cx=704)
b.btn(618, 206, 76, '#D8302F', 'Fire 2', 0)   # the lower fire: named as a word like the top one (review A10); the same red, its socket 24 clear of Fire's and 12 over the tray (round 2: they touched)
b.btn(730, 166, 94, '#D8302F', 'Fire', 1, pressed=True)   # its socket below the cameras' corner (y 110)

# 26 Lynx ----------------------------------------------------------------------------------------
b = board('Lynx', 'Pad · Atari Lynx', 'Lynx', '#2E2E31', 'California Games',
          'Atari Lynx', ['lynx', 'atari-lynx-mkii'])
b.dpad(160, 236, 130, '#1E1E20')
b.btn(640, 268, 84, '#45454B', 'B', 0, lc='#F2F2F4')
b.btn(740, 222, 84, '#45454B', 'A', 1, lc='#F2F2F4', pressed=True)
b.pill(320, 300, 'Option 1', 4, '#45454B', w=68)   # 90 apart: the sockets 12 clear (they were 4); 12 left of the middle: B's room
b.pill(410, 300, 'Pause', 9, '#45454B', w=68)
b.pill(500, 300, 'Option 2', 5, '#45454B', w=68)

# 27 3DO -----------------------------------------------------------------------------------------
b = board('3DO', 'Pad · 3DO', '3DO', '#151517', 'Gex',
          '3DO · X is Stop, P is Play/Pause', ['3do'])
b.shoulder(112, 72, 176, 34, 'L', 4, '#2E2E33', 'L')
b.shoulder(732, 72, 176, 34, 'R', 5, '#2E2E33', 'R')
b.dpad(162, 236, 134, '#2A2A2E')
for lab, x, y, idx, p in (('A', 578, 270, 2, False), ('B', 664, 252, 0, True), ('C', 750, 236, 1, False)):
    b.btn(x, y, 68, '#2E2E33', lab, idx, lc='#E6E6EA', pressed=p)
b.pill(364, 256, 'X · Stop', 8, '#2E2E33', w=68)   # 90 apart: the sockets 12 clear (review round 3: 6)
b.pill(454, 256, 'P · Play', 9, '#2E2E33', w=68)

# 28 WonderSwan ----------------------------------------------------------------------------------
b = board('WonderSwan', 'Pad · WonderSwan / Color / SwanCrystal', 'WonderSwan', '#AFC6DD', 'Gunpey',
          'WonderSwan · Color · SwanCrystal · Rotate turns the screen for upright games', ['wonderswan', 'wonderswan-color', 'swancrystal', 'pocket-challenge-v2', 'benesse-pocket-challenge-v2'])
# Both pads on one line, y 244, beside A and B; each plate a turned square whose rounded corners wrap its four buttons'
# sockets with 8 to spare (side = 1.41 gap + 2 corner, corner = socket radius + 8; review C14: two heights, sockets
# hanging over the plates' corners)
# (review round 2: the plates 12 further apart, they touched; over the game each keeps a faint outline: og='line')
b.panel(140, 244, 152, 152, '#93ADC8', 39, angle=45, og='line')
b.panel(340, 244, 137, 137, '#93ADC8', 36, angle=45, og='line')
for lab, (dx, dy), idx in (('X1', (0, -56), 12), ('X2', (56, 0), 15), ('X3', (0, 56), 13), ('X4', (-56, 0), 14)):
    b.btn(140 + dx * 52 // 56, 244 + dy * 52 // 56, 50, '#4D6480', lab, idx, lc='#F2F6FB')
for lab, (dx, dy), idx in (('Y1', (0, -50), 7), ('Y2', (50, 0), 5), ('Y3', (0, 50), 6), ('Y4', (-50, 0), 4)):   # mednafen_wswan: R2 R L2 L
    b.btn(340 + dx * 46 // 50, 244 + dy * 46 // 50, 44, '#566E8B', lab, idx, lc='#F2F6FB')
b.btn(636, 268, 78, '#2F3E52', 'B', 0, lc='#F2F6FB')
b.btn(730, 222, 78, '#2F3E52', 'A', 1, lc='#F2F6FB', pressed=True)
b.pill(448, 300, 'Rotate', 8, '#4D6480', w=64)   # 84 apart: the sockets 10 clear
b.pill(532, 300, 'Start', 9, '#4D6480', w=64)

# 29 ColecoVision ---------------------------------------------------------------------------------
# gearcoleco: stick = D-pad only; left / right fire = B / A; keypad 1-8 = Y X L R L2 R2 L3 R3, * = Start, # = Select,
# 9 and 0 = the left analog stick pushed (Y and X)
COL = {'1': 2, '2': 3, '3': 4, '4': 5, '5': 6, '6': 7, '7': 10, '8': 11, '9': 'a1+', '*': 9, '0': 'a0+', '#': 8}
b = board('Keypad', 'Pad · ColecoVision', 'ColecoVision', '#1C1C1E', 'Burgertime',
          'ColecoVision · number keypad picks the skill level · side fire buttons', ['colecovision'])
# Fire is pressed most: on the real controller a side button under a finger, here a big button under the right thumb
# (it was on the top edge, a stretch); the keypad, used to pick options, moves to the middle (Michael, 2026-12-11)
b.arcstick(150, 232, '#26262A', plate='#2E2E33', B=136, round_=True)   # a short stick on a round base (review round 2)
b.btn(636, 266, 82, '#E07A2E', 'Fire L', 0)   # the two side buttons one size, as on the real controller
b.btn(724, 196, 82, '#E07A2E', 'Fire R', 1)
b.panel(430, 235, 190, 200, '#2A2A2E', 14)   # 17 round its keys (no title: it sat 2 above the keys, review C8)
for i, lab in enumerate(['1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#']):
    r, c = divmod(i, 3)
    b.key(376 + c * 54, 170 + r * 42, 48, 36, lab, COL[lab], '#D9D9DC', '#1A1622')

# 29b Intellivision -------------------------------------------------------------------------------
# freeintv: disc = D-pad or left stick (16-way); side actions = B (left) and A (right), top action = Y;
# keypad digits from the keyboard, Clear = L2, Enter = R2; Start = pause, Select = swap hand controllers
b = board('Intellivision', 'Pad · Intellivision', 'Intellivision', '#2B2118', 'Astrosmash',
          'Intellivision · the gold disc steers · keypad picks options', ['intellivision'])
# Fire is pressed most: on the real controller a side button under a finger, here a big button under the right thumb
# (it was on the top edge, a stretch); the keypad, used to pick options, moves to the middle (Michael, 2026-12-11)
b.stick(150, 214, 136, '#C9A227', small=True, click=None, disc=True, notches=16)   # its 16 directions round the rim (review round 2)
b.btn(724, 216, 74, '#C9A227', 'Side R', 1, lc='#1F1B18')   # one size: the real side buttons are alike (review round 2)
b.btn(636, 274, 74, '#C9A227', 'Side L', 0, lc='#1F1B18')
b.btn(640, 168, 74, '#C9A227', 'Top', 2, lc='#1F1B18', aria='Top action')
b.key(86, 338, 120, 40, 'Pause', 9, '#4A3D32', '#EDE3C8')
b.key(214, 338, 120, 40, 'Swap hands', 8, '#4A3D32', role='util')
b.panel(440, 214, 190, 206, '#1A1410', 14)
for i, lab in enumerate(['1', '2', '3', '4', '5', '6', '7', '8', '9', 'Clear', '0', 'Enter']):
    r, c = divmod(i, 3)
    b.key(386 + c * 54, 148 + r * 44, 48, 38, lab, {'Clear': 6, 'Enter': 7}.get(lab, 'key:' + lab), '#C9A227' if len(lab) > 1 else '#E4DCC8', '#1F1B18')

# 30 Commodore 8-bit ------------------------------------------------------------------------------
# vice: fire = B; the keyboard goes to the computer (RetroArch game focus); Right Ctrl swaps the joystick port
b = board('Computer', 'Pad · Commodore 64 / 128 / VIC-20 / Plus/4', 'C64', '#8C7B63', 'Turrican',   # the breadbin's tan: its dark keys and stick stand out (review C13)
          'C64 · C128 · VIC-20 · Plus/4 · PET · Joy port swaps ports when the stick does nothing',
          ['c64', 'c128', 'commodore-64c', 'commmodore-128', 'vic-20', 'c-plus-4', 'cpet', 'acpc', 'doom'])
b.arcstick(170, 210, '#1A1A1C', plate='#2A2A2D')
b.btn(698, 206, 92, '#D8302F', 'Fire', 0, pressed=True)
b.btn(574, 246, 74, '#D8302F', '2', 1)   # the same red as Fire: a darker one read as held (review round 2)
keyrow(b, 328, [('Space', 120, 'key:space'), ('Return', 86, 'key:return'), ('Run/Stop', 86, 'key:runstop'), ('Y', 44, 'key:y'), ('N', 44, 'key:n'),
                ('1', 44, 'key:1'), ('2', 44, 'key:2'), ('3', 44, 'key:3'), ('4', 44, 'key:4'), ('Joy port', 84, 'key:rctrl', {'role': 'util'})], '#4A3D32', '#EDE3C8')   # on the middle (review C13: 50 from the left)
# the function keys games ask for (menus, player count, start): F1, F3, F5, F7, as on the C64's right side (Michael, 2026-12-11)
keyrow(b, 96, [(lab, 56, 'key:' + lab.lower()) for lab in ('F1', 'F3', 'F5', 'F7')], '#BCAE93')   # a lighter tan than the body

# 30b Amiga / CD32 --------------------------------------------------------------------------------
# puae: fire = B, second button = A; a real mouse works; CD32 pad: red B, blue A, green Y, yellow X, Play = Start
b = board('Amiga', 'Pad · Amiga / CD32 / CDTV', 'Amiga', '#D5D0C4', 'Lemmings',
          'Amiga · CD32 · CDTV · drag on the pad for the mouse', ['amiga', 'amiga-cd32', 'commodore-cdtv'])
b.trackpad(401, 167, 330, 150, 'pointer', 'Mouse', glyph=True)   # a pointer in its corner, no word (review round 2)
b.key(317, 272, 158, 38, 'Left click', 'mouse:1', '#F0ECE2', '#3A382E')
b.key(485, 272, 158, 38, 'Right click', 'mouse:3', '#F0ECE2', '#3A382E')
b.arcstick(124, 196, '#1E1E20', plate='#96917F', B=140)
# the CD32 pad's four, each numbered, one size (review round 2: red 'Fire', blue '2', green and yellow blank)
b.btn(716, 150, 92, '#D8302F', '1', 0, pressed=True, aria='Fire')
b.btn(640, 232, 60, '#2E6FD0', '2', 1)
b.btn(710, 268, 60, '#3E9B4F', '3', 2, aria='Green')     # lower between its two: the three sockets clear
b.btn(778, 232, 60, '#E0B526', '4', 3, aria='Yellow')
keyrow(b, 334, [('Space', 150, 'key:space'), ('Return', 96, 'key:return'), ('Esc', 60, 'key:esc'), ('F1', 54, 'key:f1'), ('F2', 54, 'key:f2'),
                ('Y', 48, 'key:y'), ('N', 48, 'key:n'), ('1', 48, 'key:1'), ('2', 48, 'key:2'), ('Play', 64, 9)], '#F0ECE2', '#3A382E')   # on the middle (review, missed)

# 30c ZX Spectrum ---------------------------------------------------------------------------------
# fuse: fire = A (B is "up"); without its keyboard device, Enter = L and Space = R
b = board('Spectrum', 'Pad · ZX Spectrum', 'ZX Spectrum', '#1A1A1C', 'Manic Miner',
          'ZX Spectrum · Keyboard shows every key: the stick moves, Fire types', ['zxs'])
b.arcstick(170, 226, '#1E1E20', plate='#2A2A2D')
b.key(422, 166, 140, 44, 'Enter', 4, '#D9D9DC', '#1A1622')
b.key(422, 224, 140, 44, 'Space', 5, '#D9D9DC', '#1A1622')
b.key(422, 282, 140, 44, 'Keyboard', 8, '#3A3A3E', role='util')   # Select: fuse's on-screen keyboard (stick moves, Fire types)
b.btn(690, 222, 104, '#D8302F', 'Fire', 1, pressed=True)
# (the rainbow is the backdrop's: TRIMS)

# 31 Point and click -----------------------------------------------------------------------------
b = board('Pointer', 'Pad · Point-and-click (ScummVM / DOS)', 'Point & click', '#D8D2C2', 'The Secret of Monkey Island',
          'ScummVM · DOS games · drag on the pad to move the pointer', ['scummvm', 'dos'])
b.trackpad(569, 200, 470, 208, 'pointer', 'Trackpad', r=16, glyph=True)   # a pointer in its corner, no word (review round 2)
b.key(450, 336, 226, 40, 'Left click', 'mouse:1', '#EEE9DC', '#3A3426')
b.key(688, 336, 226, 40, 'Right click', 'mouse:3', '#EEE9DC', '#3A3426')
for i, (lab, idx) in enumerate((('Esc', 'key:esc'), ('Space', 'key:space'), ('F5 · Menu', 'key:f5'), ('Enter', 'key:return'))):
    b.key(150, 116 + i * 66, 200, 46, lab, idx, '#EEE9DC', '#3A3426')

# ---- consoles added 2026-12-01. Button numbers follow each RetroArch core's own mapping
# (0 = RetroPad B, 1 = A, 2 = Y, 3 = X, 4 = L, 5 = R, 6 = L2, 7 = R2, 8 = Select, 9 = Start, 10 = L3, 11 = R3).
VEC = (1, 0, 3, 2)                                            # vecx: buttons 1-4 = A, B, X, Y
PM = {'a': 1, 'b': 0, 'c': 5, 'shake': 4, 'power': 8}         # pokemini
PICO = {'red': 'mouse:3', 'pen': 'mouse:1', 'p1': 'mouse:4', 'p1lab': 'Page back', 'p2': 'mouse:5', 'p2lab': 'Next page'}  # genesis_plus_gx
JAG = {'a': 1, 'b': 0, 'c': 2, 'pause': 8, 'option': 9}       # virtualjaguar
JAGKEY = {'0': 3, '1': 4, '2': 5, '3': 6, '4': 7, '5': 10, '6': 11, '7': 'key:7', '8': 'key:8', '9': 'key:9', '*': 'key:-', '#': 'key:='}

# 33 Vectrex --------------------------------------------------------------------------------------
b = board('Vectrex', 'Pad · Vectrex', 'Vectrex', '#17181B', 'Mine Storm',
          'Vectrex · analog stick and four buttons in a row', ['vectrex'])
b.panel(650, 250, 330, 96, '#222327', 18)    # 12 round the buttons' sockets, all round
b.stick(170, 250, 150, '#2C2D32', knob=True)            # on the buttons' line (review A21)
for i, (lab, idx) in enumerate((('1', VEC[0]), ('2', VEC[1]), ('3', VEC[2]), ('4', VEC[3]))):
    b.btn(533 + i * 78, 250, 60, '#2E2F35', lab, idx, lc='#E9E9EE', pressed=(i == 3))   # 2 smaller: the sockets 6 clear (they were 4), where they were
b.text(650, 188, 'Vectrex', color='#8D8F98', role=MARK, deco=True)   # the wordmark: decoration, hidden over the game (review A21)

# 34 Pokémon mini ---------------------------------------------------------------------------------
b = board('PokemonMini', 'Pad · Pokémon mini', 'Pokémon mini', '#3F7FCB', 'Pokémon Pinball mini',
          'Pokémon mini · C is the shoulder button · Shake = shake the console', ['pokemon-mini'])
b.shoulder(720, 72, 196, 36, 'C', PM['c'], '#2C5E9E', 'R')
b.shoulder(124, 72, 196, 36, 'Shake', PM['shake'], '#2C5E9E', 'L')
b.dpad(156, 240, 128, '#24272E')
b.btn(636, 278, 72, '#24272E', 'B', PM['b'], lc='#F2F4F8')
b.btn(732, 230, 84, '#24272E', 'A', PM['a'], lc='#F2F4F8', pressed=True)
b.pill(422, 300, 'Power', PM['power'], '#2C5E9E', w=64, ccol='#06101C')   # (review round 2: 4.3 to 1)

# 35 Supervision ----------------------------------------------------------------------------------
b = board('Supervision', 'Pad · Watara Supervision', 'Supervision', '#B4B6BA', 'Crystball',
          'Watara Supervision', ['supervision'])
b.dpad(160, 240, 130, '#1F2024')
b.btn(640, 276, 74, '#2A2B30', 'B', 0, lc='#F2F2F4')
b.btn(734, 230, 74, '#2A2B30', 'A', 1, lc='#F2F2F4', pressed=True)
b.pill(96, 128, 'Select', 8, '#6E7078', w=64)
b.pill(748, 128, 'Start', 9, '#6E7078', w=64)
b.grille(776, 326, 4)

# 36 SG-1000 --------------------------------------------------------------------------------------
b = board('SG1000', 'Pad · SG-1000 / SC-3000 (SJ-150 joypad)', 'SG-1000', '#E9E6DC', 'Girl\'s Garden',
          'SG-1000 · SC-3000 · Pause is the button on the console', ['sg1000', 'sc3000'])
# one centre line, y 220 (review S10; round 2: on the middle of what shows); the pill with its caption centred on it
b.dpad(170, 220, 134, '#1D1D20', style='square')
b.btn(626, 220, 80, '#1D1D20', '1', 0, lc='#F2F2F4')
b.btn(734, 220, 80, '#1D1D20', '2', 1, lc='#F2F2F4', pressed=True)
b.pill(422, 213, 'Pause', 9, '#C8362E', w=68)

# 37 Sega Pico ------------------------------------------------------------------------------------
# picodrive (the stream server runs Pico on it; Genesis Plus GX showed a black picture): pad only.
# D-pad = the four direction buttons, or the pen while a pen mode is on; B = red button, A = pen button,
# Start = pen up / down (it starts lifted), Y = pen on the storybook, X = pen on the tablet, L / R = page back / next
b = board('Pico', 'Pad · Sega Pico (storybook, pen and buttons)', 'Pico', '#F0B92B', 'Ecco Jr.',
          'Sega Pico · pick Pen on book or Pen on tablet, then the arrows move the pen', ['sega-pico'])
b.shoulder(124, 72, 196, 36, 'Page back', 4, '#FBF6E4', 'L')
b.shoulder(720, 72, 196, 36, 'Next page', 5, '#FBF6E4', 'R')
b.dpad(150, 236, 136, '#2E6FD0')
b.panel(410, 236, 190, 182, '#E2A81C', 16)   # 15 round its keys and its PEN caption (review round 2: 'Pen' four times)
b.text(410, 161, 'Pen')   # kept over the game, as V.Smile's colour words: it names the three keys (review round 3)
b.key(410, 192, 160, 40, 'On book', 2, '#FBF6E4')
b.key(410, 240, 160, 40, 'On tablet', 3, '#FBF6E4')
b.key(410, 288, 160, 40, 'Up / down', 9, '#FBF6E4')   # cream as its neighbours: only a key that starts a game is bright (review X11)
b.btn(628, 282, 84, '#2E6FD0', 'Pen', 1, lc='#F4F8FF')
b.btn(736, 216, 104, '#D8302F', 'Red', 0, pressed=True)

# 38 Jaguar ---------------------------------------------------------------------------------------
b = board('Jaguar', 'Pad · Atari Jaguar / Jaguar CD', 'Jaguar', '#1A1A1D', 'Tempest 2000',
          'Atari Jaguar · Jaguar CD · number keypad for weapon and view keys', ['jaguar', 'atari-jaguar-cd'])
b.dpad(140, 232, 128, '#26262A')
# Pause and Option above the keypad, between the D-pad and the fire buttons, as on the real pad (review round 2)
b.pill(356, 96, 'Pause', JAG['pause'], '#3A3A40', w=72)   # 92 apart: the sockets 10 clear (they were 4)
b.pill(448, 96, 'Option', JAG['option'], '#3A3A40', w=72)
b.panel(402, 246, 172, 196, '#232326', 14)
for i, lab in enumerate(['1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#']):
    r, c = divmod(i, 3)
    b.key(352 + c * 50, 180 + r * 44, 44, 38, lab, JAGKEY[lab], '#3A3A3E', '#ECECEC')
b.btn(580, 290, 70, '#C4261F', 'C', JAG['c'], lc='#FFECEA')
b.btn(664, 246, 70, '#C4261F', 'B', JAG['b'], lc='#FFECEA')
b.btn(748, 202, 70, '#C4261F', 'A', JAG['a'], lc='#FFECEA', pressed=True)

# 39 Arcadia 2001 ---------------------------------------------------------------------------------
# amiarcadia: keypad 1 2 4 5 0 6 = B A Y X R R3, Enter = R2, Clear = L3; 3 7 8 9 only as keyboard digits
ARC = {'1': 0, '2': 1, '3': 'key:3', '4': 2, '5': 3, '6': 11, '7': 'key:7', '8': 'key:8', '9': 'key:9', 'CL': 10, '0': 5, 'EN': 7}
b = board('Arcadia', 'Pad · Arcadia 2001 (and its many clones)', 'Arcadia 2001', '#2B2622', 'Cat Trax',
          'Arcadia 2001 · side buttons fire · keypad picks the game', ['arcadia-2001'])
# Fire is pressed most: on the real controller a side button under a finger, here one big button (both side buttons fire) under the right thumb
# (it was on the top edge, a stretch); the keypad, used to pick options, moves to the middle (Michael, 2026-12-11)
b.btn(714, 214, 100, '#C9A227', 'Fire', 1, lc='#1F1B18')
b.stick(150, 210, 136, '#3A332D', small=True, knob=True)
b.panel(440, 206, 190, 206, '#1F1B18', 14)
for i, lab in enumerate(['1', '2', '3', '4', '5', '6', '7', '8', '9', 'CL', '0', 'EN']):
    r, c = divmod(i, 3)
    b.key(386 + c * 54, 140 + r * 44, 48, 38, lab, ARC[lab], '#C9A227' if lab in ('CL', 'EN') else '#E4DCC8', '#1F1B18')
b.key(440, 338, 150, 40, 'Start', 9, '#C9A227', '#1F1B18')
b.key(80, 338, 108, 40, 'Option A', 8, '#4A423A', '#EDE3C8')
b.key(200, 338, 108, 40, 'Option B', 4, '#4A423A', '#EDE3C8')

# 40 Atari ST -------------------------------------------------------------------------------------
# hatari: mouse = real mouse; joystick = D-pad, fire = B; Select = mouse/joystick (older builds), X = its keyboard
b = board('AtariST', 'Pad · Atari ST', 'Atari ST', '#C9C7BD', 'Dungeon Master',
          'Atari ST · drag on the pad for the mouse · stick + Fire for action games', ['atari-st'])
b.trackpad(401, 167, 330, 150, 'pointer', 'Mouse', glyph=True)   # a pointer in its corner, no word (review round 2)
b.key(317, 272, 158, 38, 'Left click', 'mouse:1', '#ECEAE0', '#3A382E')
b.key(485, 272, 158, 38, 'Right click', 'mouse:3', '#ECEAE0', '#3A382E')
b.arcstick(124, 196, '#1E1E20', plate='#8E8C80', B=140)
b.btn(712, 176, 96, '#D8302F', 'Fire', 0, pressed=True)
b.key(654, 266, 80, 40, 'Mouse', 8, '#6E6C60', role='util', hand='r')   # (the stick / mouse switch: 'Stick/Mouse' did not fit, review round 2)   # switch keys under Fire (review C7: grey pills)
b.key(752, 266, 100, 40, 'Keyboard', 3, '#6E6C60', role='util', hand='r')   # the longer word on the wider key (review round 3)
keyrow(b, 334, [('Space', 150, 'key:space'), ('Return', 96, 'key:return'), ('Esc', 60, 'key:esc'), ('F1', 54, 'key:f1'), ('F10', 54, 'key:f10'),
                ('Y', 48, 'key:y'), ('N', 48, 'key:n'), ('1', 48, 'key:1'), ('2', 48, 'key:2'), ('3', 48, 'key:3')], '#ECEAE0', '#3A382E')

# 41 Super Cassette Vision ------------------------------------------------------------------------
# emuscv: stick, left button = B, right button = A, Start = both + EN, Select = its own keypad; keyboard digits, Enter = EN, Backspace = CL, F9 = Pause
b = board('SCV', 'Pad · Epoch Super Cassette Vision', 'Super Cassette Vision', '#D8D2C2', 'Astro Wars',
          'Super Cassette Vision · Start gets past most title screens', ['epoch-super-cassette-vision'])
# Fire is pressed most: on the real controller a side button under a finger, here a big button under the right thumb
# (it was on the top edge, a stretch); the keypad, used to pick options, moves to the middle (Michael, 2026-12-11)
b.btn(636, 266, 76, '#B83D26', 'Fire L', 0, lc='#FFF3EE')
b.btn(724, 196, 88, '#B83D26', 'Fire R', 1, lc='#FFF3EE')
b.stick(150, 214, 136, '#2B2B2E', small=True, knob=True)
b.panel(470, 206, 190, 206, '#2B2B2E', 14)
for i, lab in enumerate(['7', '8', '9', '4', '5', '6', '1', '2', '3', '0', 'CL', 'EN']):
    r, c = divmod(i, 3)
    b.key(416 + c * 54, 140 + r * 44, 48, 38, lab, {'CL': 'key:backspace', 'EN': 'key:return'}.get(lab, 'key:' + lab), '#B83D26' if lab in ('CL', 'EN') else '#EDE8DA', '#FFF3EE' if lab in ('CL', 'EN') else '#2B2B2E')
b.key(80, 338, 108, 40, 'Start', 9, '#B83D26', '#FFF3EE')
b.key(200, 338, 108, 40, 'Pause', 'key:f9', '#EDE8DA', '#2B2B2E')
b.key(320, 338, 108, 40, 'TV keypad', 8, '#EDE8DA', role='util')

# 42 Fairchild Channel F --------------------------------------------------------------------------
# freechaf: D-pad = move; Y / A = twist left / right, X = pull up, B = push down; Start = console buttons, Select = swap hands
b = board('ChannelF', 'Pad · Fairchild Channel F (the plunger stick)', 'Channel F', '#2A211B', 'Video Whizball',
          'Channel F · the stick also twists, pulls up and pushes down', ['fairchild-channel-f'])
b.dpad(156, 232, 134, '#16120F')
diamond(b, 680, 222, 74, 68,
        ('Pull', '#E0A526', 3, {}), ('Twist R', '#16120F', 1, {'lc': '#F3E7CF'}), ('Push', '#E0A526', 0, {}), ('Twist L', '#16120F', 2, {'lc': '#F3E7CF'}))
b.key(400, 190, 150, 42, 'Console buttons', 9, '#4A3D32', '#F3E7CF')   # quiet: gold was Pull and Push's colour (review X11)
b.key(400, 246, 150, 42, 'Swap hands', 8, '#4A3D32', role='util')
b.text(400, 156, 'Pick with ◀ ▶', deco=True)   # what Console buttons does: ◀ ▶ pick one of the console's buttons, any button presses it

# 43 MSX / MSX2 -----------------------------------------------------------------------------------
# bluemsx: joystick = D-pad, trigger A = A, trigger B = B, Select = its own keyboard (newer builds); the real keyboard passes through
b = board('MSX', 'Pad · MSX / MSX2', 'MSX', '#2C3340', 'Knightmare',
          'MSX · MSX2 · many games start with Space or F1, and some play on the cursor keys', ['msx', 'msx2'])
b.arcstick(120, 190, '#C8362E', plate='#1E232C', B=136)
b.btn(726, 176, 88, '#C8362E', 'A', 1, lc='#FFF1EE', pressed=True)
b.btn(626, 216, 72, '#C8362E', 'B', 0)   # the same red as A (review round 2: the dark one read as held)
# every row on the stage's middle (review, missed: they started 60 from the left); Keyboard, the switch to its own
# keyboard, a key at the end of the F-row, 16 apart (review C7: a blue pill wedged against the stick)
keyrow(b, 112, [(lab, 50, 'key:' + lab.lower()) for lab in ('F1', 'F2', 'F3', 'F4', 'F5')] + [('Keyboard', 92, 8, {'role': 'util'})], '#55A6C9', '#10202A', h=38, cx=422)   # (92: its word 10 clear of the key's sides, review round 3: 6)
cx, cy = 422, 222
b.key(cx, cy - 42, 58, 38, '▲', 'key:up', '#DADDE3', '#1E232C')
b.key(cx - 62, cy, 58, 38, '◀', 'key:left', '#DADDE3', '#1E232C')
b.key(cx, cy, 58, 38, '▼', 'key:down', '#DADDE3', '#1E232C')
b.key(cx + 62, cy, 58, 38, '▶', 'key:right', '#DADDE3', '#1E232C')
keyrow(b, 328, [('Space', 170, 'key:space'), ('Return', 100, 'key:return'), ('Esc', 62, 'key:esc'), ('Stop', 62, 'key:end'),
                ('1', 50, 'key:1'), ('2', 50, 'key:2'), ('3', 50, 'key:3'), ('Y', 50, 'key:y'), ('N', 50, 'key:n')], '#DADDE3', '#1E232C', h=42)

# 44 Odyssey 2 / Videopac -------------------------------------------------------------------------
# o2em: joystick = D-pad, Action = B, Select = its own keyboard; keys 0-6 = X L R L2 R2 L3 R3, the rest from the keyboard
O2 = {'0': 3, '1': 4, '2': 5, '3': 6, '4': 7, '5': 10, '6': 11, '7': 'key:7', '8': 'key:8', '9': 'key:9', 'Clear': 'key:end', 'Enter': 'key:return'}
b = board('Odyssey2', 'Pad · Magnavox Odyssey 2 / Philips Videopac', 'Odyssey 2', '#B9BDC4', 'K.C. Munchkin!',
          'Odyssey 2 · Videopac · press a number at SELECT GAME, then play', ['odyssey-2', 'philips-videopac-g7000', 'videopac-g7400'])
b.arcstick(124, 206, '#1C1C1E', plate='#3A3C42', B=140)
b.panel(456, 214, 250, 216, '#2A2C31', 14)
for i, lab in enumerate(['1', '2', '3', '4', '5', '6', '7', '8', '9', 'Clear', '0', 'Enter']):
    r, c = divmod(i, 3)
    b.key(376 + c * 80, 140 + r * 49, 72, 42, lab, O2[lab], '#55A6C9' if len(lab) > 1 else '#E3E6EB', '#16181C')
b.btn(716, 190, 100, '#C8362E', 'Action', 0, lc='#FFF1EE', pressed=True)
b.key(716, 290, 88, 40, 'Keyboard', 8, '#55585F', role='util', hand='r')   # one look for every switch (review C7: a pill here)

# 45 RCA Studio II / Toshiba Visicom (MAME) --------------------------------------------------------------
# MAME reads two 10-key keypads from the keyboard: A = Q W E / A S D / Z X C (1-9) and Left Alt (0), B = the number pad;
# Clear (F3) is the console's reset. A game starts after Clear, then a number (Studio II carts: 1, Visicom carts: 5).
STA = {'1': 'key:q', '2': 'key:w', '3': 'key:e', '4': 'key:a', '5': 'key:s', '6': 'key:d', '7': 'key:z', '8': 'key:x', '9': 'key:c', '0': 'key:lalt'}
b = board('StudioII', 'Pad · RCA Studio II / Toshiba Visicom (two keypads)', 'Studio II', '#2A2723', 'Speedway',
          'Studio II · Visicom · press Reset, then a number starts the game · keypad A player 1, B player 2', ['rca-studio-ii', 'visicom'])
for cx, lab in ((206, 'Keypad A'), (638, 'Keypad B')):
    b.panel(cx, 242, 246, 272, '#3A3631', 16)
    b.text(cx, 120, lab, deco=True)   # the panel's title: hidden over the game with the panel (review C11)
for side, cx in (('A', 206), ('B', 638)):
    for i, lab in enumerate(['1', '2', '3', '4', '5', '6', '7', '8', '9', '0']):
        r, c = divmod(i, 3)
        x = cx + (c - 1) * 76 if lab != '0' else cx
        idx = STA[lab] if side == 'A' else 'key:kp' + lab
        b.key(x, 164 + r * 56, 68, 48, lab, idx, '#E8E2D6', '#1E1B17')
b.key(422, 242, 104, 56, 'Reset', 'key:f3', '#C8362E', '#FFF1EE')

# 46 Hartung Game Master (MAME) --------------------------------------------------------------------------
# MAME (libretro): BUTTON1 = RetroPad B (0), BUTTON2 = A (1). The real handheld: D-pad left, B and A right, Select / Start.
b = board('GameMaster', 'Pad · Hartung Game Master', 'Game Master', '#3A3B40', 'Continental Galaxy',
          'Hartung Game Master', ['hartung'])
b.dpad(160, 240, 132, '#1E1E22')
b.pill(388, 300, 'Select', 8, '#6E7078', w=60, angle=-25)
b.pill(466, 300, 'Start', 9, '#6E7078', w=60, angle=-25)
b.btn(640, 276, 72, '#B8BBC2', 'B', 1, lc='#26272B')
b.btn(732, 230, 72, '#B8BBC2', 'A', 0, lc='#26272B', pressed=True)
b.grille(776, 326, 4)

# 47 Casio PV-1000 (MAME) ------------------------------------------------------------------------------
# MAME (libretro): joystick (D-pad), BUTTON1 = 0, BUTTON2 = 1, Select, Start. Two players.
b = board('PV1000', 'Pad · Casio PV-1000', 'PV-1000', '#E4E1D8', 'Pooyan',
          'Casio PV-1000', ['casio-pv-1000'])
b.dpad(170, 236, 134, '#26272B', style='square')
b.btn(626, 236, 80, '#C8362E', '1', 0, lc='#FFF1EE')   # on the D-pad's line (as review S10 for the Master System)
b.btn(734, 236, 80, '#C8362E', '2', 1, lc='#FFF1EE', pressed=True)
b.pill(380, 300, 'Select', 8, '#7C7A74', w=64)
b.pill(464, 300, 'Start', 9, '#7C7A74', w=64)

# 48 Super A'Can (MAME) --------------------------------------------------------------------------------
# A Super NES-like pad. MAME (libretro): A = BUTTON1 (0), X = BUTTON2 (1), B = BUTTON3 (2), Y = BUTTON4 (3), L (4), R (5).
# Letters sit where the real pad has them (A right, B bottom, X top, Y left); each sends what MAME reads for it.
b = board('SuperACan', "Pad · Super A'Can", "Super A'Can", '#2E3038', 'Sango Fighter',
          "Super A'Can", ['super-acan'])
b.shoulder(124, 72, 196, 36, 'L', 4, '#555864', 'L')
b.shoulder(720, 72, 196, 36, 'R', 5, '#555864', 'R')
b.dpad(160, 246, 140, '#1C1D22')
b.pill(376, 256, 'Select', 8, '#6A6D78', w=60, angle=-25)
b.pill(466, 256, 'Start', 9, '#6A6D78', w=60, angle=-25)
diamond(b, 680, 238, 58, 56, ('X', '#3D7BD9', 1, {'lc': '#F2F6FF'}), ('A', '#D94141', 0, {'lc': '#FFF2F2', 'pressed': True}),
        ('B', '#E0B32E', 2, {'lc': '#2B2208'}), ('Y', '#3FAE5A', 3, {'lc': '#0F2E17'}))

# 49 VTech V.Smile (MAME) ------------------------------------------------------------------------------
# MAME (libretro): joystick; Green = BUTTON1 (0), Blue = BUTTON2 (1), Yellow = BUTTON3 (2), Red = BUTTON4 (3),
# OK = BUTTON5 (4), Quit = BUTTON6 (5), Help = BUTTON7 (L3, 10), ABC = BUTTON8 (R3, 11). The real pad: a joystick on the
# left, a big Enter (OK) button, four colour buttons in a row along the top, Help / Exit / ABC small.
b = board('VSmile', 'Pad · VTech V.Smile', 'V.Smile', '#2D6CC0', 'Alphabet Park Adventure',
          'V.Smile · colour buttons, OK, Help, Quit, ABC', ['vsmile'])
b.stick(190, 246, 140, '#F2C230', gate='oct', small=True, click=None, knob=True); b.spec[-1]['digital'] = True
for x, lab, col, idx, lc in ((520, 'Red', '#D93A3A', 3, '#FFF2F2'), (602, 'Yellow', '#F2C230', 2, '#3A2C00'),
                             (684, 'Green', '#3FAE5A', 0, '#F0FFF3'), (766, 'Blue', '#2F7FE0', 1, '#F2F6FF')):
    b.btn(x, 156, 64, col, '', idx, aria=lab)
    b.text(x, 202, lab)
b.btn(680, 290, 96, '#F2C230', 'OK', 4, lc='#3A2C00', pressed=True)
b.pill(390, 180, 'Help', 10, '#1E4E8E', w=64)   # 66 apart: each caption 10 clear of the next socket (review C8)
b.pill(390, 246, 'ABC', 11, '#1E4E8E', w=64)
b.pill(390, 312, 'Quit', 5, '#1E4E8E', w=64)

# 50 Casio Loopy (MAME) --------------------------------------------------------------------------------
# MAME (libretro): A = BUTTON1 (0), B = BUTTON2 (1), C = BUTTON3 (2), D = BUTTON4 (3), L = BUTTON5 (4), R = BUTTON6 (5),
# Start (9); seen on a seat 2026-12-11 (Start, A, B). Its mouse (a few drawing games) works only with MAME's Controller =
# Mouse for that game, which no seat sets: no trackpad here until one does (the port is the pad's or the mouse's).
b = board('Loopy', 'Pad · Casio Loopy', 'Loopy', '#F1E4EA', 'Anime Land',
          'Casio Loopy', ['casio-loopy'])
b.shoulder(124, 72, 196, 36, 'L', 4, '#C6A3B4', 'L')
b.shoulder(720, 72, 196, 36, 'R', 5, '#C6A3B4', 'R')
b.dpad(160, 246, 140, '#3A3338')
b.pill(422, 276, 'Start', 9, '#A97F93', w=56)   # its socket keeps the right hand's room (S8: sockets count)
diamond(b, 680, 238, 58, 56, ('D', '#E07BA6', 3, {'lc': '#4A0F26'}), ('B', '#E07BA6', 1, {'lc': '#4A0F26'}),
        ('A', '#D9487F', 0, {'lc': '#FFF3F8', 'pressed': True}), ('C', '#E07BA6', 2, {'lc': '#4A0F26'}))

# 51 Entex Adventure Vision (MAME) ------------------------------------------------------------------------
# MAME (libretro): the joystick, BUTTON1-4 = 0-3 (the console has the same four on each side of the stick). No Start:
# games ask their questions at the start ("PLAYERS?") and take the buttons as answers. Seen on a seat 2026-12-11.
b = board('AdvVision', 'Pad · Entex Adventure Vision', 'Adventure Vision', '#2A2426', 'Defender',
          "Adventure Vision · the buttons also answer a game's questions at the start", ['adventure-vision'])
b.stick(190, 246, 140, '#C8362E', gate='oct', small=True, click=None, knob=True); b.spec[-1]['digital'] = True
for x, y, lab, idx in ((604, 186, '1', 0), (726, 186, '2', 1), (604, 304, '3', 2), (726, 304, '4', 3)):   # 120 apart: the sockets 28 clear (review round 2: they touched)
    b.btn(x, y, 80, '#D9D2C6', lab, idx, lc='#2A2426', pressed=lab == '1')

# 52 Tiger Game.com (MAME) ------------------------------------------------------------------------------
# MAME (libretro): A-D = pad 0-3 through the seats' controller file (system/mame/ctrlr/gamecom_pad.cfg); Menu, Sound,
# Pause and Reset reach MAME as keyboard keys M, S, V, N. Its home screen is touch only and answers no click from the
# seats: the controller file makes pad 4 (L, or key T) a touch on its Cartridge icon, which starts the game (seats
# session, 2026-12-11: Centipede, L -> Main Menu, A -> "Get ready player 1"). No other touch.
b = board('GameCom', 'Pad · Tiger Game.com', 'Game.com', '#3B3E45', 'Centipede',
          'Game.com · Cartridge starts the game', ['game-dot-com'])
b.key(422, 92, 150, 40, 'Cartridge', 4, '#E0B32E', '#2B2208')
b.dpad(160, 246, 140, '#1E1F23')
for y, lab, key in ((141, 'Menu', 'key:m'), (207, 'Sound', 'key:s'), (273, 'Pause', 'key:v'), (339, 'Reset', 'key:n')):   # 66 apart: each caption 10 clear of the next socket (review C8: 4)
    b.pill(422, y, lab, key, '#6B6F79', w=62)   # (captions under them: the pill's own width keeps the right hand's room)
diamond(b, 680, 238, 58, 56, ('D', '#C9CCD3', 3, {'lc': '#24262B'}), ('B', '#C9CCD3', 1, {'lc': '#24262B'}),
        ('A', '#E0B32E', 0, {'lc': '#2B2208', 'pressed': True}), ('C', '#C9CCD3', 2, {'lc': '#24262B'}))

# 23 Each console's own finish, in the backdrop: nothing moves. At most one per console, only where a player would name
# it (Michael, 2026-12-13); the fake metal, the gloss, the ribs, the N64's grips and the thin painted lines are gone.
TRIMS = {   # sideways (the bar covers the top 44 px)
    'Atari': [('wood', 16, 72)],                                         # the 2600's woodgrain, its two switches centred on it (review A14)
    # (no Virtual Boy stripe: an edge-to-edge line under B read as a stray line on a smooth backdrop; its red is the A / B caps, review round 2)
    'Spectrum': [('flash', 'br', 170, 120, 62)],                       # its rainbow, off the bottom-right corner (review C16)
}
TALL_TRIMS = {   # upright: the face starts at its own top
    'Atari': [('wood', 10, 64)],                                          # under the Game Select / Game Reset row, centred on it
    'Spectrum': [('flash', 'tr', 90, 150, 62)],                        # its rainbow, across the top-right corner, 18 clear of Fire (review C16, round 2)
    # (no Virtual Boy stripe: the shoulders fill the top and B's socket the bottom, review N16)
}
for bd in BOARDS: bd.trims, bd.tall_trims = TRIMS.get(bd.bkey, []), TALL_TRIMS.get(bd.bkey, [])

# 32 How touch works ------------------------------------------------------------------------------
import copy
n64 = [x for x in BOARDS if x.bkey == 'N64'][0]
b = board('TouchRules', 'Pad · How touch works (N64 shown): hit areas, floating stick, slide between buttons, vibration', 'N64', n64.shell, 'Super Mario 64', '', [])
b.parts = list(n64.finish().parts)
def note(x, y, text, w=None):
    b.add('<span aria-hidden="true" style="position: absolute; left: %dpx; top: %dpx; transform: translate(-50%%, -50%%); padding: 5px 10px; border-radius: 10px; background: rgba(20,10,34,.92); color: #F4EEFF; font-family: Inter, sans-serif; font-size: 11px; font-weight: 600; white-space: nowrap; box-shadow: 0 2px 6px rgba(0,0,0,.35)">%s</span>' % (x, y, text))
for c in n64.spec:
    if c['t'] == 'btn':
        d = c['d'] + 18
        b.add('<div aria-hidden="true" style="position: absolute; left: %dpx; top: %dpx; width: %dpx; height: %dpx; border-radius: 50%%; border: 2px dashed rgba(192,140,255,.95)"></div>' % (c['x'] - d / 2, c['y'] - d / 2, d, d))
    elif c['t'] == 'dpad':
        d = c['s'] + 26
        b.add('<div aria-hidden="true" style="position: absolute; left: %dpx; top: %dpx; width: %dpx; height: %dpx; border-radius: 50%%; border: 2px dashed rgba(192,140,255,.95)"></div>' % (c['x'] - d / 2, c['y'] - d / 2, d, d))
# floating stick zone: the whole lower-left area
b.add('<div aria-hidden="true" style="position: absolute; left: 22px; top: 176px; width: 220px; height: 186px; border-radius: 26px; border: 2px dashed rgba(61,220,151,.95); background: rgba(61,220,151,.08)"></div>')
note(170, 372, 'Stick zone: the stick centres where your thumb lands')
note(512, 150, 'D-pad: diagonals, slide around without lifting')
# slide B -> A
b.add('<svg aria-hidden="true" width="844" height="390" viewBox="0 0 844 390" style="position: absolute; left: 0; top: 0"><defs><marker id="arr" markerWidth="8" markerHeight="8" refX="6" refY="4" orient="auto"><path d="M0 0L8 4L0 8z" fill="#FFD34E"/></marker></defs><path d="M586 262 Q600 284 610 290" fill="none" stroke="#FFD34E" stroke-width="3" stroke-dasharray="5 4" marker-end="url(#arr)"/></svg>')
note(600, 362, 'Slide from B onto A: A takes over')
note(430, 344, 'Every press: short vibration')
note(560, 118, 'Dashed = touch area, larger than the drawing')

# ---- sides: which hand each piece belongs to ------------------------------------------------------
# The app pulls each hand's pieces toward the middle (the player's "Spread", pad_touch.js PadTouch.place): left-hand
# pieces move by var(--tl), right-hand ones by var(--tr), middle ones by var(--tc). Each control gets a side in the
# json; each drawn piece follows the control it belongs to (data-c / data-dpad / data-cap / data-kid, else the control
# it sits on, else the control it labels); a piece spanning both hands keeps each edge with its own hand.
SW = 844
def side_of(c):
    x = c.get('x', c.get('cx', SW / 2)); mid = SW * .28 < x < SW * .72
    if c.get('idx') == 16 or c['t'] in ('key', 'trackpad'): return 'c'
    if mid and (c['t'] == 'pill' or (c['t'] == 'btn' and max(c.get('d', 0), c.get('h') or 0) <= 56)): return 'c'
    return 'l' if x < SW / 2 else 'r'
def band(x): return 'l' if x < SW * .28 else 'r' if x > SW * .72 else 'c'
def cbox(c):
    t = c['t']
    if t == 'kidney':
        w = 2 * c['r'] + c['w']; return (c['cx'] - w / 2, c['cy'] - w / 2, c['cx'] + w / 2, c['cy'] + w / 2)
    if t == 'btn': w, h = c['d'], c.get('h') or c['d']
    elif t == 'dpad': w = h = c['s']
    elif t == 'stick': w = h = c['B']
    else: w, h = c.get('w', 40), c.get('h', 40)
    return (c['x'] - w / 2, c['y'] - h / 2, c['x'] + w / 2, c['y'] + h / 2)
def ccentre(c): return (c.get('x', c.get('cx', 0)), c.get('y', c.get('cy', 0)))
TVAR = {'l': 'var(--tl, 0px)', 'r': 'var(--tr, 0px)', 'c': 'var(--tc, 0px)'}
LEFT = re.compile(r'left: (-?[\d.]+)px')
# Pieces that move on their own, sideways over the game (pad_touch.js tuck): the shoulder buttons, up against the
# top edge and into the black bar beside the picture. Their left, top and width add --m<n>x / y / w (n: the control's n).
# Also Select and Start (idx 8, 9 in the middle): down into the bars' bottom corners.
def MOVED(c):
    if c is None: return None
    if c['t'] == 'shoulder' or (c.get('side') == 'c' and c.get('idx') in (8, 9) and c['t'] in ('pill', 'btn')): return (c['n'],)
    return None
def cluster_sides(spec):
    # A small button in the middle band counts as a middle piece (Start, - and +), unless it is one of a hand's cluster
    # of buttons: its socket within 50 of a like-sized button of that hand (the rule _retype sizes letters by). The
    # Genesis and Saturn X sat left of the band's edge and stayed behind when the right hand moved: X and Y ran into
    # each other over a 4:3 game on an 800 x 360 phone (review round 3).
    def near(a, b):
        ra, rb = max(a['d'], a['h']) / 2, max(b['d'], b['h']) / 2
        return math.hypot(a['x'] - b['x'], a['y'] - b['y']) - ra - rb <= 50 and max(ra, rb) / min(ra, rb) <= 1.35
    btns = [c for c in spec if c['t'] == 'btn' and c.get('shape') != 'pad' and c.get('idx') != 16]
    for _ in range(3):
        for c in btns:
            if c['side'] != 'c': continue
            hands = set(o['side'] for o in btns if o is not c and o['side'] != 'c' and near(c, o))
            if len(hands) == 1: c['side'] = hands.pop()
def sided_parts(bd):
    for c in bd.spec: c['side'] = bd.hands.get(c['n']) or side_of(c)
    cluster_sides(bd.spec)
    out = []
    for p in bd.parts:
        tag = p[:p.index('>') + 1] if '>' in p else p
        rest = p[len(tag):]
        if 'inset: 0' in tag or 'right: 8px' in tag: out.append(p); continue
        m = re.search(r'data-(?:c|dpad|cap|kid)="(\d+)"', tag)
        lm = LEFT.search(tag); own = None
        if m: own = bd.spec[int(m.group(1))]; side = own['side']
        elif lm:
            wm = re.search(r'(?:width: |width=")(-?[\d.]+)', tag); hm = re.search(r'top: (-?[\d.]+)px', tag)
            hh = re.search(r'(?:height: |height=")(-?[\d.]+)', tag)
            x0, w = float(lm.group(1)), (float(wm.group(1)) if wm else 0)
            y = (float(hm.group(1)) + (float(hh.group(1)) / 2 if (hh and wm) else 0)) if hm else 0
            cx = x0 + w / 2
            if w >= SW * .5:
                sl, sr = band(x0), band(x0 + w)
                if sl != sr:
                    t2 = LEFT.sub(lambda q: 'left: calc(%spx + %s)' % (q.group(1), TVAR[sl]), tag, count=1)
                    t2 = re.sub(r'width: (-?[\d.]+)px', lambda q: 'width: calc(%spx + %s - %s)' % (q.group(1), TVAR[sr], TVAR[sl]), t2, count=1)
                    out.append(t2 + rest); continue
                side = sl
            else:
                hits = [c for c in bd.spec if cbox(c)[0] - 6 <= cx <= cbox(c)[2] + 6 and cbox(c)[1] - 6 <= y <= cbox(c)[3] + 6]
                if not hits:  # a printed label: the nearest control, if close
                    near = sorted(bd.spec, key=lambda c: (ccentre(c)[0] - cx) ** 2 + (ccentre(c)[1] - y) ** 2)[:1]
                    hits = [c for c in near if abs(ccentre(c)[0] - cx) < 70 and abs(ccentre(c)[1] - y) < 70]
                own = min(hits, key=lambda c: (cbox(c)[2] - cbox(c)[0]) * (cbox(c)[3] - cbox(c)[1])) if hits else None
                side = own['side'] if own else band(cx)
        elif 'left: 0;' in tag:
            side = 'c'
        else:
            out.append(p); continue
        mv = MOVED(own)
        if lm: t2 = LEFT.sub(lambda q: 'left: calc(%spx + %s%s)' % (q.group(1), TVAR[side], mv and ' + var(--m%dx, 0px)' % mv[0] or ''), tag, count=1)
        else: t2 = tag.replace('left: 0;', 'left: calc(0px + %s);' % TVAR[side], 1)
        if mv:  # a piece moved on its own (pad_touch.js offPicture): its top and width too
            t2 = re.sub(r'top: (-?[\d.]+)px', lambda q: 'top: calc(%spx + var(--m%dy, 0px))' % (q.group(1), mv[0]), t2, count=1)
            t2 = re.sub(r'width: (-?[\d.]+)px', lambda q: 'width: calc(%spx + var(--m%dw, 0px))' % (q.group(1), mv[0]), t2, count=1)
        out.append(t2 + rest)
    return out

# ---- write ---------------------------------------------------------------------------------------
os.makedirs(os.path.join(OUT, 'project'), exist_ok=True)
spec, problems = {}, []
for bd in BOARDS:
    for p in bd.check(): problems.append('%s: %s' % (bd.bkey, p))
fatal = [p for p in problems if ': ink: ' in p or ': font: ' in p]
if fatal: raise SystemExit('a label does not read (Board.ink_problems):\n' + '\n'.join(fatal))
fatal = [p for p in problems if ': drawn: ' in p]
if fatal: raise SystemExit('drawings run into each other or the edge (Board.drawn_problems):\n' + '\n'.join(fatal))
for bd in BOARDS:
    with open(os.path.join(OUT, 'project', 'Pad%s.dc.html' % bd.bkey), 'w', encoding='utf-8', newline='\n') as f:
        f.write(bd.html(bd.game, bd.caption))
    spec[bd.bkey] = {'title': bd.title, 'shell': bd.shell, 'systems': bd.systems, 'controls': bd.spec}
# phone pads: app/assets/pads/<Family>.html (face) + <Family>.json (touch map) + index.json (console slug -> family)
assets = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'assets')  # flat: aapt2 on Windows stores subfolders with backslashes
os.makedirs(assets, exist_ok=True)
# the part kit's shared rules, once for every face (sideways and upright): touchpad.html and phone.html load it
with open(os.path.join(assets, 'pad_kit.css'), 'w', encoding='utf-8', newline='\n') as f:
    f.write(kit.KIT_CSS)
index = {}
for bd in BOARDS:
    if bd.bkey == 'TouchRules': continue
    keep = bd.parts; bd.parts = sided_parts(bd); bd.ink = drawn_boxes(bd.parts, bd.spec, SW, bd.drawn)
    with open(os.path.join(assets, 'pad_' + bd.bkey + '.html'), 'w', encoding='utf-8', newline='\n') as f:
        f.write(bd.phone_html())
    bd.parts = keep
    with open(os.path.join(assets, 'pad_' + bd.bkey + '.json'), 'w', encoding='utf-8') as f:
        json.dump({'shell': bd.shell, 'name': bd.title_short, 'controls': bd.spec, 'ink': bd.ink}, f, separators=(',', ':'), ensure_ascii=False)
    for slug in bd.systems:
        if slug != '*': index.setdefault(slug, bd.bkey)
with open(os.path.join(assets, 'pad_index.json'), 'w', encoding='utf-8') as f:
    json.dump(index, f, separators=(',', ':'))
with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'pads.json'), 'w', encoding='utf-8') as f:
    json.dump(spec, f, indent=1, ensure_ascii=False)
print('%d boards' % len(BOARDS))
print('\n'.join(problems) or 'no overlaps')
print(json.dumps([[b.bkey, b.title] for b in BOARDS]))
