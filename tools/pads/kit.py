# The part kit: the drawing layer of every controller face (gen_pads.py Board's primitives call it; gen_tall.py
# reuses those). The "Tactile" direction, made matte (Michael, 2026-12-13): matte, soft-touch plastics; depth from form
# shading (lit top, core shadow, side wall, contact shadow), not gloss; a soft sheen only where the real part is glossy
# (the Atari ball-top, the SNES face buttons a little). One key light from the top, 12 degrees left.
# Every part is one parameterised template: part(x, y, size..., base colour, label, sh = the colour under it) -> HTML
# (centre x, y = the control's touch box, which the root .tk is exactly). Every drawing rule lives in one stylesheet,
# KIT_CSS, written once to app/assets/pad_kit.css (gen_pads.py) and loaded once by each page (touchpad.html,
# phone.html); per instance only CSS custom properties (from the base colour and the surface by tone() and the rules
# below) and, for shaped parts, a small inline SVG.
# Pressed (the pages, pad_touch.js): class "on" on the part's root (D-pad: plus data-dir="u|r|d|l|ul|ur|dl|dr").
# Over the game: class "og" on the stage, --see on it. Nothing in the box changes, so the touch maps stay.
import colorsys, json, math, os, re

FONT = "Roboto, 'Segoe UI', system-ui, -apple-system, sans-serif"
ACCENT = '#B48CFF'

# ============================================================ colour
def clamp(v, a=0.0, b=1.0): return max(a, min(b, v))
def rgb(h):
    h = h.lstrip('#'); return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))
def hexc(t): return '#%02X%02X%02X' % tuple(max(0, min(255, int(round(v)))) for v in t)
def rgba(c, a):
    r, g, b = rgb(c); return 'rgba(%d,%d,%d,%.2f)' % (r, g, b, a)
def rgbt(c):
    r, g, b = rgb(c); return '%d,%d,%d' % (r, g, b)
def hls(c):
    r, g, b = [v / 255 for v in rgb(c)]; return colorsys.rgb_to_hls(r, g, b)
def from_hls(h, l, s):
    r, g, b = colorsys.hls_to_rgb(h % 1, clamp(l), clamp(s)); return hexc((r * 255, g * 255, b * 255))
def lum(c):
    f = lambda v: v / 12.92 if v <= 0.03928 else ((v + 0.055) / 1.055) ** 2.4
    r, g, b = [f(v / 255) for v in rgb(c)]
    return .2126 * r + .7152 * g + .0722 * b
def contrast(a, b):
    la, lb = lum(a), lum(b); return (max(la, lb) + .05) / (min(la, lb) + .05)
def mix(a, b, t):
    """b painted over a at opacity t (how the screen blends it)."""
    A, B = rgb(a), rgb(b); return hexc(tuple(x + (y - x) * t for x, y in zip(A, B)))

def tone(c, k):
    """THE colour rule. k > 0 lighter, k < 0 darker.
    Lighter: mix toward white by k (the light is warm: the hue leans a little toward yellow).
    Darker:  scale HSV value by (1 + k) and raise saturation a little (the hue leans away from yellow), so chroma
             falls with the light instead of turning grey or olive: dark yellow goes amber, dark lavender goes indigo,
             a dark grey stays the same grey."""
    r, g, b = [v / 255 for v in rgb(c)]
    h, s, v = colorsys.rgb_to_hsv(r, g, b)
    hd = ((h * 360 - 60 + 180) % 360) - 180          # signed distance from yellow
    lean = 12 * min(1, abs(k)) * min(1, s * 1.6)     # degrees; none on greys
    if k >= 0:
        lean = min(lean, abs(hd))
        r, g, b = [x + (1 - x) * k for x in (r, g, b)]
        h2, s2, v2 = colorsys.rgb_to_hsv(r, g, b)
        h2 = (h * 360 - math.copysign(lean, hd)) / 360
    else:
        h2, s2, v2 = (h * 360 + math.copysign(lean, hd)) / 360, min(1, s * (1 + .25 * -k)), v * (1 + k)
    r, g, b = colorsys.hsv_to_rgb(h2 % 1, max(0, min(1, s2)), max(0, min(1, v2)))
    return hexc((r * 255, g * 255, b * 255))

# ---- OKLCH (over-the-game glass and the D-pad's direction arc: equal steps of lightness on every hue)
def _lin(c):
    c /= 255.0; return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
def _gam(c):
    c = max(0.0, min(1.0, c)); v = 12.92 * c if c <= 0.0031308 else 1.055 * c ** (1 / 2.4) - 0.055; return v * 255
def lch(hx):
    r, g, b = [_lin(v) for v in rgb(hx)]
    l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b
    m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b
    s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b
    l, m, s = [math.copysign(abs(x) ** (1 / 3), x) for x in (l, m, s)]
    L = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
    A = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    B = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    return L, math.hypot(A, B), math.degrees(math.atan2(B, A)) % 360
def from_lch(L, C, h):
    L = max(0.0, min(1.0, L))
    for _ in range(40):
        A, B = C * math.cos(math.radians(h)), C * math.sin(math.radians(h))
        l_ = L + 0.3963377774 * A + 0.2158037573 * B
        m_ = L - 0.1055613458 * A - 0.0638541728 * B
        s_ = L - 0.0894841775 * A - 1.2914855480 * B
        l, m, s = l_ ** 3, m_ ** 3, s_ ** 3
        out = (4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
               -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
               -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)
        if all(-0.001 <= v <= 1.001 for v in out): break
        C *= 0.92
    return hexc(tuple(_gam(v) for v in out))

def ink_pol(c, pol):
    """Legend ink of one polarity ('L' light, 'D' dark): a near-white or near-black of the cap's own hue."""
    return tone(c, .94) if pol == 'L' else tone(c, -.84)

def ink_for(c):
    """Legend ink of a lone cap (keys, small buttons): whichever polarity reads better."""
    light, dark = ink_pol(c, 'L'), ink_pol(c, 'D')
    return light if contrast(light, c) >= contrast(dark, c) * .82 else dark

def ink_ts(ink, c):
    """The legend's faint emboss: a light legend a soft shadow under it, a dark one a faint light edge."""
    return '0 1px 0 rgba(0,0,0,.30)' if lum(ink) > lum(c) else '0 1px 0 rgba(255,255,255,.20)'

def cluster_pol(colors):
    """One ink for a whole group (a face's four buttons, its shoulders): the polarity whose worst cap reads best, so
    a cluster never mixes black and white letters. When even that one falls under 3:1 on some cap (the SNES: pale
    lavender X / Y beside deep purple A / B), each cap keeps its own ink (None), as today."""
    best = None
    for pol in ('L', 'D'):
        worst = min(contrast(ink_pol(c, pol), c) for c in colors)
        if best is None or worst > best[1] + (.25 if pol == 'D' else 0): best = (pol, worst)   # ties stay light
    return best[0] if best[1] >= 3.0 else None

def print_ink(sh):
    """Ink printed on the shell (captions, the SNES letters): the shell's hue, far from it in lightness."""
    return tone(sh, -.72) if hls(sh)[1] > .5 else tone(sh, .78)

def light_shell(sh):
    """A light surface for the press glow: OKLCH L > .58 (light grey, cream, white). The GameCube indigo (L .42)
    counts as dark, so a neutral cap's glow on it is white, never violet on violet."""
    return lch(sh)[0] > .58

def oklab(c):
    L, C, h = lch(c); return L, C * math.cos(math.radians(h)), C * math.sin(math.radians(h))

def okdist(a, b):
    A, B = oklab(a), oklab(b); return math.sqrt(sum((x - y) ** 2 for x, y in zip(A, B)))

WHITE_GLOW = '#F4F0FF'

def coloured(c):
    """A cap of a colour a player would name (red, a yellow Y, a blue A), not a grey, black, white or cream."""
    h, l, s = hls(c)
    return s > .20 and .10 < l < .93 and not (l > .78 and s < .50)

def glowc(c, sh):
    """The press glow, one rule for every part (review round 2: the D-pad and the shoulders glowed in the app's violet
    while the face buttons glowed in their own colours; the app's accent is no console's colour): a coloured cap glows
    in its own hue; everything else (neutral caps, D-pads, sticks, shoulders, keys, pads) white. It has to show on the
    surface it spreads over (sh):
    Dark or mid surface (OKLCH L <= .68): the cap's own hue at HLS L .66 (saturation >= .85), or white; white too when
      that hue sits too close to the surface (violet on the GameCube indigo, purple on the SNES dish).
    Light surface: a light glow cannot show, so a coloured cap's is a saturated tint of its hue darker than the surface
      (OKLCH L = surface - .24, chroma >= .15), and a neutral part's a darker neutral of the shell's own tint, under a
      white bloom (bloom())."""
    h, l, s = hls(c)
    Ls, Cs, hs = lch(sh)
    if Ls <= .68:
        g = from_hls(h, .66, max(.85, s)) if coloured(c) else WHITE_GLOW
        return g if okdist(g, sh) >= .30 else WHITE_GLOW
    if not coloured(c): return from_lch(max(.18, Ls - .50), min(Cs, .025), hs)
    Lc, Cc, hc = lch(c)
    return from_lch(min(.66, Ls - .24), max(.15, Cc), hc)

def bloom(c, sh):
    """The glow's outer layer: the glow's own colour, but white for a neutral part on a light surface."""
    return '#FFFFFF' if (lch(sh)[0] > .68 and not coloured(c)) else glowc(c, sh)

def glow_vars(gl, sh, gl2=None):
    """The glow's two soft layers (no crisp inner line); a little stronger on a light surface, and stronger again the
    closer the glow sits to the surface (white on the SNES dish, green on white), up to 1.35x. gl2: the outer bloom's
    colour (bloom()), else the glow's."""
    light = light_shell(sh)
    k = min(1.35, max(1.0, .50 / max(.05, okdist(gl, sh))))
    v = {'gl': rgba(gl, min(.85, (.58 if light else .52) * k)), 'gl2': rgba(gl2 or gl, min(.50, (.34 if light else .28) * k))}
    if gl2 and gl2 != gl:
        # A neutral part on a light shell: a soft dark glow under a white bloom. It has to reach past the thumb that
        # makes it: about 1.5:1 against the shell 10 px outside the socket, as a coloured cap's glow keeps (review
        # round 3: blur 7, spread 3 was a crisp rim 4 px wide, under 1.15:1 from 6 px out, so a held PlayStation cross
        # was hard to tell from a free one). The white bloom starts where the dark ends (NEUTRAL_GLOW).
        (b1, s1), (b2, s2) = NEUTRAL_GLOW
        v.update(gl=rgba(gl, .95), gb='%dpx' % b1, gs='%dpx' % s1, gb2='%dpx' % b2, gs2='%dpx' % s2)
    return v

GLOW = ((10, 2), (22, 7))         # the press glow's two box-shadow layers (blur, spread): .tk .ring
NEUTRAL_GLOW = ((15, 5), (20, 14))  # the same two for a neutral part on a light shell (glow_vars)
HANDS_GAP = 28                    # pad_touch.js: the least the two hands' pieces keep between them, design px

def glow_profile(alpha, blur, spread, d):
    """How opaque a box-shadow glow (blur, spread) is d px outside its element's edge (a Gaussian edge, sigma blur/2)."""
    return alpha * .5 * (1 + math.erf((spread - d) / (blur / 2) / math.sqrt(2)))

def og_glass(c):
    """Over the game a cap is a dark glass: its own hue at OKLCH L <= .30 and little chroma, so white or tinted labels
    keep 4.5:1 over any picture, a white sky too (review round 2: L .50 let light caps go grey and white legends fall
    to 2:1 over a bright frame, and coloured caps mixed with the picture: a yellow Y over the sky read khaki). A
    coloured cap keeps its colour in its ring and its letter (og_ring, og_ink), as a cloud-gaming pad does."""
    L, C, h = lch(c)
    return from_lch(min(L, .30), min(C, .05), h)

def og_ring(c):
    """Over the game: a coloured cap's ring is its own colour, clear and solid; any other cap's a light edge."""
    L, C, h = lch(c)
    if coloured(c): return from_lch(min(max(L, .70), .80), max(min(C, .20), .12), h)
    return from_lch(max(L, .84), min(C, .16), h)

def og_ink(c):
    """Over the game: a coloured cap's letter in a light tint of its colour (it reads on the dark glass), else white."""
    L, C, h = lch(c)
    return from_lch(.92, min(C, .09), h) if coloured(c) else '#FFFFFF'

def lip_for(sh, target):
    """The lit lower lip of a recess on a dark shell: the lightest it needs to be to separate at 1x."""
    for i in range(1, 60):
        c = tone(sh, i * .01)
        if contrast(c, sh) >= target: return c
    return tone(sh, .6)

# ============================================================ the light
LX, LY = -.21, -.978          # toward the light: top, slightly left (12 deg)
DX, DY = -LX, -LY             # shadows fall this way
GA = 168                      # CSS gradient angle that runs from the lit side to the shaded side

