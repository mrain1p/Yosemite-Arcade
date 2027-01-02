#!/usr/bin/env python3
"""Builds the guide (docs/guide/) from the README, one page per topic, with search.

    python tools/guide/build.py

Source: tools/guide/guide.md when it exists, else README.md. Every section of the source goes on exactly
one page: the build stops if a section is left out or placed twice, so nothing is lost and nothing is
doubled. The only lines not carried over are the README's own title, logo, badges and jump links (the
site's top bar and the guide's menu stand in for them); they are checked by content below.
docs/troubleshooting.md becomes a page of its own. No packages needed.
"""
import html, json, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = os.path.join(ROOT, 'tools', 'guide', 'guide.md')
if not os.path.exists(SRC):
    SRC = os.path.join(ROOT, 'README.md')
OUT = os.path.join(ROOT, 'docs', 'guide')
REPO = 'https://github.com/mrain1p/Yosemite-Arcade'

# page file, menu name, title, one line for the cards, the source sections on it (by heading anchor)
PAGES = [
    ('start', 'Start here', 'Start here', 'What the app is, and what you need before you install.', ['_top']),
    ('phones', 'Phones', 'Phones', 'A phone as a controller, as a handheld, and as the second screen of a DS.',
     ['phones', 'the-phone-or-tablet', 'consoles-with-an-on-screen-controller']),
    ('together', 'Parties', 'Parties and playing together', 'Invite people, fill four seats, talk and see each other.',
     ['parties-and-playing-together', 'friends-on-other-servers', 'playing-together-and-talking']),
    ('playing', 'Playing', 'Playing', 'Starting a game, the game menu, saves and what each console needs.', ['playing']),
    ('players', 'Four players', 'Four players on one TV', 'Controllers, phones and who sits where.',
     ['four-players-on-one-tv', 'controllers-and-players']),
    ('library', 'Library', 'Your library', 'Home, consoles, collections and search.', ['your-library']),
    ('profiles', 'Profiles', 'Profiles and sign-in', 'One RomM account per person, and switching on a shared TV.',
     ['profiles-and-sign-in']),
    ('latency', 'Latency', 'Latency', 'Measured delay per device, and how the app keeps it low.',
     ['latency', 'how-yosemite-arcade-cuts-delay', 'tried-and-dropped']),
    ('server', 'Your server', 'What your server needs', 'RomM, stream seats, the reverse proxy and the phone page.',
     ['what-you-need', 'the-server-step-by-step', 'what-streaming-needs', 'without-stream-seats',
      'the-phone-page-on-your-server', 'the-tv']),
    ('install', 'Install', 'Install and first launch', 'Google TV, Fire TV, phones, and the first five minutes.',
     ['install', 'google-tv-and-android-tv', 'fire-tv', 'android-phone-or-tablet',
      'if-google-play-protect-asks-about-it', 'from-a-computer', 'check-the-download-optional', 'first-launch']),
    ('good-to-know', 'Good to know', 'Good to know', 'Small things worth knowing, and the limits of the beta.',
     ['good-to-know', 'beta-known-limits']),
    ('safety', 'Safety & rights', 'Safety, privacy and rights', 'What the app can reach, what it keeps, and whose games these are.',
     ['safety-and-privacy', 'content-and-rights']),
    ('project', 'The project', 'The project', 'Report a problem, build it yourself, licence and support.',
     ['problems-and-ideas', 'build', 'made-with-ai', 'license', 'support']),
]
TROUBLE = ('troubleshooting', 'Troubleshooting', "When something doesn't work", 'By symptom: sign-in, games, controllers, playing together.')

# the README lines the site's own bar and menu replace (checked by content, so a new line is never dropped by accident)
REPLACED = [r'^# Yosemite Arcade$', r'^<img src="docs/img/yosemite-arcade\.png"', r'^\[!\[Latest release\]', r'^\[!\[Buy me a coffee']


def slug(text):
    t = re.sub(r'<[^>]+>', '', text).strip().lower()
    t = re.sub(r'[^\w\- ]', '', t)
    return t.replace(' ', '-')


def split_sections(lines):
    """[(anchor, level, heading, body lines)] cut at every H2 and H3; text before the first H2 is '_top'."""
    out, cur, fence = [], ['_top', 1, '', []], False
    for ln in lines:
        if ln.startswith('```'):
            fence = not fence
        m = None if fence else re.match(r'^(##|###) (.+)$', ln)
        if m:
            out.append(tuple(cur))
            cur = [slug(m.group(2)), len(m.group(1)), m.group(2), []]
        else:
            cur[3].append(ln)
    out.append(tuple(cur))
    return out


