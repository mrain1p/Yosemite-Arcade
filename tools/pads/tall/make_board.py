# Builds board.html (for Michael) and sheet.html (every face full size, touch areas dashed) from out/.
# Run through gen_tall.py, or on its own after it:  python make_board.py
import json, os, html

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out')
ASSETS = os.path.join(HERE, '..', '..', '..', 'app', 'assets')

# the two screens of his phone, in the stage's own units (390 = the closed screen's width)
CLOSED = (390, 910)        # Fold closed: about 9 : 21
OPEN = (748, 870)          # Fold open: about 6 : 7 upright, almost square
STATUS, BAR, INSET = 30, 44, 20
S_CLOSED, S_OPEN = 0.66, 0.56
OPEN_SHOW = ['NES', 'SNES', 'PlayStation', 'N64', 'Keypad', 'Amiga']

# families that need his eye: shown as a tag on the board; the same list is in NOTES.md
EYE = {
    'N64': 'A and B sit under the C buttons, as on the real pad. Easy to swap if you would rather have A and B on top.',
    'GameCube': 'The tightest face: X hugs the right edge, B sits between the two rows.',
    'NeoGeo': 'Four in a row does not fit beside the stick: A B below, C D above.',
    'Vectrex': 'Four in a row does not fit beside the stick: two rows of two.',
    'Arcade': 'Six buttons in two rows of three, 52 across each: on the small side. Coin and Start up top, as on a cabinet.',
    'Genesis': 'X Y Z are a little smaller than A B C (50 against 58), so both rows fit beside the D-pad.',
    'Saturn': 'X Y Z are a little smaller than A B C (50 against 58), so both rows fit beside the D-pad.',
    'SNES': 'The letters moved onto the buttons: no room for them around the plate.',
    'WonderSwan': 'The two direction pads are stacked on the left: Y on top, X below, as on the console.',
    'Intellivision': 'Top action is one of the three action buttons, so it went to the right thumb\'s corner; Pause and Swap hands to the left.',
    'Jaguar': 'Keypad as two rows of six under the pad.',
    'Odyssey2': 'Keypad as two rows of six under the stick.',
    'PS4': 'The touchpad button gets a row of its own with Share and Options: a tall face.',
    'Amiga': 'The tallest face (460). Turned round: keys on top, mouse pad, then stick and fire at the bottom where the thumbs are. Upright is a squeeze.',
    'AtariST': 'The tallest face (460). Turned round: keys on top, mouse pad, then stick and fire at the bottom where the thumbs are. Upright is a squeeze.',
    'MSX': 'Tall (392). Turned round: four rows of keys on top, the arrows as an upside-down T; stick and buttons at the bottom.',
    'DS': 'Only the top screen is shown. The stylus stick touches the lower screen without seeing it; Screens switches the picture to it when a game needs it.',
    '3DS': 'Only the top screen is shown. The grey pad touches the lower screen without seeing it; hold Touch with the left thumb to drag. No button yet to see the lower screen when a game needs it.',
    'PlayStation': 'D-pad on top as on the real pad. PS2 and PS3 games steer with the left stick, which is in the lower row here.',
}

TITLE = {'Computer': 'Commodore 64 / 128 / VIC-20 / Plus/4 / PET, Amstrad CPC, DOOM'}   # board only: gen_pads.py stays as it is

def face(key):
    return open(os.path.join(OUT, 'pad_%s_tall.html' % key), encoding='utf-8').read().replace('Space Grotesk, Inter, ', '')

def overlay(key):
    cs = json.load(open(os.path.join(OUT, 'pad_%s_tall.json' % key), encoding='utf-8'))['controls']
    o = []
    def ring(x, y, w, h, r, col='rgba(201,166,255,.95)'):
        o.append('<div style="position:absolute;left:%.1fpx;top:%.1fpx;width:%.1fpx;height:%.1fpx;border-radius:%s;border:1.5px dashed %s;box-sizing:border-box;pointer-events:none"></div>' % (x - w / 2, y - h / 2, w, h, r, col))
    for c in cs:
        t = c['t']
        if t == 'btn' and c.get('shape') == 'pad': ring(c['x'], c['y'], c['d'] + 16, c['h'] + 16, '8px')
        elif t == 'btn': d = max(c['d'], c['h']) + 20; ring(c['x'], c['y'], d, d, '50%')
        elif t in ('pill', 'key', 'shoulder'): ring(c['x'], c['y'], c['w'] + 16, c['h'] + 16, '8px')
        elif t == 'trackpad': ring(c['x'], c['y'], c['w'], c['h'], '8px')
        elif t == 'dpad': ring(c['x'], c['y'], c['s'] + 28, c['s'] + 28, '50%')
        elif t == 'stick': ring(c['x'], c['y'], c['B'] + 88, c['B'] + 88, '50%', 'rgba(61,220,151,.75)')
    return ''.join(o)