def cap_vars(c, sh, sheen=0.0, pol=None):
    """Every raised part from its base colour c on the colour under it sh. sheen > 0 only where the real part is
    glossy (the Atari ball-top, the SNES face buttons a little). pol: the cluster's ink polarity ('L' / 'D')."""
    h, l, s = hls(c)
    dark = l < .30
    ink = ink_pol(c, pol) if pol else ink_for(c)
    light_ink = lum(ink) > lum(c)
    gl = glowc(c, sh)
    gw = og_glass(c)
    col = coloured(c)
    spa = (.05 if dark else .07 if l < .62 else .09) + sheen
    v = {
        't0': tone(c, .20 if dark else .15), 't1': c, 't2': tone(c, -.24), 'w0': tone(c, -.46),
        'hl': rgba(tone(c, .75), .20 if dark else .30),                  # soft bevel on the lit edge
        'rim': rgba(tone(c, .45), .08 if dark else .12),                 # faint bounce on the lower edge
        'sp': rgba('#FFFFFF', min(.32, spa)),                            # small, faint specular (none on matte parts)
        'ed': rgba(tone(c, -.72), .48),                                  # hairline edge
        'dsh': rgba(tone(c, -.70), .42),                                 # shadow inside a dish
        'cs': rgba(tone(sh, -.88), .34 if hls(sh)[1] > .45 else .55),    # contact shadow, tinted by the shell
        'ink': ink, 'ts': ink_ts(ink, c),
        **glow_vars(gl, sh, bloom(c, sh)),
        'ogc': rgbt(gw), 'ogw': rgbt(tone(gw, -.45)), 'ogr': rgba(og_ring(c), 1 if col else .92),
        **({'ogi': og_ink(c), 'ogrw': '2px'} if col else {}),
    }
    # Light on light (the Wii's white buttons on its white shell read as outlined circles, not buttons): a pale cap on
    # a pale surface of nearly its own tone cannot be told from it by colour, so form carries it, more the closer the
    # two are: a clearly lit top (lighter than the surface), a core shadow low on the cap, a deeper wall and edge and a
    # firmer contact shadow. Still matte: no specular, no gloss.
    # (review round 3: a lit top, a darker wall and a firm edge inside a dark socket still read as a ring round a
    # flat disc. The form has to be on the cap and under it, not round it: the top falls from near white at the
    # upper left to a clear shade at the lower right, a wide soft core shadow lies low on the cap (--ry / --rb), the
    # contact shadow falls further and softer (--cy / --cb), and the hairline edge is fainter. The socket round such
    # a cap is shallower too: light_on_light(), Kit.btn / pill.)
    k = light_on_light(c, sh)
    if k > 0:
        v.update({'t0': tone(c, .15 + .55 * k), 't1': tone(c, .12 * k), 't2': tone(c, -.24 - .14 * k), 'w0': tone(c, -.46 - .08 * k),
                  'hl': rgba('#FFFFFF', .30 + .60 * k), 'ed': rgba(tone(c, -.72), .48 - .12 * k),
                  'cs': rgba(tone(sh, -.88), .34 + .26 * k),
                  'rim': rgba(tone(c, -.72), .34 * k), 'ry': '%spx' % f1(-2 - 5 * k), 'rb': '%spx' % f1(2.5 + 7.5 * k), 'rs': '%spx' % f1(-1 - 1.5 * k),
                  'cy': '%spx' % f1(2 + 2.5 * k), 'cb': '%spx' % f1(4 + 3 * k)})
    return v

def light_on_light(c, sh):
    """How much a pale, uncoloured cap on a pale surface needs form to carry it: 0 (told apart by tone) to 1 (the same
    tone: the Wii's white buttons on its white shell). Both OKLCH L > .74, falling to 0 at .12 of L apart."""
    Lc, Ls = lch(c)[0], lch(sh)[0]
    return clamp(1 - abs(Lc - Ls) / .12) if (Lc > .74 and Ls > .74 and not coloured(c)) else 0

def sock_sat(sh):
    """A recess's saturation: a grey or near-white shell (OKLCH chroma < .02) keeps its own, so white stays white;
    a coloured one deepens a little."""
    h, l, s = hls(sh)
    if lch(sh)[1] < .02: return s
    return min(1, s * 1.15 + .03 * min(1, (s / .30) ** 2))

def sock_vars(sh, depth=1.0):
    """A recess cut in the colour under it: same hue, more saturation, lit as the inverse of a cap (shaded under the
    upper lip, lit lower inner wall and lower lip). On dark shells (L < .30) the floor stays near the shell's tone and
    the recess is carried by the upper inner shadow and a lit lower lip with a minimum contrast. depth < 1: a thinner,
    lighter socket (the shoulders')."""
    h, l, s = hls(sh)
    s2 = sock_sat(sh)
    if l < .30:   a1, a0, fsa = .50, .96, .78
    elif l < .55: a1, a0, fsa = .64, .90, .60
    else:         a1, a0, fsa = .74, .90, .44
    a1, a0 = 1 - (1 - a1) * depth, 1 - (1 - a0) * depth
    shadow = from_hls(h, l * .22, s2)
    if l < .30:
        lip = lip_for(sh, 1.85); lp, fl = rgba(lip, .95), rgba(lip, .45)
    elif l < .55:
        lip = lip_for(sh, 1.40); lp, fl = rgba(lip, .80), rgba(tone(sh, .35), .22)
    else:
        lp, fl = rgba(tone(sh, .70), .80), rgba(tone(sh, .50), .30)
    return {
        'f1': from_hls(h, l * a1, s2), 'f0': from_hls(h, l * a0, s2),
        'fs': rgba(shadow, fsa * (.55 + .45 * depth)),
        'fl': fl, 'lp': lp,
        'lt': rgba(from_hls(h, l * .40, s2), .30 if l > .55 else .45),
        'pi': print_ink(sh),
    }

def vstyle(d): return ''.join('--%s:%s;' % (k, v) for k, v in d.items())
def f1(v): return ('%.2f' % v).rstrip('0').rstrip('.')

# ============================================================ geometry helpers
def rpath(pts, radii, k=.5523):
    """Closed polygon with rounded corners (cubic arcs), per-vertex radius."""
    n = len(pts); out = []
    for i in range(n):
        p0, p1, p2 = pts[i - 1], pts[i], pts[(i + 1) % n]
        r = radii[i] if isinstance(radii, (list, tuple)) else radii
        v1 = (p0[0] - p1[0], p0[1] - p1[1]); l1 = math.hypot(*v1)
        v2 = (p2[0] - p1[0], p2[1] - p1[1]); l2 = math.hypot(*v2)
        r = min(r, l1 / 2, l2 / 2)
        a = (p1[0] + v1[0] / l1 * r, p1[1] + v1[1] / l1 * r); b = (p1[0] + v2[0] / l2 * r, p1[1] + v2[1] / l2 * r)
        c1 = (a[0] + (p1[0] - a[0]) * k, a[1] + (p1[1] - a[1]) * k); c2 = (b[0] + (p1[0] - b[0]) * k, b[1] + (p1[1] - b[1]) * k)
        out.append('%s%s %sC%s %s %s %s %s %s' % ('M' if i == 0 else 'L', f1(a[0]), f1(a[1]), f1(c1[0]), f1(c1[1]), f1(c2[0]), f1(c2[1]), f1(b[0]), f1(b[1])))
    return ''.join(out) + 'Z'

def cross_pts(a, L):
    return [(-a, -L), (a, -L), (a, -a), (L, -a), (L, a), (a, a), (a, L), (-a, L), (-a, a), (-L, a), (-L, -a), (-a, -a)]

def oct_pts(apo, cx=0, cy=0):
    R = apo / math.cos(math.pi / 8)
    return [(cx + R * math.cos(math.radians(-112.5 + 45 * i)), cy + R * math.sin(math.radians(-112.5 + 45 * i))) for i in range(8)]

def poly(pts): return 'M' + 'L'.join('%s %s' % (f1(a), f1(b)) for a, b in pts) + 'Z'

def facet_tone(base, nx, ny, k_hi=.34, k_lo=.50):
    """A flat facet facing (nx, ny) on screen, lit by the one light."""
    d = nx * LX + ny * LY
    return tone(base, k_hi * d) if d >= 0 else tone(base, k_lo * d)

def tri(cx, cy, rot, sz):
    pts = [(0, -sz), (sz * .95, sz * .62), (-sz * .95, sz * .62)]
    ca, sa = math.cos(math.radians(rot)), math.sin(math.radians(rot))
    return rpath([(cx + x * ca - y * sa, cy + x * sa + y * ca) for x, y in pts], sz * .16)

def arc(r, a0, a1):
    x0, y0 = r * math.cos(math.radians(a0)), r * math.sin(math.radians(a0))
    x1, y1 = r * math.cos(math.radians(a1)), r * math.sin(math.radians(a1))
    return 'M%s %sA%s %s 0 0 1 %s %s' % (f1(x0), f1(y0), f1(r), f1(r), f1(x1), f1(y1))

def circ(r, cx=0, cy=0):
    return 'M%s %sA%s %s 0 1 0 %s %sA%s %s 0 1 0 %s %sZ' % (f1(cx - r), f1(cy), f1(r), f1(r), f1(cx + r), f1(cy), f1(r), f1(r), f1(cx - r), f1(cy))

def stop(off, c):
    if c.startswith('rgba'):
        return '<stop offset="%s" stop-color="%s" stop-opacity="%.2f"/>' % (f1(off), hex_of(c), re_alpha(c))
    return '<stop offset="%s" stop-color="%s"/>' % (f1(off), c)
def re_alpha(c): return float(c.rsplit(',', 1)[1].rstrip(')'))
def hex_of(c):
    if c.startswith('#'): return c
    r, g, b = [int(t) for t in c[c.index('(') + 1:].split(',')[:3]]
    return hexc((r, g, b))

DIRS = (('u', -90, (0, -1)), ('r', 0, (1, 0)), ('d', 90, (0, 1)), ('l', 180, (-1, 0)))

def sym_svg(sym, col, s, ink=True):
    """Drawn symbols (never text glyphs): minus, plus, home, start, cap (Capture) on small buttons; PlayStation symbols
    (strokes in their own colours, col); N64 C arrows. ink=True: drawn in the cap's ink (currentColor: .tk .sym takes
    var(--ink)), white over the game."""
    cls = 'ink' if ink else 'col'
    if ink: col = 'currentColor'
    if sym == 'minus':  g = '<rect class="%s" x="22" y="43.5" width="56" height="13" rx="6.5" fill="%s"/>' % (cls, col)
    elif sym == 'plus': g = '<path class="%s" d="M43.5 28.5a6.5 6.5 0 0 1 13 0V43.5H71.5a6.5 6.5 0 0 1 0 13H56.5V71.5a6.5 6.5 0 0 1-13 0V56.5H28.5a6.5 6.5 0 0 1 0-13H43.5Z" fill="%s"/>' % (cls, col)
    elif sym == 'home': g = '<path class="%s" d="%s" fill="%s"/>' % (cls, rpath([(50, 22), (80, 49), (70, 49), (70, 78), (30, 78), (30, 49), (20, 49)], 3), col)
    elif sym == 'start': g = '<path class="%s" d="%s" fill="%s"/>' % (cls, rpath([(36, 26), (76, 50), (36, 74)], 5), col)
    elif sym == 'cap': g = '<circle class="%s" cx="50" cy="50" r="21" fill="none" stroke="%s" stroke-width="10.8"/>' % (cls, col)
    # PlayStation symbols: today's geometry and weight (gen_pads.py SYMS, a 24 grid at stroke 2.6), scaled to 100
    elif sym == 'tri': g = '<path class="%s" d="M50 16.7L87.5 79.2H12.5Z" fill="none" stroke="%s" stroke-width="10.8" stroke-linejoin="round"/>' % (cls, col)
    elif sym == 'cir': g = '<circle class="%s" cx="50" cy="50" r="33.3" fill="none" stroke="%s" stroke-width="10.8"/>' % (cls, col)
    elif sym == 'x':   g = '<path class="%s" d="M20.8 20.8L79.2 79.2M79.2 20.8L20.8 79.2" stroke="%s" stroke-width="10.8" stroke-linecap="round"/>' % (cls, col)
    elif sym == 'sq':  g = '<rect class="%s" x="20.8" y="20.8" width="58.3" height="58.3" rx="6.25" fill="none" stroke="%s" stroke-width="10.8"/>' % (cls, col)
    elif sym in ('cu', 'cr', 'cd', 'cl'):
        # the N64 C buttons: the raised triangle only, as on the real caps (review round 2: a 'C' and a font arrow),
        # drawn, the D-pad arrows' shape, about .36 of the cap (s: .24 of it), in the cap's ink (the span's colour)
        rot = {'cu': 0, 'cr': 90, 'cd': 180, 'cl': 270}[sym]
        return ('<span class="lb cbl"><svg class="sym" viewBox="0 0 100 100" width="%s" height="%s">'
                '<path class="ink" d="%s" fill="currentColor" transform="rotate(%d 50 50)"/></svg></span>'
                % (f1(s * 1.9), f1(s * 1.9), rpath([(50, 18), (90, 82), (10, 82)], 9), rot))
    else: g = ''
    sz = f1(s)
    return '<svg class="sym" viewBox="0 0 100 100" width="%s" height="%s">%s</svg>' % (sz, sz, g)

# The Wii Classic Controller's a b x y: lowercase in Nintendo's rounded lettering. Drawn, so every phone shows the same
# shapes (Roboto's bold lowercase read as a different controller): one round-capped stroke of even weight per letter
# on a 100 grid, x-height 34..76 (the box centred on the cap), b's ascender to 12, y's tail to 90. As a label it is
# sized by the font-size of its span (gen_pads _retype sets it for the cluster): the box is 1.3em, its x-height .55em
# (Roboto Bold's is .53). Over the game a dark halo stroke under it (.gh) keeps the white letter readable.
GLYPHS = {
    'a': 'M37 41C41 36.5 46 35 51 35C59.5 35 64 39.5 64 48V76M64 61C60 57 55 55.5 49.5 55.5C40.5 55.5 35.5 60 35.5 66C35.5 72 40.5 76.5 48 76.5C55 76.5 60.5 73 64 67',
    'b': 'M36 12V76M36 55.5C36 43 44 34.5 53 34.5C62.5 34.5 68.5 43.5 68.5 55.5C68.5 67.5 62.5 76.5 53 76.5C44 76.5 36 68 36 55.5',
    'x': 'M35 35L66 76M66 35L35 76',
    'y': 'M34 35L51 72M68 35L47 82C44.5 88 41 90.5 35 90.5',
}
def glyph_svg(ch):
    d = GLYPHS[ch]
    return ('<svg class="sym gl" viewBox="0 0 100 100" style="width: 1.3em; height: 1.3em" aria-hidden="true">'
            '<path class="gh" d="%s" fill="none" stroke="rgba(0,0,0,.55)" stroke-width="21" stroke-linecap="round" stroke-linejoin="round"/>'
            '<path d="%s" fill="none" stroke="currentColor" stroke-width="12.5" stroke-linecap="round" stroke-linejoin="round"/></svg>' % (d, d))