# ---------- markdown to HTML (the subset the README and troubleshooting.md use) ----------
class Ctx:
    def __init__(self, page, anchors, base_dir=''):
        self.page, self.anchors, self.base_dir = page, anchors, base_dir

    def url(self, u):
        if re.match(r'^(https?:|mailto:)', u):
            if u.rstrip('/') == 'https://mrain1p.github.io/Yosemite-Arcade/controllers':
                return '../controllers/index.html'
            return u
        if u.startswith('#'):
            a = u[1:]
            if a not in self.anchors:
                raise SystemExit('link to a heading that does not exist: ' + u)
            return u if self.anchors[a] == self.page else self.anchors[a] + '.html' + u
        if u.startswith('../../'):                      # GitHub's own pages: releases, issues
            return REPO + '/' + u[6:]
        path, _, frag = u.partition('#')
        path = os.path.normpath(os.path.join(self.base_dir, path)).replace('\\', '/')
        if path == 'README.md':
            if frag not in self.anchors:
                raise SystemExit('link to a README heading that does not exist: ' + u)
            return self.anchors[frag] + '.html#' + frag
        if path == 'docs/troubleshooting.md':
            return 'troubleshooting.html' + ('#' + frag if frag else '')
        if path.startswith('docs/img/'):
            return '../' + path[5:]
        if not os.path.exists(os.path.join(ROOT, path)):
            raise SystemExit('link to a file that does not exist: ' + u)
        return REPO + '/blob/main/' + path + ('#' + frag if frag else '')

    def inline(self, s):
        keep = []

        def stash(h):
            keep.append(h)
            return '\x00%d\x00' % (len(keep) - 1)
        s = re.sub(r'`([^`]+)`', lambda m: stash('<code>%s</code>' % html.escape(m.group(1), False)), s)
        s = re.sub(r'<(?![a-zA-Z/!])', '&lt;', s)
        s = re.sub(r'(<(?:img|a)\b[^>]*?\b(?:src|href)=")([^"]+)(")', lambda m: m.group(1) + self.url(html.unescape(m.group(2))) + m.group(3), s)
        s = re.sub(r'!\[([^\]]*)\]\(([^)\s]+)\)', lambda m: stash('<img src="%s" alt="%s">' % (html.escape(self.url(m.group(2))), html.escape(m.group(1)))), s)
        s = re.sub(r'\[([^\]]+)\]\(([^)\s]+)\)', lambda m: '<a href="%s">%s</a>' % (html.escape(self.url(m.group(2))), m.group(1)), s)
        s = re.sub(r'\*\*(.+?)\*\*', r'<strong>\1</strong>', s)
        s = re.sub(r'(?<![\w*])\*([^*\s][^*]*?)\*(?![\w*])', r'<em>\1</em>', s)
        return re.sub('\x00(\\d+)\x00', lambda m: keep[int(m.group(1))], s)

    def blocks(self, lines, shift=0, first_heading_id=None):
        out, i, n = [], 0, len(lines)
        while i < n:
            ln = lines[i]
            if not ln.strip():
                i += 1
            elif ln.startswith('```'):
                j = i + 1
                while j < n and not lines[j].startswith('```'):
                    j += 1
                out.append('<pre><code>%s</code></pre>' % html.escape('\n'.join(lines[i + 1:j]), False))
                i = j + 1
            elif re.match(r'^#{1,6} ', ln):
                m = re.match(r'^(#+) (.+)$', ln)
                lvl = min(6, max(2, len(m.group(1)) + shift))
                out.append('<h%d id="%s">%s</h%d>' % (lvl, slug(m.group(2)), self.inline(m.group(2)), lvl))
                i += 1
            elif ln.startswith('>'):
                j = i
                while j < n and lines[j].startswith('>'):
                    j += 1
                inner = [re.sub(r'^> ?', '', x) for x in lines[i:j]]
                out.append('<div class="note">%s</div>' % self.blocks(inner, shift))
                i = j
            elif ln.lstrip().startswith('|'):
                j = i
                while j < n and lines[j].lstrip().startswith('|'):
                    j += 1
                out.append(self.table(lines[i:j]))
                i = j
            elif re.match(r'^(- |\d+\. )', ln):
                ordered = ln[0] != '-'
                items = []
                while i < n and re.match(r'^(\d+\. )', lines[i]) if ordered else i < n and lines[i].startswith('- '):
                    m = re.match(r'^(- |\d+\. )', lines[i])
                    pad = len(m.group(1))
                    item, i = [lines[i][pad:]], i + 1
                    while i < n:
                        if lines[i].startswith(' ' * 2) and lines[i].strip():
                            item.append(re.sub(r'^ {1,%d}' % pad, '', lines[i]))
                        elif not lines[i].strip() and i + 1 < n and lines[i + 1].startswith('  ') and lines[i + 1].strip():
                            item.append('')
                        else:
                            break
                        i += 1
                    h = self.blocks(item, shift)
                    if h.count('<p>') == 1 and h.startswith('<p>') and h.endswith('</p>'):
                        h = h[3:-4]
                    items.append('<li>%s</li>' % h)
                    k = i
                    while k < n and not lines[k].strip():
                        k += 1
                    if k < n and (re.match(r'^\d+\. ', lines[k]) if ordered else lines[k].startswith('- ')):
                        i = k
                out.append('<%s>%s</%s>' % ('ol' if ordered else 'ul', ''.join(items), 'ol' if ordered else 'ul'))
            elif re.match(r'^<(p|div)\b', ln.strip()):
                tag = re.match(r'^<(\w+)', ln.strip()).group(1)
                j = i
                while j < n and '</%s>' % tag not in lines[j]:
                    j += 1
                raw = ' '.join(x.strip() for x in lines[i:j + 1])
                raw = re.sub(r'^<p\b[^>]*>', '<p class="pics">', raw) if '<img' in raw else raw
                out.append(self.inline(raw))
                i = j + 1
            else:
                j = i
                while j < n and lines[j].strip() and not re.match(r'^(```|#{1,6} |>|- |\d+\. |\s*\||<(p|div)\b)', lines[j]):
                    j += 1
                j = max(j, i + 1)
                text = self.inline(' '.join(x.strip() for x in lines[i:j]))
                if re.match(r'^<img [^>]*>$', text):
                    out.append('<p class="pics">%s</p>' % text)
                elif text.startswith('<sub>') and text.endswith('</sub>'):
                    out.append('<p class="cap">%s</p>' % text[5:-6])
                else:
                    out.append('<p>%s</p>' % text)
                i = j
        return '\n'.join(out)

    def table(self, rows):
        cells = [[c.strip() for c in re.split(r'(?<!\\)\|', r.strip().strip('|'))] for r in rows]
        head, body = cells[0], cells[2:]
        h = '<div class="tablewrap"><table><thead><tr>%s</tr></thead><tbody>' % ''.join('<th>%s</th>' % self.inline(c) for c in head)
        for r in body:
            h += '<tr>%s</tr>' % ''.join('<td>%s</td>' % self.inline(c) for c in r)
        return h + '</tbody></table></div>'