def screen(m, size, scale, tags=True, sideways=None):
    """One phone: status strip, the picture in the console's shape, the small bar, the face at the bottom."""
    W, HS = size; H = m['h']; aw, ah = m['shape']
    padw, padh = W, H
    if sideways:                                             # the other way on the open screen: today's sideways face
        k = W / 844.0; padh = 390 * k
    room = HS - STATUS - BAR - INSET - padh
    ph = min(W * ah / aw, room); pw = ph * aw / ah
    bar_top = HS - INSET - padh - BAR
    dark = '#08070B'
    if sideways:
        st = '<div style="position:absolute;left:0;top:%.1fpx;width:844px;height:390px;transform:scale(%.4f);transform-origin:0 0;overflow:hidden">%s</div>' % (HS - INSET - padh, k, sideways)
    else:
        st = '<div class="stage" style="left:0;top:%dpx;width:%dpx;height:%dpx;--tr:%dpx;--tc:%.1fpx">%s</div>' % (HS - INSET - H, W, H, W - 390, (W - 390) / 2, face(m['key']))
    pic_top = bar_top - ph                                    # the picture sits right on the controller, spare room above it
    return ('<div class="dev" style="width:%.1fpx;height:%.1fpx"><div class="scr" style="width:%dpx;height:%dpx;transform:scale(%s);background:%s">'
            '<div class="status"><span>9:41</span><span>▂▄▆ ▮</span></div>'
            '<div class="pic" style="left:%.1fpx;top:%.1fpx;width:%.1fpx;height:%.1fpx"><b>Game picture</b><span>%d : %d</span></div>'
            '<div class="bar" style="top:%.1fpx"><i>Menu</i><i>Chat</i><i>Mic</i><i>Hide pad</i><em>bar: a stand-in</em></div>'
            '%s<div class="home"></div></div></div>'
            % (W * scale + 8, HS * scale + 8, W, HS, scale, dark, (W - pw) / 2, pic_top, pw, ph, aw, ah, bar_top, st))

def rng(fams):
    hs, ds, bs = [], [], []
    for k, m in fams.items():
        hs.append(m['h'])
        for c in json.load(open(os.path.join(OUT, 'pad_%s_tall.json' % k), encoding='utf-8'))['controls']:
            if c['t'] == 'dpad': ds.append(c['s'])
            if c['t'] == 'stick': bs.append(c['B'])
    return (min(hs), max(hs), min(ds), max(ds), min(bs), max(bs))

def picw(m, size, sideways=False):
    W, HS = size; aw, ah = m['shape']
    room = HS - STATUS - BAR - INSET - (390 * W / 844.0 if sideways else m['h'])
    return round(min(W * ah / aw, room) * aw / ah)

def fig(m, size, scale, note=None, **k):
    eye = EYE.get(m['key'])
    cap = '<b>%s</b><br><span>Face 390 × %d · picture %d : %d</span>' % (html.escape(TITLE.get(m['key'], m['title'])), m['h'], m['shape'][0], m['shape'][1])
    if note: cap = note
    elif eye: cap += '<div class="eye"><u>Look at this one</u> %s</div>' % html.escape(eye)
    return '<figure style="width:%.1fpx">%s<figcaption>%s</figcaption></figure>' % (size[0] * scale + 8, screen(m, size, scale, **k), cap)

