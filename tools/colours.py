#!/usr/bin/env python3
"""The app's colours, written into the web pages that ship with it.

Look.java is the one place a colour is chosen. The pages in app/assets (the phone page, the touch controller, the
call page, the page a friend link opens) cannot read Java, so each carries a block of CSS variables between two
marker comments, and this script writes that block from Look.java:

    python tools/colours.py           write the block into every page (after changing a colour in Look.java)
    python tools/colours.py --print   print the block, write nothing

One variable per colour constant, named as the constant in small letters with dashes: Look.GREEN_BG is --green-bg.
A solid colour is #RRGGBB, a see-through one rgba(r,g,b,a). The accent family (the constants that are not final:
Settings > Accent color changes them) also gets its three numbers alone, --accent-rgb: 146,5,242, so a page can
write rgba(var(--accent-rgb),.45) and still follow the setting (Look.webAccent sets the same names inside the app).

Never edit a block by hand, and never type a colour into a page beside it: the unit test
WebPagesTakeTheirColoursFromLook fails on a block that is not what this writes, and on any colour in a page (or on
the site under docs/) that is neither one of Look's nor listed with its reason in tests/colours-known.txt.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LOOK = ROOT / 'app/java/com/yosemite/arcade/Look.java'
PAGES = ['phone.html', 'touchpad.html', 'call.html', 'friend.html']
START = '/* colours: written by tools/colours.py from Look.java. Change a colour there and run it; never here. */'
END = '/* end of the colours from Look.java */'
# phone.html runs in a phone's own browser, where Look.webAccent cannot reach: it carries every accent of Settings >
# Accent color itself, and the TV says which one by its id (PhoneHub's info, StreamParty's link)
PREFS = ROOT / 'app/java/com/yosemite/arcade/UiPrefs.java'
ACCENT_PAGES = ['phone.html']
ACCENTS_START = '/* accents: written by tools/colours.py'
ACCENTS_END = '/* end of the accents */'
# the part of Look.java that holds the colour constants
FROM, TO = '// ---- surfaces and text', 'static int alpha('


def colours():
    """[(NAME, 0xAARRGGBB, follows the accent setting)] in Look.java's order."""
    src = LOOK.read_text(encoding='utf-8')
    part = src[src.index(FROM):src.index(TO)]
    out = []
    for statement in part.split(';'):
        follows = re.search(r'\bstatic\s+int\b', statement) is not None   # (not 'static final int')
        for name, value in re.findall(r'\b([A-Z][A-Z0-9_]*)\s*=\s*0x([0-9A-Fa-f]{8})\b', statement):
            out.append((name, int(value, 16), follows))
    if len(out) < 40:
        sys.exit('colours.py: found only %d colours in Look.java; has its colour section moved?' % len(out))
    return out


def css(value):
    a, r, g, b = value >> 24, value >> 16 & 255, value >> 8 & 255, value & 255
    if a == 255:
        return '#%02X%02X%02X' % (r, g, b)
    return 'rgba(%d,%d,%d,%s)' % (r, g, b, ('%.3f' % (a / 255)).rstrip('0').rstrip('.'))


def block(indent='  '):
    parts = []
    for name, value, follows in colours():
        var = '--' + name.lower().replace('_', '-')
        parts.append('%s:%s;' % (var, css(value)))
        if follows and value >> 24 == 255:
            parts.append('%s-rgb:%d,%d,%d;' % (var, value >> 16 & 255, value >> 8 & 255, value & 255))
    lines, line = [], indent + ':root {'
    for p in parts:
        if len(line) + 1 + len(p) > 150:
            lines.append(line)
            line = indent + '  ' + p
        else:
            line += ' ' + p
    lines.append(line + ' }')
    return '\n'.join([indent + START] + lines + [indent + END])


def blend(a, b, t):
    """Look.blend, without the alpha."""
    return sum(int((a >> s & 255) + ((b >> s & 255) - (a >> s & 255)) * t + .5) << s for s in (16, 8, 0))


def accents():
    """[(id, {CONSTANT: 0xAARRGGBB})]: every accent but the first (the purple the page starts with), by Look.applyAccent's steps."""
    src = PREFS.read_text(encoding='utf-8')
    ids = re.findall(r'"(\w+)"', re.search(r'ACCENT_IDS = \{([^}]*)\}', src).group(1))
    values = [int(v, 16) & 0xFFFFFF for v in re.findall(r'0x([0-9A-Fa-f]{8})', re.search(r'ACCENT_COLORS = \{([^}]*)\}', src).group(1))]
    if len(ids) != len(values) or len(ids) < 2:
        sys.exit('colours.py: UiPrefs.java has %d accent ids and %d colours' % (len(ids), len(values)))
    solid = 255 << 24
    return [(i, {'ACCENT': solid | v, 'LAVENDER': solid | blend(v, 0xFFFFFF, .5), 'PRIMARY_A': solid | blend(v, 0xFFFFFF, .2),
                 'PRIMARY_B': solid | v, 'PRIMARY_C': solid | blend(v, 0, .16), 'PRIMARY_GLOW': 0x73 << 24 | v})
            for i, v in list(zip(ids, values))[1:]]


def accents_block(indent='  '):
    follows = [name for name, _, f in colours() if f]
    lines = [indent + ACCENTS_START + ' from UiPrefs.java (the choices) and Look.applyAccent (their steps); never edit it here. */']
    for i, family in accents():
        if set(follows) != set(family):
            sys.exit('colours.py: the accent family in Look.java changed: %s' % sorted(set(follows) ^ set(family)))
        parts = []
        for name in follows:
            var, v = '--' + name.lower().replace('_', '-'), family[name]
            parts.append('%s:%s;' % (var, css(v)))
            if v >> 24 == 255:
                parts.append('%s-rgb:%d,%d,%d;' % (var, v >> 16 & 255, v >> 8 & 255, v & 255))
        lines += [indent + ':root[data-accent="%s"] { ' % i + ' '.join(parts[:6]), indent + '  ' + ' '.join(parts[6:]) + ' }']
    return '\n'.join(lines + [indent + ACCENTS_END])


def main():
    if '--print' in sys.argv:
        print(block())
        print(accents_block())
        return
    changed = 0
    for page in PAGES:
        path = ROOT / 'app/assets' / page
        raw = path.read_bytes().decode('utf-8')
        nl = '\r\n' if '\r\n' in raw else '\n'
        text = raw.replace('\r\n', '\n')
        if START not in text or END not in text:
            sys.exit('colours.py: %s has no colour block (the two marker comments inside its <style>)' % page)
        a = text.rfind('\n', 0, text.index(START)) + 1
        b = text.index(END) + len(END)
        indent = text[a:text.index(START)]
        fresh = text[:a] + block(indent) + text[b:]
        if page in ACCENT_PAGES:
            if ACCENTS_START not in fresh or ACCENTS_END not in fresh:
                sys.exit('colours.py: %s has no accents block (the two marker comments inside its <style>)' % page)
            a = fresh.rfind('\n', 0, fresh.index(ACCENTS_START)) + 1
            b = fresh.index(ACCENTS_END) + len(ACCENTS_END)
            fresh = fresh[:a] + accents_block(indent) + fresh[b:]
        if fresh != text:
            path.write_bytes(fresh.replace('\n', nl).encode('utf-8'))
            changed += 1
        print(('written  ' if fresh != text else 'same     ') + page)
    print('COLOURS OK: %d page(s) written, %d already right' % (changed, len(PAGES) - changed))


if __name__ == '__main__':
    main()