def plain(h):
    return re.sub(r'\s+', ' ', html.unescape(re.sub(r'<[^>]+>', ' ', h))).strip()


# ---------- the pages ----------
def site_parts():
    """The logo and favicon come from the site's own front page, so the guide never drifts from it."""
    s = open(os.path.join(ROOT, 'docs', 'index.html'), encoding='utf-8').read()
    logo = re.search(r'<a class="brand"[^>]*>\s*(<svg.*?</svg>)', s, re.S).group(1)
    return logo


def shell(page, title, desc, body, menu, logo, prev_next=''):
    nav = ''.join('<a href="%s.html"%s>%s</a>' % (p, ' class="on" aria-current="page"' if p == page else '', html.escape(m)) for p, m in menu)
    return '''<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>%s · Yosemite Arcade guide</title>
<meta name="description" content="%s">
<link rel="icon" type="image/png" href="../img/favicon.png">
<link rel="stylesheet" href="guide.css">
</head>
<body>
<!-- Made by tools/guide/build.py from the guide's source. Change the source, not this file. -->
<header class="top">
  <div class="wrap">
    <a class="brand" href="../index.html" aria-label="Yosemite Arcade, home">%s<span>Yosemite Arcade</span></a>
    <nav class="toc" aria-label="Site">
      <a href="../index.html">Home</a>
      <a href="index.html" class="on">Guide</a>
      <a href="../controllers/index.html">Controllers</a>
    </nav>
    <form class="find" role="search" action="index.html"><input type="search" name="q" placeholder="Search the guide" aria-label="Search the guide"></form>
    <a class="btn primary small" href="%s/releases/latest">Download</a>
  </div>
</header>
<div class="wrap shell">
  <nav class="menu" aria-label="Guide pages">%s</nav>
  <main>
%s
%s
  </main>
</div>
<footer>
  <div class="wrap">
    <div>Yosemite Arcade · free and open source (GPL 3.0) · collects nothing, sends nothing to its developer.<br>
      Console and game names are trademarks of their owners. Not affiliated with RomM or any console or game maker.</div>
    <nav>
      <a href="%s">GitHub</a>
      <a href="../controllers/index.html">Every controller</a>
      <a href="%s/blob/main/CHANGELOG.md">What's new</a>
      <a href="%s/blob/main/PRIVACY.md">Privacy</a>
      <a href="%s/issues/new/choose">Report a problem</a>
    </nav>
  </div>
</footer>
<script src="search-index.js"></script>
<script src="search.js"></script>
</body>
</html>
''' % (html.escape(title), html.escape(desc), logo, REPO, nav, body, prev_next, REPO, REPO, REPO, REPO)


