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


def main():
    if '--print' in sys.argv:
        print(block())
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
        if fresh != text:
            path.write_bytes(fresh.replace('\n', nl).encode('utf-8'))
            changed += 1
        print(('written  ' if fresh != text else 'same     ') + page)
    print('COLOURS OK: %d page(s) written, %d already right' % (changed, len(PAGES) - changed))


if __name__ == '__main__':
    main()