CSS = '''
:root{--page:#0C0A10;--card:#17131F;--raised:#2A2435;--text:#F5F3F8;--muted:#ADA5BB;--lav:#C9A6FF}
*{box-sizing:border-box}
body{margin:0;background:var(--page);color:var(--text);font:15px/1.45 Roboto,"Segoe UI",system-ui,sans-serif;padding:28px 34px 60px;width:1500px}
h1{font-size:28px;margin:0 0 6px} h2{font-size:20px;margin:0 0 4px;color:var(--lav)}
p{color:var(--muted);margin:0 0 6px;max-width:1150px} p b,li b{color:var(--text)}
ul{color:var(--muted);margin:6px 0 0;padding-left:20px;max-width:1150px} li{margin:2px 0}
section{padding:26px 0 8px;border-top:1px solid #231d2e;margin-top:26px}
.grid{display:flex;flex-wrap:wrap;gap:26px 22px;margin-top:16px;align-items:flex-start}
figure{margin:0}
figcaption{font-size:13px;color:var(--muted);margin-top:8px;line-height:1.35} figcaption b{color:var(--text);font-size:15px;margin-right:4px}
figcaption span{font-size:12px;opacity:.8}
.eye{margin-top:5px;font-size:12.5px;color:#D9C9F5} .eye u{text-decoration:none;display:inline-block;background:#3a2458;color:var(--lav);font-weight:700;font-size:10.5px;letter-spacing:.07em;text-transform:uppercase;border-radius:99px;padding:1px 8px;margin-right:4px}
.dev{border:4px solid #2c2638;border-radius:26px;overflow:hidden;background:#000;position:relative}
.scr{position:absolute;left:0;top:0;transform-origin:0 0;overflow:hidden;font-family:Roboto,"Segoe UI",system-ui,sans-serif}
.status{position:absolute;left:0;right:0;top:0;height:30px;display:flex;justify-content:space-between;align-items:center;padding:0 22px;font-size:13px;font-weight:600;color:#cfc8dc}
.pic{position:absolute;background:repeating-linear-gradient(135deg,#1b1826 0 14px,#211d2e 14px 28px);border:1px solid #3a3347;display:flex;flex-direction:column;align-items:center;justify-content:center;color:#cfc8dc}
.pic b{font-size:20px;font-weight:600} .pic span{font-size:26px;font-weight:700;color:var(--lav);margin-top:2px}
.bar{position:absolute;left:0;right:0;height:44px;background:rgba(20,10,34,.94);display:flex;align-items:center;gap:8px;padding:0 12px;font-size:13px;color:#F4EEFF}
.bar i{font-style:normal;height:28px;padding:0 11px;border-radius:14px;background:#2A1846;display:inline-flex;align-items:center;font-weight:600}
.bar em{margin-left:auto;font-style:normal;font-size:11px;color:#8d85a0}
.stage{position:absolute;overflow:hidden}
.stage button{pointer-events:none}
.home{position:absolute;left:50%;bottom:6px;width:120px;height:4px;margin-left:-60px;border-radius:2px;background:rgba(255,255,255,.55)}
.sheet{display:flex;flex-wrap:wrap;gap:18px 16px}
.cell{width:390px} .cell .stage{position:relative} .cell p{font-size:13px;margin:6px 0 0}
'''