# ============================================================ the shared stylesheet
KIT_CSS = r"""
.tk{position:absolute;box-sizing:border-box;margin:0;padding:0;border:0;background:none;
  --ux:0;--uy:1;--dx:.21;--dy:.978;--ga:168deg;--wall:3px;--sk:6px;
  font-family:FONT;font-weight:700;line-height:1;-webkit-tap-highlight-color:transparent}
.tk *{box-sizing:border-box}
.tk i,.tk b{position:absolute;display:block;font-style:normal}
.tk>svg{position:absolute;overflow:visible;pointer-events:none}
.tk .lb{position:relative;z-index:2;color:var(--ink);text-shadow:var(--ts);white-space:nowrap}

/* socket: a recess in the surface under the part, lit as the inverse of a cap */
.tk .sock{inset:calc(-1 * var(--sk));border-radius:inherit;background:linear-gradient(var(--ga),var(--f1),var(--f0) 75%);
  box-shadow:inset calc(var(--dx) * 1.5px) calc(var(--dy) * 2.5px) 3.5px var(--fs),
    inset calc(var(--dx) * -1px) calc(var(--dy) * -1px) 0 var(--fl),
    calc(var(--dx) * 1px) calc(var(--dy) * 1px) 0 var(--lp),
    calc(var(--dx) * -.75px) calc(var(--dy) * -.75px) 0 var(--lt)}

/* press glow: soft, from the socket's edge outward, in a colour picked to show on the surface (glowc). Two wide
   blurred layers and no crisp inner one, so it never reads as a focus ring */
.tk .ring{inset:calc(-1 * var(--sk));border-radius:inherit;opacity:0;transition:opacity .08s;
  box-shadow:0 0 var(--gb,10px) var(--gs,2px) var(--gl),0 0 var(--gb2,22px) var(--gs2,7px) var(--gl2)}
.tk.on .ring{opacity:1}

/* the moving wrapper: a plain transform (old WebViews sink too; a stick's tilt on [data-cap] is never touched) */
.tk .mv{inset:0;border-radius:inherit;transition:transform .05s ease-out}
.tk.on .mv{transform:translate(calc(var(--ux) * (var(--wall) - .6px)),calc(var(--uy) * (var(--wall) - .6px)))}

/* the cap: body + soft bevel + side wall + contact shadow in one box-shadow list */
.tk .cap{inset:0;border-radius:inherit;display:flex;align-items:center;justify-content:center;
  box-shadow:inset calc(var(--dx) * 1px) calc(var(--dy) * 1px) 0 var(--hl),
    inset calc(var(--dx) * -1.5px) calc(var(--dy) * var(--ry,-2px)) var(--rb,2.5px) var(--rs,-1px) var(--rim),
    0 0 0 .6px var(--ed),
    calc(var(--ux) * var(--wall)) calc(var(--uy) * var(--wall)) 0 var(--w0),
    calc(var(--ux) * var(--wall) + var(--dx) * 1.5px) calc(var(--uy) * var(--wall) + var(--dy) * var(--cy,2px)) var(--cb,4px) var(--cs);
  transition:box-shadow .05s ease-out}
.tk.on .cap{box-shadow:inset calc(var(--dx) * 1px) calc(var(--dy) * 1px) 0 var(--hl),
    inset calc(var(--dx) * -1.5px) calc(var(--dy) * var(--ry,-2px)) var(--rb,2.5px) var(--rs,-1px) var(--rim),
    0 0 0 .6px var(--ed),
    calc(var(--ux) * .6px) calc(var(--uy) * .6px) 0 var(--w0),
    calc(var(--dx) * .6px) calc(var(--dy) * 1px) 1.5px var(--cs)}
.tk .cap::after{content:"";position:absolute;inset:0;border-radius:inherit;pointer-events:none;z-index:1;opacity:0;
  background:radial-gradient(closest-side,rgba(0,0,0,.03) 35%,rgba(0,0,0,.18));transition:opacity .05s}
.tk.on .cap::after{opacity:1}

/* 1-2. round button: matte dome; concave dish (SNES X/Y); small (Start/Home) */
.tk-btn{border-radius:50%}
.tk-btn .cap{background:radial-gradient(30% 20% at 40% 20%,var(--sp),rgba(255,255,255,0)),
  radial-gradient(circle at 42% 30%,var(--t0) 0%,var(--t1) 48%,var(--t2) 100%)}
/* a square key (the Master System's 1 / 2): flat, so lit from the top down, never a spherical hot spot */
.tk-btn.sq .cap{background:linear-gradient(180deg,var(--q0) 0%,var(--t1) 52%,var(--q2) 100%)}
/* concave (SNES X/Y): the rim is lit at the top and falls to shadow at the bottom; the dish is shaded under the
   upper rim and comes back only to the body colour at the bottom, so the light runs one way (never a washer ring) */
.tk-btn.ccv .cap{background:linear-gradient(var(--ga),var(--t0) 4%,var(--t1) 42%,var(--t2) 100%)}
.tk-btn.ccv .cap::before{content:"";position:absolute;inset:9%;border-radius:50%;
  background:radial-gradient(44% 28% at 56% 84%,var(--sp),rgba(255,255,255,0)),linear-gradient(var(--ga),var(--t2) 0%,var(--t1) 70%,var(--t1) 100%);
  box-shadow:inset calc(var(--dx) * 1.5px) calc(var(--dy) * 2.5px) 3.5px var(--dsh)}
.tk-btn.sm{--wall:2px}
.tk .sym{position:relative;z-index:2;display:block;overflow:visible;color:var(--ink)}
.tk .lb .sym{color:inherit}
.tk .gh{display:none}
.tk .cbl{display:flex;align-items:center;letter-spacing:0}
.tk .cbl .sym{margin:0}
.tk .ogl{display:none}

/* 3. pill (Start/Select): matte rubber, its caption printed on the shell (does not move) */
.tk-pill{border-radius:999px;--wall:2.5px}
.tk-pill .cap{background:linear-gradient(var(--ga),var(--t0),var(--t1) 50%,var(--t2))}
.tk .cpt{position:absolute;left:50%;top:calc(100% + var(--sk) + 6px);transform:translateX(-50%);
  font-size:11px;letter-spacing:.12em;text-transform:uppercase;color:var(--pi);white-space:nowrap}

/* 4-5. shoulder bumper and trigger: one plain rounded bar (today's shoulder, redrawn): lit top, core shadow below,
   a soft bevel, its wall and a gentle contact shadow, in today's well made a little calmer. No crease, no rails, no
   specular. Corners are today's, set per instance: a bumper's outer end is round, a trigger has both top corners round. */
.tk-sh{--wall:3px;--sk:4px;font-size:15px;letter-spacing:.06em}
.tk-sh .cap{background:linear-gradient(var(--ga),var(--t0) 0%,var(--t1) 46%,var(--t2) 100%)}
.tk-sh .sock{box-shadow:inset calc(var(--dx) * 1px) calc(var(--dy) * 1.5px) 2px var(--fs),
    inset calc(var(--dx) * -1px) calc(var(--dy) * -1px) 0 var(--fl),calc(var(--dx) * 1px) calc(var(--dy) * 1px) 0 var(--lp)}
/* a pressed bar, pill or key darkens evenly (a radial shade made a bar look like a cushion) */
.tk-sh .cap::after,.tk-pill .cap::after,.tk-key .cap::after{background:rgba(0,0,0,.12)}

/* 6-8. d-pads (SVG, real rounded geometry; one light across all arms). A press, as a button's: the cross is one piece
   on a pivot, so all of it tilts toward the pressed side (.capg: that arm's end down onto its wall, the other end
   where it was; a degree and a half, which is the wall's height over the cross's length at every size), the pressed
   arm shades from the hub out (.po), and the well's rim lights outside it in an arc round that direction (.ra, one
   arc over both arms on a diagonal; the PlayStation's four keys are separate: the pressed one sinks alone, and its
   recess lights round its outer end) */
.tk-dpad{border-radius:50%;--sk:11px}
.tk-dpad .capg{transform-origin:0 0;transition:transform .05s ease-out}
.tk-dpad.on[data-dir*="u"] .capg{transform:translate(0,var(--dh)) scaleY(.974)}
.tk-dpad.on[data-dir*="d"] .capg{transform:translate(0,var(--dh)) scaleY(1.026)}
.tk-dpad.on[data-dir*="r"] .capg{transform:translate(0,var(--dh)) skewY(1.5deg)}
.tk-dpad.on[data-dir*="l"] .capg{transform:translate(0,var(--dh)) skewY(-1.5deg)}
.tk-dpad.on[data-dir*="u"][data-dir*="r"] .capg{transform:translate(0,var(--dh)) skewY(1.06deg) scaleY(.982)}
.tk-dpad.on[data-dir*="u"][data-dir*="l"] .capg{transform:translate(0,var(--dh)) skewY(-1.06deg) scaleY(.982)}
.tk-dpad.on[data-dir*="d"][data-dir*="r"] .capg{transform:translate(0,var(--dh)) skewY(1.06deg) scaleY(1.018)}
.tk-dpad.on[data-dir*="d"][data-dir*="l"] .capg{transform:translate(0,var(--dh)) skewY(-1.06deg) scaleY(1.018)}
.tk .po,.tk .ra{opacity:0;transition:opacity .06s}
.tk-dpad.on[data-dir*="u"] .pu,.tk-dpad.on[data-dir*="r"] .pr,.tk-dpad.on[data-dir*="d"] .pd,.tk-dpad.on[data-dir*="l"] .pl,
.tk-dpad.on[data-dir*="u"]:not([data-dir*="l"]):not([data-dir*="r"]) .wu,.tk-dpad.on[data-dir*="d"]:not([data-dir*="l"]):not([data-dir*="r"]) .wd,
.tk-dpad.on[data-dir*="l"]:not([data-dir*="u"]):not([data-dir*="d"]) .wl,.tk-dpad.on[data-dir*="r"]:not([data-dir*="u"]):not([data-dir*="d"]) .wr,
.tk-dpad.on[data-dir*="u"][data-dir*="r"] .wur,.tk-dpad.on[data-dir*="u"][data-dir*="l"] .wul,
.tk-dpad.on[data-dir*="d"][data-dir*="r"] .wdr,.tk-dpad.on[data-dir*="d"][data-dir*="l"] .wdl{opacity:1}
.tk-dpad .kt{transition:transform .05s}
.tk-dpad.on[data-dir*="u"] .aku .arw,.tk-dpad.on[data-dir*="r"] .akr .arw,.tk-dpad.on[data-dir*="d"] .akd .arw,.tk-dpad.on[data-dir*="l"] .akl .arw{fill:var(--pa);fill-opacity:1}
.tk-dpad.on[data-dir*="u"] .aku .arl,.tk-dpad.on[data-dir*="r"] .akr .arl,.tk-dpad.on[data-dir*="d"] .akd .arl,.tk-dpad.on[data-dir*="l"] .akl .arl{opacity:0}
.tk-dpad.on[data-dir*="u"] .ku .kt,.tk-dpad.on[data-dir*="r"] .kr .kt,.tk-dpad.on[data-dir*="d"] .kd .kt,.tk-dpad.on[data-dir*="l"] .kl .kt{transform:translate(0,var(--kw))}

/* 9. analog stick: collar in the shell, the opening, the stick's dome, the cap (data-cap: the app's tilt),
   an inner wrapper (.mv) that a click scales, the cap's dish */
.tk-stick{border-radius:50%;--sk:0px}
.tk-stick .sock{inset:0}
.tk-stick .hole{inset:var(--cw);border-radius:50%;background:radial-gradient(circle at 50% 62%,var(--h0),var(--h1) 80%);
  box-shadow:inset calc(var(--dx) * 2px) calc(var(--dy) * 4px) 6px var(--fs),inset calc(var(--dx) * -1px) calc(var(--dy) * -1px) 0 var(--fl),
    calc(var(--dx) * -.75px) calc(var(--dy) * -.75px) 0 var(--lt)}
.tk-stick .gate{inset:0;width:100%;height:100%}
.tk-stick .dome{inset:var(--di);border-radius:50%;
  background:radial-gradient(36% 22% at 36% 18%,var(--dsp),rgba(255,255,255,0)),radial-gradient(circle at 38% 28%,var(--d0),var(--d1) 52%,var(--d2) 100%);
  box-shadow:inset calc(var(--dx) * -2px) calc(var(--dy) * -3px) 4px -1px var(--rim),0 0 0 .6px var(--ed)}
.tk-stick .cw,.tk-nub .cw,.tk-cpad .cw{border-radius:50%}
.tk-stick .cw{inset:var(--ci)}
.tk-stick .mv,.tk-nub .mv,.tk-cpad .mv,.tk-arc .mv{transition:transform .06s}
.tk-stick.on .mv{transform:scale(.955)}
.tk-stick .cap{display:block;background:radial-gradient(circle at 42% 30%,var(--t0),var(--t1) 50%,var(--t2) 100%);
  box-shadow:inset calc(var(--dx) * 1px) calc(var(--dy) * 1px) 0 var(--hl),0 0 0 .6px var(--ed),
    0 var(--wall) 0 var(--w0),calc(var(--dx) * 5px) calc(var(--wall) + var(--dy) * 4px) 6px var(--cs)}
.tk-stick.on .cap{box-shadow:inset calc(var(--dx) * 1px) calc(var(--dy) * 1px) 0 var(--hl),0 0 0 .6px var(--ed),
    0 1.5px 0 var(--w0),calc(var(--dx) * 2.5px) calc(var(--dy) * 3px) 3.5px var(--cs)}
/* a knob (a short stick's ball seen from above): a dome lit at its top left and falling to its edge, no dish, its
   shadow on the floor of the well; matte (a soft light, not a spark) */
.tk-stick.kb .cap{background:radial-gradient(40% 28% at 38% 24%,var(--kh),rgba(255,255,255,0)),
    radial-gradient(circle at 40% 32%,var(--t0) 0%,var(--t1) 46%,var(--t2) 86%,var(--w0) 100%);
  box-shadow:inset calc(var(--dx) * -3px) calc(var(--dy) * -4px) 6px -2px var(--rim),0 0 0 .6px var(--ed),
    calc(var(--dx) * 6px) calc(var(--dy) * 8px) 8px var(--cs)}
.tk-stick.kb.on .cap{box-shadow:inset calc(var(--dx) * -3px) calc(var(--dy) * -4px) 6px -2px var(--rim),0 0 0 .6px var(--ed),
    calc(var(--dx) * 3px) calc(var(--dy) * 4px) 4px var(--cs)}
.tk-stick.kb .dish{display:none}
.tk-stick .kn{position:absolute;inset:0;width:100%;height:100%;overflow:visible}
.tk-stick .dish{inset:var(--dsi);border-radius:50%;display:flex;align-items:center;justify-content:center;
  background:radial-gradient(44% 30% at 56% 82%,var(--sp),rgba(255,255,255,0)),linear-gradient(var(--ga),var(--t2),var(--t1) 58%,var(--t0));
  box-shadow:inset calc(var(--dx) * 1.5px) calc(var(--dy) * 3px) 4px var(--dsh),calc(var(--dx) * .8px) calc(var(--dy) * .8px) 0 var(--hl)}
.tk-stick .ring,.tk-cpad .ring{inset:0}

/* 10. 3DS: nub (C-Stick) and circle pad */
.tk-nub{border-radius:50%;--sk:0px;--wall:2px}
.tk-nub .sock{inset:var(--ni)}
.tk-nub .cw{inset:calc(var(--ni) + var(--ng))}
.tk-nub.on .mv,.tk-cpad.on .mv{transform:scale(.96)}
.tk-nub .cap{background:radial-gradient(circle at 42% 30%,var(--t0),var(--t1) 55%,var(--t2))}
.tk-nub .cap::before{content:"";position:absolute;inset:30%;border-radius:50%;background:linear-gradient(var(--ga),var(--t2),var(--t0));
  box-shadow:inset calc(var(--dx) * 1px) calc(var(--dy) * 1.5px) 2px var(--dsh)}
.tk-nub .ring{inset:var(--ni)}
.tk-cpad{border-radius:50%;--sk:0px;--wall:2.5px}
.tk-cpad .sock{inset:0}
.tk-cpad .cw{inset:var(--pi2)}
.tk-cpad .cap{background:linear-gradient(var(--ga),var(--t0),var(--t1) 55%,var(--t2))}
.tk-cpad .nch{position:absolute;inset:0;width:100%;height:100%}
.tk-cpad .cap::before{content:"";position:absolute;inset:13%;border-radius:50%;
  background:linear-gradient(var(--ga),var(--t2) 0%,var(--t1) 55%,var(--t0) 100%);opacity:.75;
  box-shadow:inset calc(var(--dx) * 1px) calc(var(--dy) * 2px) 3px var(--dsh),calc(var(--dx) * .7px) calc(var(--dy) * .7px) 0 var(--hl)}

/* 11. arcade ball-top: faceted octagonal plate (SVG), dust washer, ball (data-cap; .mv scales on a press) */
.tk-arc{border-radius:26%;--sk:0px}
.tk-arc .plate{inset:0;width:100%;height:100%}
.tk-arc .wsh{border-radius:50%;background:radial-gradient(circle at 46% 36%,var(--x0),var(--x1) 60%,var(--x2));
  box-shadow:inset calc(var(--dx) * .8px) calc(var(--dy) * .8px) 0 var(--xh),0 1.5px 0 var(--x2),calc(var(--dx) * 2px) calc(var(--dy) * 3px) 4px var(--cs)}
.tk-arc .ball{border-radius:50%}
.tk-arc.on .mv{transform:scale(.97)}
.tk-arc .bl{inset:0;border-radius:50%;
  background:radial-gradient(34% 24% at 38% 24%,var(--sp),rgba(255,255,255,0)),radial-gradient(44% 20% at 58% 90%,var(--bn),rgba(255,255,255,0)),
    radial-gradient(circle at 40% 32%,var(--t0) 0%,var(--t1) 46%,var(--t2) 86%,var(--w0) 100%);
  box-shadow:inset calc(var(--dx) * -3px) calc(var(--dy) * -4px) 6px -2px var(--rim),0 0 0 .6px var(--ed),
    calc(var(--dx) * 6px) calc(var(--dy) * 8px) 8px var(--cs)}

/* 12. keycap: a skirt (top band lit, bottom band dark) and a flat top face; "sys" = the low console key */
.tk-key{--wall:3.5px;--sk:0px;font-size:13px;letter-spacing:.04em}
.tk-key .cap{background:linear-gradient(90deg,rgba(255,255,255,.07),rgba(255,255,255,0) 9%,rgba(0,0,0,0) 91%,rgba(0,0,0,.09)),
  linear-gradient(180deg,var(--t0) 0%,var(--t1) 18%,var(--t1) 66%,var(--t2) 100%)}
.tk-key .cap::before{content:"";position:absolute;left:4px;right:4px;top:2px;bottom:6px;border-radius:var(--kr2);
  background:linear-gradient(180deg,var(--k0),var(--k1));box-shadow:0 1px 1px var(--k2),0 0 0 .5px var(--k2),inset 0 1px 0 var(--hl)}
.tk-key .lb{margin-top:-4px}
.tk-key.sys{--wall:2px}
.tk-key.sys .cap::before{left:2px;right:2px;top:1.5px;bottom:3.5px}
.tk-key.sys .lb{margin-top:-2px}
.tk-key .ring{inset:-1px}

/* 13. wells / tray, 14. plate / panel / recess (SNES dish and grooves), 15. trackpad */
.tk-well>.sock{inset:0}
.tk-tray{--sk:0px}
.tk-tray>.sock{inset:0;box-shadow:inset calc(var(--dx) * 2px) calc(var(--dy) * 4px) 6px var(--fs),
    inset calc(var(--dx) * -1px) calc(var(--dy) * -1px) 0 var(--fl),
    calc(var(--dx) * 1px) calc(var(--dy) * 1px) 0 var(--lp),calc(var(--dx) * -.75px) calc(var(--dy) * -.75px) 0 var(--lt)}
.tk-panel.in{background:linear-gradient(var(--ga),var(--p1),var(--p0) 80%);
  box-shadow:inset calc(var(--dx) * 2px) calc(var(--dy) * 3px) 5px var(--fs),inset calc(var(--dx) * -1px) calc(var(--dy) * -1px) 0 var(--fl),
    calc(var(--dx) * 1px) calc(var(--dy) * 1px) 0 var(--lp),calc(var(--dx) * -.75px) calc(var(--dy) * -.75px) 0 var(--lt)}
.tk-panel.up{background:linear-gradient(var(--ga),var(--p0),var(--p1));
  box-shadow:inset calc(var(--dx) * 1px) calc(var(--dy) * 1px) 0 var(--hl),0 0 0 .6px var(--ed),0 2px 0 var(--w0),calc(var(--dx) * 2px) calc(var(--dy) * 4px) 6px var(--cs)}
.tk-panel.flat{background:var(--p0);box-shadow:inset 0 1px 0 var(--hl),inset 0 0 0 .6px var(--ed)}
.tk-tp{border-radius:14px;--sk:0px}
.tk-tp>.sock{inset:0;background:radial-gradient(70% 60% at 40% 30%,var(--tps),rgba(255,255,255,0)),linear-gradient(var(--ga),var(--f1),var(--f0) 70%)}
.tk-tp .cpt{top:50%;transform:translate(-50%,-50%);font-size:12px;opacity:.8}
.tk-tp>.ring{inset:0}
.tk-tp .tpg{position:absolute;opacity:.85}
.tk-tp.on>.sock{background:linear-gradient(var(--ga),var(--f1),var(--f1))}

/* kidney (GameCube X / Y): SVG, a round tube */
.tk-kid .capg{transition:transform .05s}
.tk-kid.on .capg{transform:translate(0,var(--kw))}
.tk-kid.on .po,.tk-kid.on .ra,.tk-arc.on .ra{opacity:1}

/* ================= over the game (class "og" on the stage; --see from the player's setting) =================
   sockets become thin crisp outlines, caps glass of their own colour (L <= .50) with a light ring of their hue,
   no drop shadows, the wall at half; dishes, gates, plates and grooves are hidden; labels white with a dark halo.
   The alphas come from --see (cap = --see, wall = half, pressed = --see + .2); outlines and labels never fade. */
.og .tk .sock{background:none !important;box-shadow:inset 0 0 0 1.25px rgba(255,255,255,.58),0 0 0 1.25px rgba(0,0,0,.38) !important}
/* one edge per control: a cap's own ring is its edge, so its socket outline goes (two concentric lines read as
   rails); the d-pad well (a circle round a cross) and a stick's collar (its range) stay, fainter */
.og .tk-btn>.sock,.og .tk-pill>.sock,.og .tk-sh>.sock,.og .tk-dpad.ps .rec,.og .tk-dpad.ps .rec2,.og .tk-kid .rec,.og .tk-kid .rec2{display:none}
.og .tk-dpad>.sock{box-shadow:inset 0 0 0 1.25px rgba(255,255,255,.50),0 0 0 1.25px rgba(0,0,0,.38) !important}
.og .tk .ogl{display:inline}
.og .shl{display:none}
.og .tk .cap{background:rgba(var(--ogc),var(--see,.62)) !important;
  box-shadow:inset 0 0 0 var(--ogrw,1.5px) var(--ogr),0 0 0 1px rgba(0,0,0,.38),
    calc(var(--ux) * var(--wall) * .5) calc(var(--uy) * var(--wall) * .5) 0 rgba(var(--ogw),calc(var(--see,.62) * .5)) !important}
.og .tk.on .cap{background:rgba(var(--ogc),calc(var(--see,.62) + .2)) !important;
  box-shadow:inset 0 0 0 var(--ogrw,1.5px) var(--ogr),0 0 0 1px rgba(0,0,0,.38) !important}
/* a key (keypads, a keyboard's rows, the console's own keys: the groups that lie on the middle of the picture): the
   lightest glass, so the picture shows through it; its edge and its legend stay */
.og .tk-key .cap{background:rgba(var(--ogc),calc(var(--see,.62) * .42)) !important}
.og .tk-key.on .cap{background:rgba(var(--ogc),calc(var(--see,.62) * .42 + .3)) !important}
.og .tk .cap::after,.og .tk-key .cap::before,.og .tk-nub .cap::before,.og .tk-btn.ccv .cap::before,.og .tk-cpad .cap::before{display:none}
.og .tk .lb{color:var(--ogi,#FFFFFF) !important}
/* a real dark outline round every HTML label, as the svg ones have (four 1 px shadows: -webkit-text-stroke paints over
   the letter on old WebViews), then the soft halo: on a key's light glass over a bright frame the halo alone left
   white digits at 1.5:1 (review round 3) */
.og .tk .lb,.og .tk .cpt,.og .prn{text-shadow:-1px 0 0 rgba(0,0,0,.62),1px 0 0 rgba(0,0,0,.62),0 -1px 0 rgba(0,0,0,.62),0 1px 0 rgba(0,0,0,.62),
  0 0 3px rgba(0,0,0,.8),0 1px 2px rgba(0,0,0,.7) !important}
.og .tk .cpt,.og .prn{color:#FFFFFF !important}
.og .tk text.lb{fill:var(--ogi,#FFFFFF);stroke:rgba(0,0,0,.62);stroke-width:2.5px;paint-order:stroke;stroke-linejoin:round;text-shadow:none !important}
.og .tk .sym .ink{fill:var(--ogi,#FFFFFF);stroke:rgba(0,0,0,.55);stroke-width:6px;paint-order:stroke}
.og .tk .sym .col{stroke-width:13px}
.og .tk .gh{display:inline}
.og .tk .ring{--gl:rgba(255,255,255,.70);--gl2:rgba(255,255,255,.26);--gb:10px;--gs:2px;--gb2:22px;--gs2:7px}
.og .tk-stick .hole,.og .tk-stick .dome,.og .tk-arc .wsh,.og .tk-nub .sock,.og .tk-stick .kn{display:none}
.og .tk-stick .dish{background:none;box-shadow:none}
.og .tk-stick .cap,.og .tk-stick.on .cap{box-shadow:inset 0 0 0 1.5px var(--ogr),0 0 0 1px rgba(0,0,0,.32) !important}
.og .tk-arc .bl{background:rgba(var(--ogc),var(--see,.62));box-shadow:inset 0 0 0 1.5px var(--ogr),0 0 0 1px rgba(0,0,0,.32)}
.og .tk-arc.on .bl{background:rgba(var(--ogc),calc(var(--see,.62) + .2))}
.og .tk .pkd,.og .tk .cs,.og .tk .spec,.og .tk .floor,.og .tk .lip,.og .tk .ish,.og .tk .arl,.og .tk .dim,.og .tk .facet,.og .tk .ptop,.og .tk .pedge,.og .tk .hole,.og .tk .tube,.og .tk .shd{display:none}
.og .tk .wall{fill-opacity:calc(var(--see,.62) * .5)}
.og .tk .top{fill:rgb(var(--ogc));fill-opacity:var(--see,.62)}
.og .tk-dpad .po{fill:rgb(var(--ogc));fill-opacity:.34}
.og .tk.on .top{fill-opacity:calc(var(--see,.62) + .2)}
.og .tk .bev{stroke:var(--ogr);stroke-width:1.5px}
.og .tk .rec{fill:none;stroke:rgba(255,255,255,.58);stroke-width:1.25px}
.og .tk .rec2{fill:none;stroke:rgba(0,0,0,.30);stroke-width:3.4px}
.og .tk .arw{fill:#FFFFFF;fill-opacity:.92}
.og .tk .ra path{stroke:#FFFFFF}
.og .tk-dpad{--pa:#FFFFFF !important;--wc:#FFFFFF !important;--wc2:#FFFFFF !important}
.og .tk-kid,.og .tk-arc{--gk:#FFFFFF !important}
.og .tk-panel,.og .tk-well,.og .tk-tray,.og .deco{display:none}
.og .tk-panel.ogo{display:block;background:none !important;box-shadow:inset 0 0 0 1.25px rgba(255,255,255,.38),0 0 0 1px rgba(0,0,0,.28) !important}
.og .tk-tp>.sock{background:none !important;box-shadow:inset 0 0 0 1.5px rgba(255,255,255,.35),0 0 0 1px rgba(0,0,0,.30) !important}
.og .tk-tp .tpg path{fill:#FFFFFF;stroke:rgba(0,0,0,.5)}
"""
KIT_CSS = KIT_CSS.replace('FONT', FONT)
# `inset` needs Chrome 87; written out as the four sides it works in every WebView the app supports (Android 7 on).
KIT_CSS = re.sub(r'([{;]\s*)inset:([^;}]+)', lambda m: '%stop:%s;right:%s;bottom:%s;left:%s' % ((m.group(1),) + (m.group(2).strip(),) * 4), KIT_CSS)