def main():
    lines = open(SRC, encoding='utf-8').read().split('\n')
    secs = split_sections(lines)
    by = {}
    for s in secs:
        if s[0] in by:
            raise SystemExit('two sections share the heading anchor "%s"' % s[0])
        by[s[0]] = s

    # every section on exactly one page
    placed = [a for p in PAGES for a in p[4]]
    dup = sorted({a for a in placed if placed.count(a) > 1})
    unknown = [a for a in placed if a not in by]
    empty = [a for a, s in by.items() if not ''.join(s[3]).strip()]
    missing = [a for a in by if a not in placed and a not in empty]
    if dup or unknown or missing:
        raise SystemExit('guide map is off. placed twice: %s; not in the source: %s; not on any page: %s' % (dup, unknown, missing))

    # the top of the README: only the listed lines and its jump links are replaced by the site's own
    top, kept, dropped = by['_top'][3], [], []
    i = 0
    while i < len(top):
        ln = top[i]
        if any(re.match(p, ln) for p in REPLACED):
            dropped.append(ln)
        elif ln.startswith('<p align="center">'):
            j = i
            while '</p>' not in top[j]:
                j += 1
            block = top[i:j + 1]
            if not all(re.search(r'href="#', x) or x.strip() in ('<p align="center">', '</p>', '<br>') for x in block):
                raise SystemExit('the centred block at the top of the README is no longer only jump links')
            dropped += block
            i = j
        else:
            kept.append(ln)
        i += 1
    if len([d for d in dropped if any(re.match(p, d) for p in REPLACED)]) != len(REPLACED):
        raise SystemExit('the README top no longer has the title, logo and two badges the guide replaces')
    by['_top'] = ('_top', 1, '', kept)

    # where every heading lives, for links between pages
    anchors = {}
    for p in PAGES:
        for a in p[4]:
            anchors[a] = p[0]
            for ln in by[a][3]:
                m = re.match(r'^#### (.+)$', ln)
                if m:
                    anchors[slug(m.group(1))] = p[0]
    order = [s[0] for s in secs]
    for a in empty:                                   # a heading with nothing under it points at its first child
        nxt = order[order.index(a) + 1]
        anchors[a] = anchors[nxt]

    tlines = open(os.path.join(ROOT, 'docs', 'troubleshooting.md'), encoding='utf-8').read().split('\n')
    tsecs = split_sections(tlines)
    tanchors = dict(anchors)
    tanchors.update({s[0]: TROUBLE[0] for s in tsecs[1:]})    # its own headings win on its own page

    os.makedirs(OUT, exist_ok=True)
    logo = site_parts()
    menu = [(p[0], p[1]) for p in PAGES] + [(TROUBLE[0], TROUBLE[1])]
    allp = [(p[0], p[1], p[2], p[3]) for p in PAGES] + [TROUBLE]
    index, words = [], 0

    def add_index(page, ptitle, body):
        parts = re.split(r'(<h[2-4] id="[^"]*">.*?</h[2-4]>)', body)
        head, anchor = ptitle, ''
        for part in parts:
            m = re.match(r'<h[2-4] id="([^"]*)">(.*?)</h[2-4]>', part)
            if m:
                anchor, head = m.group(1), plain(m.group(2))
            elif plain(part):
                index.append({'p': page, 't': ptitle, 'h': head, 'a': anchor, 'x': plain(part)})

    def pager(k):
        a = '<a class="prev" href="%s.html"><small>Before</small>%s</a>' % (allp[k - 1][0], html.escape(allp[k - 1][2])) if k else '<span></span>'
        b = '<a class="next" href="%s.html"><small>Next</small>%s</a>' % (allp[k + 1][0], html.escape(allp[k + 1][2])) if k + 1 < len(allp) else '<span></span>'
        return '<nav class="pager" aria-label="Before and next">%s%s</nav>' % (a, b)

    for k, (page, mname, title, desc, keys) in enumerate(PAGES):
        ctx, body, lead_on_page = Ctx(page, anchors), [], set()
        for n, a in enumerate(keys):
            _, lvl, heading, text = by[a]
            if a == '_top':
                body.append(ctx.blocks(text))
                continue
            if lvl == 2:
                lead_on_page.add(a)
            # a sub-section stays one step under its parent when the parent is on this page, else it moves up one
            parent = next((s[0] for s in reversed(secs[:order.index(a)]) if s[1] == 2), None) if lvl == 3 else None
            shift = 0 if (lvl == 2 or parent in lead_on_page) else -1
            if n == 0 and plain(ctx.inline(heading)).lower() == title.lower():
                body.append('<span id="%s"></span>' % a)        # the page title already says it
            else:
                h = lvl + shift
                body.append('<h%d id="%s">%s</h%d>' % (h, a, ctx.inline(heading), h))
            body.append(ctx.blocks(text, shift))
        b = '<h1>%s</h1>\n' % html.escape(title) + '\n'.join(body)
        add_index(page, title, b)
        words += len(plain(b).split())
        open(os.path.join(OUT, page + '.html'), 'w', encoding='utf-8', newline='\n').write(shell(page, title, desc, b, menu, logo, pager(k)))

    ctx = Ctx(TROUBLE[0], tanchors, 'docs')
    b = '<h1>%s</h1>\n' % html.escape(TROUBLE[2]) + ctx.blocks([x for x in tlines if not x.startswith('# ')])
    add_index(TROUBLE[0], TROUBLE[2], b)
    open(os.path.join(OUT, TROUBLE[0] + '.html'), 'w', encoding='utf-8', newline='\n').write(
        shell(TROUBLE[0], TROUBLE[2], TROUBLE[3], b, menu, logo, pager(len(allp) - 1)))

    cards = ''.join('<a class="card" href="%s.html"><b>%s</b><span>%s</span></a>' % (p[0], html.escape(p[2]), html.escape(p[3])) for p in allp)
    home = '''<h1>Guide</h1>
<p class="lead">Everything about setting up and using Yosemite Arcade, one page per topic.</p>
<form class="bigfind" role="search" onsubmit="return false"><input id="q" type="search" placeholder="Search the guide: Fire TV, stream seats, second screen…" aria-label="Search the guide" autocomplete="off"></form>
<div id="results" aria-live="polite"></div>
<div class="cards" id="cards">%s</div>''' % cards
    open(os.path.join(OUT, 'index.html'), 'w', encoding='utf-8', newline='\n').write(
        shell('index', 'Guide', 'The Yosemite Arcade guide: set-up, phones, parties, playing, and what to do when something does not work.', home, menu, logo))
    open(os.path.join(OUT, 'search-index.js'), 'w', encoding='utf-8', newline='\n').write(
        '/* Made by tools/guide/build.py. */\nwindow.GUIDE_INDEX=' + json.dumps(index, ensure_ascii=False, separators=(',', ':')) + ';\n')

    # nothing lost: every word of the source's kept text is in the pages
    src_words = sum(len(plain(Ctx('x', {k: 'x' for k in anchors}).blocks(by[a][3])).split()) for p in PAGES for a in p[4])
    out_words = sum(len(e['x'].split()) for e in index if e['p'] != TROUBLE[0])
    if out_words < src_words:
        raise SystemExit('words went missing: %d in the source sections, %d on the pages' % (src_words, out_words))
    print('guide: %d pages, %d sections placed once each, %d search entries, from %s' % (len(allp) + 1, len(placed), len(index), os.path.relpath(SRC, ROOT)))
    print('replaced by the site bar and menu: %d lines (title, logo, 2 badges, jump links)' % len(dropped))


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    main()