def main():
    meta = json.load(open(os.path.join(OUT, '_meta.json'), encoding='utf-8'))
    fams = {m['key']: m for m in meta['families']}
    n = len(fams)
    p = ['<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><title>Upright controllers: all %d faces</title><link rel="stylesheet" href="../../../app/assets/pad_kit.css"><style>%s</style></head><body>' % (n, CSS)]
    p.append('<div data-shot="intro"><h1>Upright controllers: all %d faces</h1>'
             '<p>The phone held upright: the game picture on top, that console\'s controller underneath. Every sideways face has an upright arrangement here, '
             'with the same buttons, colours and labels. Only places and sizes changed. Nothing is built into the app yet: this page is for your yes or no.</p>'
             '<ul><li><b>The outline is your Fold, closed</b> (about 9 : 21). The striped box is the game picture in that console\'s own shape, black bars cut off as agreed. '
             'The shapes are my guess per console, only there to show the room.</li>'
             '<li><b>The face is always 390 wide</b> and as high as that console needs: %d to %d, at the bottom where thumbs rest. On your closed Fold the picture is full width for every console '
             '(DS and 3DS show only their top screen); the face height matters on the open Fold and on shorter phones. The black above the picture is spare room.</li>'
             '<li><b>Thumb sizes:</b> main buttons 50 to 112 across; small ones (Home, round Start buttons, the N64\'s C buttons, the WonderSwan\'s second pad) 44 to 48; '
             'the GameCube\'s curved X and Y are 38 thick but long; D-pads %d to %d; sticks %d to %d. On your closed Fold one unit is about one dp; on an older, narrower Fold everything is about 12%% smaller.</li>'
             '<li><b>"Look at this one"</b> marks the %d faces worth a closer look; the reason is under each, and in NOTES.md.</li>'
             '<li>The <b>open Fold</b> is the last section: the same faces, each hand\'s half moved out to its edge.</li></ul></div>' % ((n,) + rng(fams) + (len([k for k in EYE if k in fams]),)))
    for gk, gt, gd in meta['groups']:
        ms = [m for m in meta['families'] if m['group'] == gk]
        if not ms: continue
        for i in range(0, len(ms), 5):                        # one shot per row of five
            chunk = ms[i:i + 5]
            head = '<h2>%s</h2><p>%s</p>' % (gt, gd) if i == 0 else ''
            p.append('<section data-shot="%s-%d"%s>%s<div class="grid">%s</div></section>'
                     % (gk, i // 5 + 1, '' if i == 0 else ' style="border-top:0;margin-top:0;padding-top:8px"', head, ''.join(fig(m, CLOSED, S_CLOSED) for m in chunk)))
    # the open Fold
    op = [fams[k] for k in OPEN_SHOW]
    side = open(os.path.join(ASSETS, 'pad_PlayStation.html'), encoding='utf-8').read().replace('Space Grotesk, Inter, ', '')
    intro = ('<h2>The open Fold (almost square)</h2><p>Picture on top, controller below, as on the closed phone. The face is the same one: the left hand\'s pieces stay at the left edge, '
             'the right hand\'s pieces move to the right edge. Each thumb finds its buttons at the same distance from its edge as on the closed phone, '
             'and nothing shrinks. The middle pieces (Select, Start, Home, the N64\'s Z, the computer keys and mouse pad) stay in the middle, which is a reach on the open Fold. '
             'The picture takes the room that is left: %d of %d wide for a low face like the NES, %d for a two-stick pad, %d for the Amiga.</p>'
             % (picw(fams['NES'], OPEN), OPEN[0], picw(fams['PlayStation'], OPEN), picw(fams['Amiga'], OPEN)))
    p.append('<section data-shot="open-1">%s<div class="grid">%s</div></section>' % (intro, ''.join(fig(m, OPEN, S_OPEN) for m in op[:3])))
    p.append('<section data-shot="open-2" style="border-top:0;margin-top:0;padding-top:8px"><div class="grid">%s</div></section>' % ''.join(fig(m, OPEN, S_OPEN) for m in op[3:]))
    p.append('<section data-shot="open-3"><h2>Open Fold, the other way to do it</h2><p>Today\'s sideways face under the picture instead. It is lower, so the picture gets a little bigger, but the face is 844 wide and has to shrink to fit: '
             'every button comes out smaller, and the layout is not the one of the closed phone. Shown for PlayStation, next to the spread face.</p><div class="grid">%s%s</div></section>'
             % (fig(fams['PlayStation'], OPEN, S_OPEN, note='<b>Spread upright face</b> picture %d wide · the four buttons 56 across, D-pad 146' % picw(fams['PlayStation'], OPEN)),
                fig(fams['PlayStation'], OPEN, S_OPEN, note='<b>Sideways face under the picture</b> picture %d wide · the four buttons %d across, D-pad %d' % (picw(fams['PlayStation'], OPEN, True), round(54 * 748 / 844), round(124 * 748 / 844)), sideways=side)))
    p.append('</body></html>')
    with open(os.path.join(HERE, 'board.html'), 'w', encoding='utf-8', newline='\n') as f: f.write('\n'.join(p))

    # sheet.html: every face at full size, touch areas dashed (purple: buttons, green: where a stick may be grabbed)
    s = ['<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><title>Upright faces, full size</title><link rel="stylesheet" href="../../../app/assets/pad_kit.css"><style>%s body{width:1260px}</style></head><body>' % CSS,
         '<h1>Upright faces, full size, with touch areas</h1><p>Dashed purple: where a press counts for that control. Dashed green: where a thumb may land to grab a stick (a button always wins there).</p>']
    ms = meta['families']
    for i in range(0, len(ms), 6):
        s.append('<div class="sheet" data-shot="sheet-%02d" style="padding:14px 0">%s</div>' % (i // 6 + 1, ''.join(
            '<div class="cell"><div class="stage" style="width:390px;height:%dpx">%s%s</div><p><b>%s</b> · 390 × %d</p></div>' % (m['h'], face(m['key']), overlay(m['key']), m['key'], m['h']) for m in ms[i:i + 6])))
    s.append('</body></html>')
    with open(os.path.join(HERE, 'sheet.html'), 'w', encoding='utf-8', newline='\n') as f: f.write('\n'.join(s))
    print('board.html and sheet.html written')

if __name__ == '__main__':
    main()