# ============================================================ the parts
class Kit:
    def __init__(self, shell, prefix='k'):
        self.shell, self.prefix, self.uid = shell, prefix, 0

    def nid(self):
        self.uid += 1; return '%s%d' % (self.prefix, self.uid)

    @staticmethod
    def rot_vars(angle):
        """A rotated part keeps the one light: the light, wall and gradient directions turned back into its frame."""
        if not angle: return {}
        a = math.radians(angle)
        ca, sa = math.cos(a), math.sin(a)
        rv = lambda x, y: (x * ca + y * sa, -x * sa + y * ca)      # screen -> element frame
        ux, uy = rv(0, 1); dx, dy = rv(DX, DY)
        return {'ux': '%.3f' % ux, 'uy': '%.3f' % uy, 'dx': '%.3f' % dx, 'dy': '%.3f' % dy, 'ga': '%.1fdeg' % (GA - angle)}

    @staticmethod
    def root(cls, x, y, w, h, vars_, inner, on=False, extra='', attrs='', angle=0, tag='button', aria=None):
        """The part's root: exactly the control's box (centre x, y). A control's root is a <button> (gen_pads Board.add
        gives it data-c); a part that is only drawn (a well, a plate) a <div>, hidden from screen readers. Its place is
        written "left: Npx; top: Npx; width: Npx; height: Npx" first, as the generators move it by hand (--tl / --tr,
        gen_pads sided_parts) and read it back (drawn_boxes)."""
        rot = 'transform: rotate(%sdeg); ' % f1(angle) if angle else ''
        a = (' type="button" aria-label="%s"' % aria) if tag == 'button' else ' aria-hidden="true"'
        return '<%s class="tk %s%s"%s%s style="left: %spx; top: %spx; width: %spx; height: %spx; %s%s%s">%s</%s>' % (
            tag, cls, ' on' if on else '', a, attrs, f1(x - w / 2), f1(y - h / 2), f1(w), f1(h), rot, vstyle(vars_), extra, inner, tag)

    @staticmethod
    def sk(default, skmax):
        return default if skmax is None else max(1.0, min(default, skmax))

    # ---- 1, 2: round button ----
    def btn(self, x, y, d, color, content='', shape='convex', on=False, sh=None, sock=True, h=None, sheen=0.0, sk=None,
            pol=None, ink=None, aria=None, radius=None, sock_r=None, ogl=None, angle=0):
        """content: the label's HTML (the generator sets it: a letter or word in a span.lb, a drawn symbol). pol: the
        cluster's ink polarity; ink: a fixed one (a console's own coloured print). sk: the socket round it (none:
        sock=False). radius: a square button's corners; sock_r: a square socket's. ogl: a letter shown on the cap only
        over the game (the SNES prints its letters on the shell, and over the game the shell is gone)."""
        sh = sh or self.shell
        hh = h or d
        v = cap_vars(color, sh, sheen, pol); v.update(sock_vars(sh, depth=1 - .40 * light_on_light(color, sh)))   # (a shallower socket: cap_vars)
        if ink: v['ink'], v['ts'] = ink, ink_ts(ink, color)
        v.update(self.rot_vars(angle))
        small = d <= 48
        cls = 'tk-btn' + (' ccv' if shape == 'concave' else '') + (' sm' if small else '') + (' sq' if radius else '')
        if radius: v['q0'], v['q2'] = tone(color, .18), tone(color, -.12)
        v['wall'] = '2px' if small else '%spx' % f1(max(3, min(4, d * .045)))
        v['sk'] = '%spx' % f1((4 if small else max(5, min(7, d * .085))) if sk is None else sk)
        if not content and ogl:
            content = '<span class="lb ogl" style="font-size: %dpx; letter-spacing: .02em">%s</span>' % (max(18, int(d * .38)), ogl)
        sock_html = ('<i class="sock"%s></i>' % (' style="border-radius: %s"' % sock_r if sock_r else '')) if sock else ''
        inner = '<i class="ring"%s></i>' % (' style="border-radius: %s"' % sock_r if sock_r else '') + sock_html + '<b class="mv"><b class="cap">%s</b></b>' % content
        return self.root(cls, x, y, d, hh, v, inner, on, extra=('border-radius: %s; ' % radius) if radius else '', aria=aria, angle=angle)

    # ---- 3: pill ----
    def pill(self, x, y, w, h, color, angle=0, on=False, sh=None, sk=5, inside='', after='', turn=True, ink=None, aria=None, shape=None):
        """inside: a label on the pill (a span.lb); after: what is printed with it and does not move (its caption,
        span.cpt). turn=False: a wrapper turns it (the light is still turned back into its frame)."""
        sh = sh or self.shell
        v = cap_vars(color, sh); v.update(sock_vars(sh, depth=1 - .40 * light_on_light(color, sh))); v.update(self.rot_vars(angle))
        if ink: v['ink'], v['ts'] = ink, ink_ts(ink, color)
        v['sk'] = '%spx' % f1(sk)
        inner = '<i class="ring"></i><i class="sock"></i><b class="mv"><b class="cap">%s</b></b>%s' % (inside, after)
        # shape: the first DualShock's SELECT (a flat rectangle) and START (pointing right); the box is the pill's
        rad = {'rect': '5px', 'arrow': '5px 58% 58% 5px / 5px 50% 50% 5px'}.get(shape)
        return self.root('tk-pill', x, y, w, h, v, inner, on, angle=angle if turn else 0, aria=aria, extra='border-radius: %s; ' % rad if rad else '')

    # ---- 4, 5: shoulder bumper and trigger (one plain bar) ----
    def shoulder(self, x, y, w, h, color, content, side='L', trigger=False, on=False, sh=None, sk=4, pol=None, ink=None, aria=None):
        sh = sh or self.shell
        v = cap_vars(color, sh, 0, pol); v.update(sock_vars(sh, depth=.60))      # today's well, a little calmer
        if ink: v['ink'], v['ts'] = ink, ink_ts(ink, color)
        v['sk'] = '%spx' % f1(sk)
        L = side.upper()[0] == 'L'
        # today's corners (gen_pads.py Board.shoulder): a bumper's outer end is the round one; a trigger has both top
        # corners round. CSS scales radii that do not fit the height, exactly as today.
        if trigger: rad = '22px 22px 12px 12px'
        else: rad = '18px 10px 10px 18px' if L else '10px 18px 18px 10px'
        inner = '<i class="ring"></i><i class="sock"></i><b class="mv"><b class="cap">%s</b></b>' % content
        return self.root('tk-sh ' + ('L' if L else 'R') + (' tg' if trigger else ''), x, y, w, h, v, inner, on, extra='border-radius: %s; ' % rad, aria=aria)

    # ---- 6, 7, 8: d-pads ----
    def dpad(self, x, y, s, color, style='cross', on=None, sh=None, well=True, sk=11, aria='D-pad', attrs=''):
        sh = sh or self.shell
        v = cap_vars(color, sh); v.update(sock_vars(sh))
        v['sk'] = '%spx' % f1(sk)          # today's well: s + 22 sideways, s + 14 upright (gen_tall)
        u = self.nid()
        L, pad = s / 2, 34
        wall = max(2.5, s * .026)
        hl, ed = v['hl'], v['ed']
        defs = ('<linearGradient id="%st" gradientUnits="userSpaceOnUse" x1="%s" y1="%s" x2="%s" y2="%s">%s%s%s</linearGradient>'
                % (u, f1(-L * .21), f1(-L), f1(L * .21), f1(L), stop(0, v['t0']), stop(.48, v['t1']), stop(1, v['t2'])))
        defs += ('<linearGradient id="%sb" gradientUnits="userSpaceOnUse" x1="0" y1="%s" x2="0" y2="%s">%s%s%s</linearGradient>'
                 % (u, f1(-L), f1(L), stop(0, hl), stop(.5, rgba(hex_of(hl), re_alpha(hl) * .15)), stop(1, ed)))
        # the press colour on this shell (glowc / bloom: the button ring's), and the pressed arm's pressed colours
        gp, gp2 = glowc(color, sh), bloom(color, sh)
        La, Ca, ha = lch(color)
        light_arm = La > .58
        # the arrows, moulded in: at least 3:1 against the arm (today's size: s * .06 a side)
        def arrow_c(pol, base):
            for k in (.72, .80, .88, .95):
                c = tone(color, k if pol == 'L' else -k)
                if contrast(mix(base, c, .92), base) >= 3: return c
            return c
        pol = 'D' if light_arm else 'L'
        arw_c = arrow_c(pol, color)
        arw, arl = (rgba(arw_c, .92), rgba(tone(color, -.85), .70)) if pol == 'L' else (rgba(arw_c, .92), rgba(tone(color, .85), .60))
        v['pa'] = arw_c
        dark_k = .12 if light_arm else .10          # a pressed arm shades as a pressed cap does (.cap::after)
        cs = v['cs']
        dimc = (tone(color, -.34), tone(color, .14))
        defs += ('<linearGradient id="%sd" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="%s"/><stop offset="1" stop-color="%s"/></linearGradient>' % (u, dimc[0], dimc[1]))
        body = ''
        # The press, as a button's (review round 2: the arm only changed tint and a blurred spot floated in the well,
        # on a diagonal detached from both arms; round 3: the arm sank as a block of its own and left a seam at the
        # hub): the cross tilts as one piece toward the pressed side (CSS, .capg) and the pressed arm shades from the
        # hub out; and the well's rim lights outside it, where the thumb is not, in an arc round the pressed
        # direction, 70 degrees, one arc over both arms on a diagonal, in the button ring's colours and strength
        # (glow_vars: on a light shell the neutral ring's dark glow, so the D-pad is no quieter than a cap). The
        # PlayStation's keys sit in a cross-shaped recess, no round well: its outline lights round the pressed key's
        # outer end, following the recess's round corners (round 3: along all three edges with square corners it read
        # as a rectangle drawn behind the key). Soft by layered strokes, clipped to outside the well (no filter). The
        # light ends inside the least room the two hands keep (HANDS_GAP less the well), fading out over its last
        # third: it reached the right stick's collar on the Switch and the Xbox. Over the game: white, as every glow.
        v['wc'], v['wc2'] = gp, gp2
        gv = glow_vars(gp, sh, gp2)
        g1, g2 = re_alpha(gv['gl']), re_alpha(gv['gl2'])
        # a button ring's profile outward from the rim (glow_profile: the same two box-shadow layers), built from
        # nested strokes: each band's opacity chosen so the stack composites to the profile (smooth, no steps)
        def bands(alpha, blur, spread, reach, var, n=10):
            # the bands end where the profile has fallen by equal steps (not at equal distances): every step between
            # two bands is the same small one, so a wide dark glow on a light shell shows no rings
            p = lambda d: min(.985, glow_profile(alpha, blur, spread, d) * clamp((reach - d) / (reach * .34)))
            p0 = p(0)
            def where(level):
                lo, hi = 0., reach
                for _ in range(24):
                    mid = (lo + hi) / 2
                    lo, hi = (mid, hi) if p(mid) > level else (lo, mid)
                return hi
            hs = [where(p0 * (1 - (i + 1) / n)) for i in range(n - 1)] + [reach]
            t = [p0 * (1 - (i + .5) / n) for i in range(n)] + [0]
            out = []
            for i in range(n - 1, -1, -1):
                a_ = 1 - (1 - t[i]) / (1 - t[i + 1])
                if a_ > .004 and hs[i] > .2: out.append((f1(2 * hs[i]), a_, var))
            return out
        b1 = float(gv.get('gb', '%spx' % GLOW[0][0])[:-2]), float(gv.get('gs', '%spx' % GLOW[0][1])[:-2])
        b2 = float(gv.get('gb2', '%spx' % GLOW[1][0])[:-2]), float(gv.get('gs2', '%spx' % GLOW[1][1])[:-2])
        reach = min(pad - sk, HANDS_GAP - sk)
        LAYERS = bands(g2, b2[0], b2[1], reach, 'wc2', 7) + bands(g1, b1[0], b1[1], min(reach, b1[0] + b1[1] + 4), 'wc', 14)
        DIAG = (('u', -90), ('ur', -45), ('r', 0), ('dr', 45), ('d', 90), ('dl', 135), ('l', 180), ('ul', -135))
        Rw = L + sk                                   # the well's edge (its socket: sk round the box)
        if style == 'ps':
            ar, Lr = s * .19, L * 1.05                # the recess (below)
            U = [(ar, -ar), (ar, -Lr), (-ar, -Lr), (-ar, -ar)]
            def rot(pts, ph):
                c_, s_ = math.cos(math.radians(ph)), math.sin(math.radians(ph))
                return [(px * c_ - py * s_, px * s_ + py * c_) for px, py in pts]
            PH = {'u': 0, 'r': 90, 'd': 180, 'l': 270}
            PAIR = {'ur': ('r', 'u'), 'dr': ('d', 'r'), 'dl': ('l', 'd'), 'ul': ('u', 'l')}
            rc, y1 = s * .065, -Lr * .56            # the recess's outer corners; how far down the key's sides it lights
            def end(ph):
                p = rot([(ar, y1), (ar, -Lr + rc), (ar - rc, -Lr), (-ar + rc, -Lr), (-ar, -Lr + rc), (-ar, y1)], ph)
                q = lambda i: '%s %s' % (f1(p[i][0]), f1(p[i][1]))
                return 'M%sL%sA%s %s 0 0 0 %sL%sA%s %s 0 0 0 %sL%s' % (q(0), q(1), f1(rc), f1(rc), q(2), q(3), f1(rc), f1(rc), q(4), q(5))
            def edge(k):
                return end(PH[k]) if k in PH else end(PH[PAIR[k][0]]) + end(PH[PAIR[k][1]])
            hole = rpath(cross_pts(ar, Lr), [s * .065 if not (abs(px) == ar and abs(py) == ar) else s * .05 for (px, py) in cross_pts(ar, Lr)])
            paths = {k: edge(k) for k, _ in DIAG}
        elif style == 'square':
            rc = 24.0
            def sdf(px, py):
                qx, qy = abs(px) - (Rw - rc), abs(py) - (Rw - rc)
                return math.hypot(max(qx, 0), max(qy, 0)) + min(max(qx, qy), 0) - rc
            def on_edge(th):
                cx_, cy_ = math.cos(math.radians(th)), math.sin(math.radians(th)); lo, hi = 0., Rw * 1.5
                for _ in range(30):
                    mid = (lo + hi) / 2
                    lo, hi = (mid, hi) if sdf(cx_ * mid, cy_ * mid) < 0 else (lo, mid)
                return cx_ * lo, cy_ * lo
            def along(a0, span):
                n = max(2, int(span / 4))
                pts = [on_edge(a0 - span / 2 + span * i / n) for i in range(n + 1)]
                return 'M' + 'L'.join('%s %s' % (f1(px), f1(py)) for px, py in pts)
            hole = rpath([(-Rw, -Rw), (Rw, -Rw), (Rw, Rw), (-Rw, Rw)], rc)
            paths = {k: along(a0, 160 if len(k) == 2 else 70) for k, a0 in DIAG}
        else:
            hole = circ(Rw)
            paths = {k: arc(Rw, a0 - (80 if len(k) == 2 else 35), a0 + (80 if len(k) == 2 else 35)) for k, a0 in DIAG}
        big = L * 4
        defs += ('<clipPath id="%so"><path clip-rule="evenodd" d="M%s %sH%sV%sH%sZ%s"/></clipPath>'
                 % (u, f1(-big), f1(-big), f1(big), f1(big), f1(-big), hole))
        wedges = '<g clip-path="url(#%so)">' % u
        for k, _ in DIAG:
            wedges += '<g class="ra w%s" fill="none" stroke-linecap="round" stroke-linejoin="round">' % k + ''.join(
                '<path d="%s" style="stroke:var(--%s)" stroke-width="%s" stroke-opacity="%.3f"/>' % (paths[k], var, w, op) for w, op, var in LAYERS) + '</g>'
        wedges += '</g>'

        def engraved(path, k):
            return '<g class="ak%s"><path class="arl" d="%s" fill="%s" transform="translate(0 .9)"/><path class="arw" d="%s" fill="%s"/></g>' % (k, path, arl, path, arw)

        def arm_path(k, a, Lc, rr):
            # the arm from where it meets the hub to its rounded end
            if k == 'u': pts = [(-a, -Lc), (a, -Lc), (a, -a), (-a, -a)]
            elif k == 'd': pts = [(a, Lc), (-a, Lc), (-a, a), (a, a)]
            elif k == 'r': pts = [(Lc, -a), (Lc, a), (a, a), (a, -a)]
            else: pts = [(-Lc, a), (-Lc, -a), (-a, -a), (-a, a)]
            return rpath(pts, [rr, rr, 0, 0])

        TIP = {'u': (0, -1), 'r': (1, 0), 'd': (0, 1), 'l': (-1, 0)}
        # the pressed arm's shade, deeper toward its tip (it tilts away from the light). On a one-piece cross it starts
        # from nothing at the hub's edge, so no seam shows where the arm meets the hub; a PlayStation key is a piece of
        # its own and shades all over
        q0, qa = {'ps': (.2, dark_k * .5), 'disc': (.27, 0)}.get(style, (.336, 0))
        for k, (ex, ey) in TIP.items():
            defs += ('<linearGradient id="%sq%s" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="%s" y2="%s"><stop offset="%s" stop-color="#000" stop-opacity="%.2f"/>'
                     '<stop offset="1" stop-color="#000" stop-opacity="%.2f"/></linearGradient>' % (u, k, f1(ex * L), f1(ey * L), f1(q0), qa, dark_k * 2.4))
        v['dh'] = '%spx' % f1(wall / 2)      # the tilt's middle: the hub sinks half the wall (.capg, CSS)

        def shade(k, A):
            return '<path class="po p%s" d="%s" fill="url(#%sq%s)"/>' % (k, A, u, k)

        if style in ('cross', 'square'):
            a = s * .168; Lc = L * .965
            rad = [s * .022 if (abs(px) == a and abs(py) == a) else s * .05 for (px, py) in cross_pts(a, Lc)]
            P = rpath(cross_pts(a, Lc), rad)
            body += '<g class="cs"><path d="%s" fill="%s" stroke="%s" stroke-width="4" stroke-opacity=".30" transform="translate(%s %s)"/></g>' % (P, cs, cs, f1(DX * (wall + 2)), f1(wall + DY * 2))
            body += '<path class="wall" d="%s" fill="%s" transform="translate(0 %s)"/>' % (P, v['w0'], f1(wall))
            body += '<g class="capg"><path class="top" d="%s" fill="url(#%st)"/>' % (P, u)
            body += '<circle class="dim" r="%s" fill="url(#%sd)" opacity=".85"/><circle class="dim" r="%s" fill="none" stroke="%s" stroke-width=".8" stroke-opacity=".25" transform="translate(0 .7)"/>' % (f1(a * .62), u, f1(a * .62), v['hl'])
            for k, a0, (ex, ey) in DIRS:
                body += shade(k, arm_path(k, a, Lc, s * .05))
            for k, a0, (ex, ey) in DIRS:
                body += engraved(tri(ex * Lc * .68, ey * Lc * .68, a0 + 90, s * .066), k)
            body += '<path class="bev" d="%s" fill="none" stroke="url(#%sb)" stroke-width="1.1"/>' % (P, u)
            body += '</g>'
        elif style == 'disc':
            Rd = L * .985
            darkd = hls(color)[1] < .30
            dt = (tone(color, .24), tone(color, .03), tone(color, -.30)) if darkd else (tone(color, .12), tone(color, -.02), tone(color, -.30))
            defs += ('<radialGradient id="%(u)sv" gradientUnits="userSpaceOnUse" cx="%(cx)s" cy="%(cy)s" r="%(r)s"><stop offset="0" stop-color="%(t0)s"/><stop offset=".55" stop-color="%(t1)s"/><stop offset="1" stop-color="%(t2)s"/></radialGradient>'
                     % dict(u=u, cx=f1(-Rd * .30), cy=f1(-Rd * .42), r=f1(Rd * 1.55), t0=dt[0], t1=dt[1], t2=dt[2]))
            D = circ(Rd)
            body += '<g class="cs"><path d="%s" fill="%s" stroke="%s" stroke-width="4" stroke-opacity=".30" transform="translate(%s %s)"/></g>' % (D, cs, cs, f1(DX * (wall + 2)), f1(wall + DY * 2))
            if hls(sh)[1] < .30:      # on a near-black shell a lit lip under the disc's wall separates it
                body += '<path class="lip" d="%s" fill="%s" transform="translate(%s %s)"/>' % (D, rgba(lip_for(sh, 1.6), .9), f1(DX), f1(wall + 1))
            body += '<path class="wall" d="%s" fill="%s" transform="translate(0 %s)"/>' % (D, v['w0'], f1(wall))
            body += '<g class="capg"><path class="top" d="%s" fill="url(#%sv)"/>' % (D, u)
            a = s * .135; Lc = Rd * .80
            rad = [s * .016 if (abs(px) == a and abs(py) == a) else s * .04 for (px, py) in cross_pts(a, Lc)]
            P = rpath(cross_pts(a, Lc), rad)
            # the raised cross stands clear of the disc: its own shadow on the disc, a deeper wall, a lighter top
            defs += ('<linearGradient id="%sx" gradientUnits="userSpaceOnUse" x1="%s" y1="%s" x2="%s" y2="%s">%s%s%s</linearGradient>'
                     % (u, f1(-Lc * .21), f1(-Lc), f1(Lc * .21), f1(Lc), stop(0, tone(color, .30 if darkd else .20)), stop(.5, tone(color, .08 if darkd else .04)), stop(1, tone(color, -.16))))
            body += '<path class="shd" d="%s" fill="none" stroke="%s" stroke-width="3" transform="translate(%s %s)"/>' % (P, rgba(tone(color, -.85), .45), f1(DX * 2), f1(2.6))
            body += '<path class="wall" d="%s" fill="%s" transform="translate(0 2.4)"/>' % (P, tone(color, -.58))
            body += '<path class="top" d="%s" fill="url(#%sx)"/>' % (P, u)
            body += '<path class="bev" d="%s" fill="none" stroke="url(#%sb)" stroke-width="1"/>' % (P, u)
            body += '<circle class="dim" r="%s" fill="url(#%sd)"/>' % (f1(a * .55), u)
            for k, a0, (ex, ey) in DIRS:
                body += shade(k, arm_path(k, a, Lc, s * .04))
            for k, a0, (ex, ey) in DIRS:
                body += engraved(tri(ex * Lc * .68, ey * Lc * .68, a0 + 90, s * .056), k)
            body += '<path class="bev" d="%s" fill="none" stroke="url(#%sb)" stroke-width="%s"/></g>' % (D, u, '1.4' if darkd else '1.1')
        elif style == 'ps':
            # cross-shaped recess in the shell, four separate keys pointing at the hub
            S = sock_vars(sh)
            ar = s * .19; Lr = L * 1.05          # the recess overflows the box a little, as today's round well does
            Rp = rpath(cross_pts(ar, Lr), [s * .065 if not (abs(px) == ar and abs(py) == ar) else s * .05 for (px, py) in cross_pts(ar, Lr)])
            defs += ('<linearGradient id="%sf" x1="0" y1="0" x2="0" y2="1" gradientUnits="objectBoundingBox"><stop offset="0" stop-color="%s"/><stop offset=".7" stop-color="%s"/></linearGradient>'
                     '<clipPath id="%sc"><path d="%s"/></clipPath>' % (u, S['f1'], S['f0'], u, Rp))
            body += '<path class="lip" d="%s" fill="%s" transform="translate(%s %s)"/>' % (Rp, S['lp'], f1(DX), f1(DY))
            body += '<path class="lip" d="%s" fill="%s" transform="translate(%s %s)"/>' % (Rp, S['lt'], f1(-DX * .75), f1(-DY * .75))
            body += '<path class="floor" d="%s" fill="url(#%sf)"/>' % (Rp, u)
            body += ('<g class="ish" clip-path="url(#%sc)"><path d="%s" fill="none" stroke="%s" stroke-width="7" transform="translate(%s %s)"/>'
                     '<path d="%s" fill="none" stroke="%s" stroke-width="2" transform="translate(%s %s)"/></g>'
                     % (u, Rp, S['fs'], f1(DX * 2), f1(DY * 3), Rp, S['fl'], f1(-DX), f1(-DY)))
            body += '<path class="rec2" d="%s" fill="none" stroke="none"/><path class="rec" d="%s" fill="none" stroke="none"/>' % (Rp, Rp)
            a = s * .162; Lk = L * .985; tip = s * .08; shd = tip + a * 1.0
            v['kw'] = '%spx' % f1(wall - .6)
            for k, a0, (ex, ey) in DIRS:
                pts = [(-a, -Lk), (a, -Lk), (a, -shd), (0, -tip), (-a, -shd)]
                ca, sa = math.cos(math.radians(a0 + 90)), math.sin(math.radians(a0 + 90))
                pts = [(px * ca - py * sa, px * sa + py * ca) for px, py in pts]
                K = rpath(pts, [s * .045, s * .045, s * .02, s * .015, s * .02])
                body += '<g class="key k%s"><path class="cs" d="%s" fill="%s" transform="translate(%s %s)"/><path class="wall" d="%s" fill="%s" transform="translate(0 %s)"/><g class="kt">' % (
                    k, K, rgba('#000000', .26), f1(DX * (wall + 1.5)), f1(wall + DY * 1.5), K, v['w0'], f1(wall))
                body += '<path class="top" d="%s" fill="url(#%st)"/>' % (K, u)
                body += '<path class="po p%s" d="%s" fill="url(#%sq%s)"/>' % (k, K, u, k)
                body += engraved(tri(ex * Lk * .64, ey * Lk * .64, a0 + 90, s * .064), k)
                body += '<path class="bev" d="%s" fill="none" stroke="url(#%sb)" stroke-width="1.1"/></g></g>' % (K, u)
            well = False
        vb = L + pad
        svg = '<svg viewBox="%s %s %s %s" style="left:%spx;top:%spx;width:%spx;height:%spx"><defs>%s</defs>%s%s</svg>' % (
            f1(-vb), f1(-vb), f1(2 * vb), f1(2 * vb), f1(-pad), f1(-pad), f1(2 * vb), f1(2 * vb), defs, wedges, body)
        inner = ('<i class="sock"></i>' if well else '') + svg
        attrs += ' data-dir="%s"' % on if on else ''
        return self.root('tk-dpad ' + style, x, y, s, s, v, inner, bool(on), attrs=attrs, aria=aria,
                         extra='border-radius: 24px; ' if style == 'square' else '')

    # ---- 9: analog stick ----
    def stick(self, x, y, B, cap, knurl=False, gate=None, label=None, on=False, tilt=(0, 0), sh=None, capr=.48, n='', aria='Stick', lfs=None, knob=False):
        sh = sh or self.shell
        v = cap_vars(cap, sh); v.update(sock_vars(sh))
        if knob:   # a short stick's knob seen from above: a dome (review round 2: a flat disc read as a button, a flat dark one as a hole)
            dk = hls(cap)[1] < .30
            v.update({'t0': tone(cap, .42 if dk else .30), 't2': tone(cap, -.30), 'kh': rgba('#FFFFFF', .13 if dk else .20),
                      'rim': rgba(tone(cap, .55), .16 if dk else .14), 'cs': rgba('#000000', .62)})
        S = v
        hs, ls, ss = hls(sh)
        if ls < .30:   v['h0'], v['h1'] = from_hls(hs, ls * .62, ss), from_hls(hs, ls * .40, ss)
        elif ls < .55: v['h0'], v['h1'] = tone(sh, -.50), tone(sh, -.66)
        else:          v['h0'], v['h1'] = tone(sh, -.55), tone(sh, -.70)
        dome = cap if hls(cap)[1] < .35 else tone(sh, -.50) if ls > .3 else tone(sh, .08)   # a light cap sits on a darker stem
        v['d0'] = tone(dome, .20); v['d1'] = tone(dome, -.12); v['d2'] = tone(dome, -.55)
        v['dsp'] = rgba('#FFFFFF', .08 if hls(dome)[1] < .35 else .14)
        v['wall'] = '%spx' % f1(max(3, B * .032))
        # today's read: a small cap standing in a dark opening. The opening is .84 of the box, the stick's dome .64,
        # so a ring of dark hole shows all round it.
        cw = B * .08; di = B * .18; ci = B * (1 - capr) / 2
        v.update({'cw': '%spx' % f1(cw), 'di': '%spx' % f1(di), 'ci': '%spx' % f1(ci), 'dsi': '22%' if knurl else '14%'})
        inner = '<i class="ring"></i>'
        if gate == 'oct':
            # the shell's octagonal gate: eight facets sloping into the hole, each lit by its own angle; gentle (half
            # the contrast of a cut facet) with its outer corners rounded, so it reads as a moulded gate, not a nut
            R = B / 2
            u = self.nid()
            outer, inn = oct_pts(R), oct_pts(R * .80)
            ro = rpath(outer, 3)
            g = '<defs><clipPath id="%so"><path d="%s"/></clipPath></defs>' % (u, ro)
            g += '<path class="lip" d="%s" fill="%s" transform="translate(%s %s)"/><path class="lip" d="%s" fill="%s" transform="translate(%s %s)"/>' % (ro, S['lp'], f1(DX), f1(DY), ro, S['lt'], f1(-DX * .75), f1(-DY * .75))
            g += '<g clip-path="url(#%so)">' % u
            for i in range(8):
                p = [outer[i], outer[(i + 1) % 8], inn[(i + 1) % 8], inn[i]]
                mx, my = (p[0][0] + p[1][0]) / 2, (p[0][1] + p[1][1]) / 2
                nn = math.hypot(mx, my); nx, ny = -mx / nn, -my / nn     # facet faces the centre (slopes into the hole)
                fc = facet_tone(tone(sh, -.14), nx, ny, .13, .22)
                g += '<path class="facet" d="%s" fill="%s" stroke="%s" stroke-width=".6"/>' % (poly(p), fc, fc)
            g += '</g>'
            hole = rpath(inn, 2)
            g += '<path class="hole" d="%s" fill="%s"/><path class="rec2" d="%s" fill="none" stroke="none"/><path class="rec" d="%s" fill="none" stroke="none"/>' % (hole, v['h1'], ro, ro)
            inner += '<svg class="gate" viewBox="%s %s %s %s">%s</svg>' % (f1(-R), f1(-R), f1(B), f1(B), g)
            v['di'] = '%spx' % f1(B * .20)
        else:
            inner += '<i class="sock"></i><i class="hole"></i>'
        inner += '<i class="dome"></i>'
        kn = ''
        cd = B * capr
        if knurl:
            r = 50 * .86; nk = max(24, min(40, int(cd * .55)))
            per = 2 * math.pi * r / nk
            kn = ('<svg class="kn" viewBox="-50 -50 100 100"><circle r="%s" fill="none" stroke="%s" stroke-width="13" stroke-dasharray="%s %s"/>'
                  '<circle r="%s" fill="none" stroke="%s" stroke-width="13" stroke-dasharray="%s %s" stroke-dashoffset="%s"/></svg>'
                  % (f1(r), rgba(tone(cap, -.75), .34 if hls(cap)[1] < .5 else .22), f1(per * .42), f1(per * .58), f1(r), rgba(tone(cap, .60), .12), f1(per * .22), f1(per * .78), f1(-per * .45)))
        lb = '<span class="lb" style="font-size: %dpx">%s</span>' % (lfs or max(13, int(cd * .30)), label) if label else ''
        tr = ' style="transform:translate(%spx,%spx)"' % (f1(tilt[0]), f1(tilt[1])) if tilt != (0, 0) else ''
        inner += '<b class="cw" data-cap="%s"%s><b class="mv"><b class="cap">%s<i class="dish">%s</i></b></b></b>' % (n, tr, kn, lb)
        return self.root('tk-stick' + (' oct' if gate == 'oct' else '') + (' kb' if knob else ''), x, y, B, B, v, inner, on, aria=aria)

    # ---- 10: 3DS nub and circle pad ----
    def nub(self, x, y, B, cap, on=False, tilt=(0, 0), sh=None, n='', aria='Stick', drawn=.80):
        """drawn: the collar's diameter as a part of the touch box B (a small nub keeps a thumb-sized box)."""
        sh = sh or self.shell
        v = cap_vars(cap, sh); v.update(sock_vars(sh))
        v['ni'] = '%spx' % f1(B * (1 - drawn) / 2); v['ng'] = '%spx' % f1(B * drawn * .11)
        tr = ' style="transform:translate(%spx,%spx)"' % (f1(tilt[0]), f1(tilt[1])) if tilt != (0, 0) else ''
        inner = '<i class="ring"></i><i class="sock"></i><b class="cw" data-cap="%s"%s><b class="mv"><b class="cap"></b></b></b>' % (n, tr)
        return self.root('tk-nub', x, y, B, B, v, inner, on, aria=aria)

    def circlepad(self, x, y, B, cap, on=False, tilt=(0, 0), sh=None, n='', aria='Stick', notches=0):
        """notches: that many short notches round the disc's outer rim (the Intellivision's 16 directions)."""
        sh = sh or self.shell
        v = cap_vars(cap, sh); v.update(sock_vars(sh))
        v['pi2'] = '%spx' % f1(B * .15)
        tr = ' style="transform:translate(%spx,%spx)"' % (f1(tilt[0]), f1(tilt[1])) if tilt != (0, 0) else ''
        ring = ''
        if notches:
            ticks = ''.join('<path d="M%s %sL%s %s"/>' % (f1(50 + 47 * math.cos(a)), f1(50 + 47 * math.sin(a)), f1(50 + 38 * math.cos(a)), f1(50 + 38 * math.sin(a)))
                            for a in (2 * math.pi * i / notches - math.pi / 2 for i in range(notches)))
            ring = ('<svg class="nch" viewBox="0 0 100 100"><g fill="none" stroke-linecap="round" stroke-width="2.6" stroke="%s">%s</g>'
                    '<g fill="none" stroke-linecap="round" stroke-width="1" stroke="%s" transform="translate(0 1)">%s</g></svg>'
                    % (rgba(tone(cap, -.55), .55), ticks, rgba(tone(cap, .6), .35), ticks))
        inner = '<i class="ring"></i><i class="sock"></i><b class="cw" data-cap="%s"%s><b class="mv"><b class="cap">%s</b></b></b>' % (n, tr, ring)
        return self.root('tk-cpad', x, y, B, B, v, inner, on, aria=aria)

    # ---- 11: arcade ball-top ----
    def arcstick(self, x, y, B, ball, plate=None, on=False, tilt=(0, 0), sh=None, n='', aria='Joystick', round_=False):
        sh = sh or self.shell
        lsh = hls(sh)[1]
        plate = plate or ('#2A2A2E' if lsh < .5 else tone(sh, -.34))
        v = cap_vars(ball, sh, sheen=.20)                   # the real ball is glossy: a soft sheen, no hot spot
        darkb = hls(ball)[1] < .25
        if darkb:      # a black ball: a wide lit-to-shadow range, so it reads as a ball at 1x, not a disc in a hole
            v.update({'t0': tone(ball, .40), 't1': tone(ball, .08), 't2': tone(ball, -.25), 'w0': tone(ball, -.62),
                      'sp': rgba('#FFFFFF', .30), 'rim': rgba('#FFFFFF', .14), 'ed': rgba('#000000', .60)})
        v['bn'] = rgba('#FFFFFF', .10 if darkb else .14)    # faint bounce light low on the ball
        if hls(ball)[1] < .2:
            v.update(glow_vars(glowc(tone(plate, .4), sh), sh, bloom(tone(plate, .4), sh)))
        v['cs'] = rgba('#000000', .50)
        u = self.nid(); R = B / 2; bev = B * .05
        outer, inn = oct_pts(R), oct_pts(R - bev)
        v['gk'] = hex_of(v['gl'])          # the glow strokes' colour (white over the game)
        # a press glows round the ball's opening (round: an octagon of light read as neon)
        ho = B * .335
        # one circle filled with a radial gradient: clear inside the opening, brightest at its edge, gone 18px out
        rg = ho + 18; q = lambda r_: f1(clamp(r_ / rg))
        glow = ('<radialGradient id="%sr" gradientUnits="userSpaceOnUse" cx="0" cy="0" r="%s"><stop offset="%s" style="stop-color:var(--gk);stop-opacity:0"/>'
                '<stop offset="%s" style="stop-color:var(--gk);stop-opacity:.55"/><stop offset="%s" style="stop-color:var(--gk);stop-opacity:.20"/>'
                '<stop offset="1" style="stop-color:var(--gk);stop-opacity:0"/></radialGradient>'
                '<circle class="ra" r="%s" fill="url(#%sr)"/>' % (u, f1(rg), q(ho - 6), q(ho + 1), q(ho + 8), f1(rg), u))
        OUT = circ(R - 1) if round_ else poly(outer)
        # a soft contact shadow: the outline in four widening, fading strokes, 2-4 px below (review round 2: a hard
        # offset copy, and a lit lip on the shadow side that read as a misregistered layer)
        g = ''.join('<path class="cs" d="%s" fill="%s" stroke="%s" stroke-width="%s" stroke-linejoin="round" transform="translate(%s %s)"/>'
                    % (OUT, rgba(tone(sh, -.9), a_), rgba(tone(sh, -.9), a_), sw, f1(DX * dy_), f1(dy_))
                    for sw, a_, dy_ in ((7, .07, 4), (4.5, .10, 3.2), (2, .16, 2.4), (0, .22, 1.6)))
        g += '<path class="wall" d="%s" fill="%s" transform="translate(0 3)"/>' % (OUT, tone(plate, -.55))
        if round_:     # the base: a smooth dome of the plate's colour, lit from the top, no facets
            defs0 = ('<radialGradient id="%sq" gradientUnits="userSpaceOnUse" cx="%s" cy="%s" r="%s"><stop offset="0" stop-color="%s"/>'
                     '<stop offset=".6" stop-color="%s"/><stop offset="1" stop-color="%s"/></radialGradient>'
                     % (u, f1(-R * .25), f1(-R * .35), f1(R * 1.45), tone(plate, .16), plate, tone(plate, -.30)))
            g += '<circle class="facet" r="%s" fill="url(#%sq)"/>' % (f1(R - 1), u)
        for i in range(8 if not round_ else 0):
            p = [outer[i], outer[(i + 1) % 8], inn[(i + 1) % 8], inn[i]]
            mx, my = (p[0][0] + p[1][0]) / 2, (p[0][1] + p[1][1]) / 2
            nn = math.hypot(mx, my)
            c = facet_tone(plate, mx / nn, my / nn, .45, .50)
            g += '<path class="facet" d="%s" fill="%s" stroke="%s" stroke-width=".5"/>' % (poly(p), c, c)
        defs = ('<linearGradient id="%sp" gradientUnits="userSpaceOnUse" x1="%s" y1="%s" x2="%s" y2="%s"><stop offset="0" stop-color="%s"/><stop offset="1" stop-color="%s"/></linearGradient>'
                % (u, f1(-R * .2), f1(-R), f1(R * .2), f1(R), tone(plate, .06), tone(plate, -.10)))
        # its light edge only on the upper facets (a stroke that fades out by the middle)
        defs += ('<linearGradient id="%se" gradientUnits="userSpaceOnUse" x1="0" y1="%s" x2="0" y2="%s"><stop offset="0" stop-color="#FFFFFF" stop-opacity=".30"/>'
                 '<stop offset=".42" stop-color="#FFFFFF" stop-opacity="0"/></linearGradient>' % (u, f1(-R), f1(R)))
        if round_: defs += defs0
        ip = circ(R * .80) if round_ else poly(inn)
        if not round_: g += '<path class="ptop" d="%s" fill="url(#%sp)"/>' % (ip, u)
        g += '<path class="pedge" d="%s" fill="none" stroke="url(#%se)" stroke-width="1"/>' % (circ(R - 1.5) if round_ else poly(oct_pts(R - .6)), u)
        g += '<circle class="hole" r="%s" fill="%s"/><circle class="hole" r="%s" fill="none" stroke="%s" stroke-width="1" transform="translate(0 -.6)"/>' % (f1(ho), tone(plate, -.82), f1(ho - .5), rgba(tone(plate, .5), .25))
        g += glow
        g += '<path class="rec2" d="%s" fill="none" stroke="none"/><path class="rec" d="%s" fill="none" stroke="none"/>' % (OUT, OUT)
        svg = '<svg class="plate" viewBox="%s %s %s %s"><defs>%s</defs>%s</svg>' % (f1(-R), f1(-R), f1(B), f1(B), defs, g)
        wc = tone(ball, -.45) if not darkb else '#2C2C31'    # the washer a step lighter than a black ball's edge
        v.update({'x0': tone(wc, .20), 'x1': wc, 'x2': tone(wc, -.45), 'xh': rgba(tone(wc, .8), .35)})
        wd = B * .58; bd = B * .47
        tr = 'transform:translate(%spx,%spx);' % (f1(tilt[0]), f1(tilt[1])) if tilt != (0, 0) else ''
        inner = svg
        inner += '<i class="wsh" style="left:%spx;top:%spx;width:%spx;height:%spx"></i>' % (f1(R - wd / 2), f1(R - wd / 2), f1(wd), f1(wd))
        inner += '<b class="ball" data-cap="%s" style="left:%spx;top:%spx;width:%spx;height:%spx;%s"><b class="mv"><i class="bl"></i></b></b>' % (n, f1(R - bd / 2), f1(R - bd / 2 - 3), f1(bd), f1(bd), tr)
        return self.root('tk-arc', x, y, B, B, v, inner, on, aria=aria)

    # ---- 12: keycap ----
    def key(self, x, y, w, h, color, content, sys=False, on=False, sh=None, ink=None, aria=None):
        """content: the legend's HTML (a span.lb, the generator's type)."""
        sh = sh or self.shell
        v = cap_vars(color, sh); v.update(sock_vars(sh))
        if ink: v['ink'], v['ts'] = ink, ink_ts(ink, color)
        hk, lk, sk_ = hls(color)
        if not (sk_ > .50 and .25 < lk < .75):          # a key glows neutral unless it is a strongly coloured key
            v.update(glow_vars(glowc('#888888', sh), sh, bloom('#888888', sh)))
        v['k0'] = tone(color, -.02 if not sys else .03); v['k1'] = tone(color, .07 if not sys else .05)
        v['k2'] = rgba(tone(color, -.6), .18)
        r = 7 if sys else 8
        v['kr2'] = '%spx' % (r - 2)
        inner = '<i class="ring"></i><b class="mv"><b class="cap">%s</b></b>' % content
        return self.root('tk-key' + (' sys' if sys else ''), x, y, w, h, v, inner, on, extra='border-radius: %dpx; ' % r, aria=aria)

    # ---- 13: wells, keypad tray ----
    def well(self, x, y, w, h, r='50%', sh=None, depth=1.0, cls=''):
        sh = sh or self.shell
        return self.root('tk-well' + cls, x, y, w, h, sock_vars(sh, depth), '<i class="sock"></i>', extra='border-radius: %s; ' % r, tag='div')

    def tray(self, x, y, w, h, r=14, sh=None):
        sh = sh or self.shell
        return self.root('tk-tray', x, y, w, h, sock_vars(sh), '<i class="sock"></i>', extra='border-radius: %spx; ' % f1(r), tag='div')

    # ---- 14: plate / panel / recess ----
    def panel(self, x, y, w, h, color, r=16, angle=0, kind='in', sh=None, cls=' deco'):
        """kind 'in': a recessed area of another colour (the SNES dish, a groove); 'up': a raised plate (NES)."""
        sh = sh or self.shell
        S = sock_vars(sh); v = cap_vars(color, sh)
        if kind == 'in':
            hh, ll, ss = hls(color)
            vv = {'p0': tone(color, .04), 'p1': tone(color, -.14), 'fs': rgba(from_hls(hh, ll * .22, min(1, ss * 1.3)), .50),
                  'fl': rgba(tone(color, .45), .26), 'lp': S['lp'], 'lt': S['lt']}
        elif kind == 'flat':    # printed or flush with what it is on: one flat tone, a hairline, no shadow (a switch that does nothing)
            vv = {'p0': color, 'hl': rgba(tone(color, .8), .22), 'ed': rgba(tone(color, -.6), .40)}
        else:
            vv = {'p0': tone(color, .06), 'p1': tone(color, -.08), 'hl': rgba(tone(color, .8), .30), 'ed': v['ed'], 'w0': tone(color, -.45), 'cs': v['cs']}
        vv.update(self.rot_vars(angle))
        rr = ('%spx' % f1(r)) if isinstance(r, (int, float)) else r
        return self.root('tk-panel ' + kind + cls, x, y, w, h, vv, '', extra='border-radius: %s; ' % rr, angle=angle, tag='div')

    # ---- 15: trackpad ----
    def trackpad(self, x, y, w, h, label='', on=False, sh=None, aria=None, r=14, lcol=None, lfs=11, glyph=False):
        sh = sh or self.shell
        S = sock_vars(sh)
        light = hls(sh)[1] > .5
        S['f0'] = tone(sh, -.12 if light else -.18); S['f1'] = tone(sh, -.22 if light else -.32)
        S['tps'] = rgba('#FFFFFF', .06 if light else .03)
        S.update(glow_vars(glowc('#888888', sh), sh, bloom('#888888', sh)))
        inner = '<i class="ring"></i><i class="sock"></i>' + ('<span class="cpt" aria-hidden="true" style="font-size: %dpx; letter-spacing: .12em; opacity: 1; color: %s">%s</span>' % (lfs, lcol or S['pi'], label) if label else '')
        if glyph:   # an arrow pointer, 18 px, 12 in from the corner, in the pad's print colour
            inner += ('<svg class="tpg" aria-hidden="true" viewBox="0 0 20 20" style="left: 12px; top: 12px; width: 18px; height: 18px">'
                      '<path d="M4 2.5L4 16.2L7.6 12.9L10.2 18.4L12.7 17.2L10.1 11.8L15 11.6Z" fill="%s" stroke="%s" stroke-width=".8" stroke-linejoin="round"/></svg>'
                      % (lcol or S['pi'], rgba(tone(sh, -.6), .4)))
        return self.root('tk-tp', x, y, w, h, S, inner, on, aria=aria, extra='border-radius: %spx; ' % f1(r))

    # ---- GameCube kidney (X / Y) ----
    def kidney(self, cx, cy, r, mid, span, w, color, label, on=False, sh=None, sk=6, pol=None, fs=None, ink=None, attrs=''):
        """GameCube X / Y: a curved bean hugging A (an annular sector with round ends), shaded as a round tube: across
        its width (a radial centred on the arc's own centre) dark inner edge, lit crown, dark outer edge. Matte."""
        sh = sh or self.shell
        v = cap_vars(color, sh, 0, pol); S = sock_vars(sh)
        if ink: v['ink'], v['ts'] = ink, ink_ts(ink, color)
        u = self.nid()
        a1, a2 = mid - span / 2, mid + span / 2
        K = kid_path(cx, cy, r, a1, a2, w)
        Sk = kid_path(cx, cy, r, a1, a2, w + 2 * sk)
        xs = [cx + r * math.cos(math.radians(a1 + span * i / 20)) for i in range(21)]
        ys = [cy + r * math.sin(math.radians(a1 + span * i / 20)) for i in range(21)]
        m = w / 2 + 22
        L, T, R_, Bt = min(xs) - m, min(ys) - m, max(xs) + m, max(ys) + m
        wall = 3.5
        v['kw'] = '%spx' % f1(wall - .6)
        defs = ('<linearGradient id="%sg" gradientUnits="userSpaceOnUse" x1="%s" y1="%s" x2="%s" y2="%s">%s%s%s</linearGradient>'
                % (u, f1(L + (R_ - L) * .42), f1(T + 14), f1(L + (R_ - L) * .58), f1(Bt - 14), stop(0, v['t0']), stop(.5, v['t1']), stop(1, v['t2'])))
        defs += ('<linearGradient id="%sk" gradientUnits="userSpaceOnUse" x1="0" y1="%s" x2="0" y2="%s">%s%s</linearGradient><clipPath id="%sc"><path d="%s"/></clipPath>'
                 % (u, f1(T), f1(Bt), stop(0, S['f1']), stop(.7, S['f0']), u, Sk))
        defs += ('<linearGradient id="%sb" gradientUnits="userSpaceOnUse" x1="0" y1="%s" x2="0" y2="%s">%s%s%s</linearGradient>'
                 % (u, f1(T + 12), f1(Bt - 12), stop(0, v['hl']), stop(.5, rgba(hex_of(v['hl']), 0)), stop(1, rgba(tone(color, -.55), .45))))
        R0 = r + w / 2 + 1; q = lambda d: clamp(d / R0)
        deep = tone(color, -.50)
        defs += ('<radialGradient id="%st" gradientUnits="userSpaceOnUse" cx="%s" cy="%s" r="%s">%s%s%s%s%s%s</radialGradient>'
                 % (u, f1(cx), f1(cy), f1(R0), stop(q(r - w / 2), rgba(deep, .42)), stop(q(r - w * .16), rgba(deep, 0)),
                    stop(q(r + w * .02), rgba('#FFFFFF', .14)), stop(q(r + w * .20), rgba('#FFFFFF', 0)), stop(q(r + w * .36), rgba(deep, .06)), stop(1, rgba(deep, .40))))
        v['gk'] = glowc(color, sh)        # the glow strokes' colour (white over the game)
        P = lambda d, fill, cls, tx=0, ty=0, extra='': '<path class="%s" d="%s" fill="%s"%s%s/>' % (cls, d, fill, ' transform="translate(%s %s)"' % (f1(tx), f1(ty)) if (tx or ty) else '', extra)
        # the soft press glow round the socket: widening faint strokes (no filter)
        g = '<g class="ra">' + ''.join('<path d="%s" fill="none" style="stroke:var(--gk)" stroke-opacity="%.2f" stroke-width="%s" stroke-linejoin="round"/>' % (Sk, a, sw)
                                       for sw, a in ((26, .06), (18, .10), (11, .16), (5, .30))) + '</g>'
        g += P(Sk, S['lp'], 'lip', DX, DY) + P(Sk, S['lt'], 'lip', -DX * .75, -DY * .75) + P(Sk, 'url(#%sk)' % u, 'floor')
        # the shared socket: shaded under the upper lip, a lit lower inner wall, the lit lower lip (above)
        g += ('<g class="ish" clip-path="url(#%sc)"><path d="%s" fill="none" stroke="%s" stroke-width="7" transform="translate(%s %s)"/>'
              '<path d="%s" fill="none" stroke="%s" stroke-width="2" transform="translate(%s %s)"/></g>' % (u, Sk, S['fs'], f1(DX * 2), f1(DY * 3), Sk, S['fl'], f1(-DX), f1(-DY)))
        g += '<path class="rec2" d="%s" fill="none" stroke="none"/><path class="rec" d="%s" fill="none" stroke="none"/>' % (Sk, Sk)
        g += P(K, v['cs'], 'cs', DX * (wall + 1.5), wall + DY * 2) + P(K, v['w0'], 'wall', 0, wall)
        g += '<g class="capg">' + P(K, 'url(#%sg)' % u, 'top') + P(K, 'url(#%st)' % u, 'tube')
        g += P(K, 'rgba(0,0,0,.18)', 'po')
        g += '<path class="bev" d="%s" fill="none" stroke="url(#%sb)" stroke-width="1.1"/>' % (K, u)
        mx, my = cx + r * math.cos(math.radians(mid)), cy + r * math.sin(math.radians(mid))
        # the letter in the cap's ink (a variable: one ink per cluster is settled after the face is drawn; over the
        # game white): currentColor, so the over-the-game rule's fill wins over it
        g += '<text class="lb" x="%s" y="%s" text-anchor="middle" dominant-baseline="central" font-size="%d" fill="currentColor" style="color: var(--ink); text-shadow: var(--ts)">%s</text></g>' % (f1(mx), f1(my + 1), fs or max(15, int(w * .42)), label)
        svg = '<svg viewBox="%s %s %s %s" style="left:0;top:0;width:%spx;height:%spx"><defs>%s</defs>%s</svg>' % (f1(L), f1(T), f1(R_ - L), f1(Bt - T), f1(R_ - L), f1(Bt - T), defs, g)
        return self.root('tk-kid', L + (R_ - L) / 2, T + (Bt - T) / 2, R_ - L, Bt - T, v, svg, on, attrs=attrs, aria=label)

    def text(self, x, y, s, size=11, spacing=.12, sh=None, color=None, angle=0, cls=''):
        sh = sh or self.shell
        rot = ' rotate(%sdeg)' % f1(angle) if angle else ''
        return '<span class="prn' + (' ' + cls if cls else '') + '" style="position:absolute;left:%spx;top:%spx;transform:translate(-50%%,-50%%)%s;font:700 %dpx/1 %s;letter-spacing:%sem;color:%s;text-transform:uppercase;white-space:nowrap">%s</span>' % (
            f1(x), f1(y), rot, size, FONT, spacing, color or print_ink(sh), s)


def kid_path(cx, cy, r, a1, a2, w):
    """Annular sector from angle a1 to a2 (degrees, clockwise on screen), width w, round ends."""
    ro, ri, rc = r + w / 2, r - w / 2, w / 2
    pt = lambda rad, a: (cx + rad * math.cos(math.radians(a)), cy + rad * math.sin(math.radians(a)))
    p1, p2, p3, p4 = pt(ro, a1), pt(ro, a2), pt(ri, a2), pt(ri, a1)
    big = 1 if (a2 - a1) > 180 else 0
    return ('M%s %sA%s %s 0 %d 1 %s %s' % (f1(p1[0]), f1(p1[1]), f1(ro), f1(ro), big, f1(p2[0]), f1(p2[1])) +
            'A%s %s 0 0 1 %s %s' % (f1(rc), f1(rc), f1(p3[0]), f1(p3[1])) +
            'A%s %s 0 %d 0 %s %s' % (f1(ri), f1(ri), big, f1(p4[0]), f1(p4[1])) +
            'A%s %s 0 0 1 %s %sZ' % (f1(rc), f1(rc), f1(p1[0]), f1(p1[1])))


# a label the kit draws as a symbol (gen_pads Board.btn): its json text stays
SYM_OF = {'−': 'minus', '-': 'minus', '+': 'plus', 'C▲': 'cu', 'C▶': 'cr', 'C▼': 'cd', 'C◀': 'cl', '⌂': 'home'}
