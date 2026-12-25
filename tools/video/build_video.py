#!/usr/bin/env python3
"""Makes tools/video/video.html, the animated page the video is recorded from, out of storyboard.html.

    python tools/video/build_video.py        then        node tools/video/render.mjs

Every frame of the storyboard becomes one shot, 1920 x 1080, in the storyboard's own styles, so what was approved
there is what moves here. The page has no clock of its own: seek(t) draws second t, and render.mjs steps through
it frame by frame, so the video is the same on every run.
"""
import json, os, re

HERE = os.path.dirname(os.path.abspath(__file__))
s = open(os.path.join(HERE, 'storyboard.html'), encoding='utf-8').read()
style = re.search(r'<style>(.*?)</style>', s, re.S).group(1)
logo = re.search(r'<svg[^>]*style="position:absolute[^>]*>.*?</svg>', s, re.S)
logo = logo.group(0) if logo else re.search(r'(<svg[^>]*>\s*<symbol id="logo".*?</svg>)', s, re.S).group(1)
frames = re.findall(r'<div class="frame">(.*?)</div>\s*<figcaption>.*?<span class="n">(\w+)</span>', s, re.S)
assert len(frames) == 14, len(frames)

# when each shot starts (seconds); the last number is the end
CUTS = {'1a': 0, '1b': 2.2, '2a': 5, '2b': 8.7, '3a': 12, '3b': 16, '4a': 20, '4b': 25.5, '5a': 30, '5b': 34,
        '6a': 38, '6b': 41.5, '7a': 45, '7b': 47.3}
END = 50
assert [n for _, n in frames] == list(CUTS)

shots = ''.join('<div class="frame shotv" data-n="%s">%s</div>\n' % (n, h.replace('../../docs/img/', '../../docs/img/')) for h, n in frames)
page = '''<!doctype html>
<html lang="en"><head><meta charset="utf-8"><title>Yosemite Arcade video (recorded by render.mjs)</title>
<!-- Made by build_video.py from storyboard.html. Change those, not this file. -->
<style>%s
  html, body { margin: 0; background: #0B0612; overflow: hidden; }
  #film { position: relative; width: 1920px; height: 1080px; overflow: hidden; background: #0B0612; }
  #film .shotv { position: absolute; inset: 0; width: 1920px; height: 1080px; aspect-ratio: auto; border: 0; border-radius: 0; opacity: 0; }
  #film .net path { stroke-dasharray: 1; }
</style></head><body>
%s
<div id="film">
%s</div>
<script>
var CUTS = %s, END = %d, FADE = 0.4;
var names = Object.keys(CUTS), shots = {};
document.querySelectorAll('.shotv').forEach(function (el) { shots[el.dataset.n] = el; });
document.querySelectorAll('.net path').forEach(function (p) { p.setAttribute('pathLength', '1'); });
function clamp(x) { return Math.max(0, Math.min(1, x)); }
function ease(x) { x = clamp(x); return 1 - Math.pow(1 - x, 3); }
function back(x) { x = clamp(x); var c = 1.9; return 1 + (c + 1) * Math.pow(x - 1, 3) + c * Math.pow(x - 1, 2); }
// what moves in a shot: [selector, first start (s into the shot), kind, gap between one and the next, how long]
var RISE = [['.hl', 0.15, 'rise', 0, 0.7], ['.sub', 0.5, 'rise', 0, 0.7]];
var MOVES = {
  '1a': [['.seat', 0.15, 'drop', 0.32, 0.55]],
  '1b': [['.full', 0, 'push', 0, 2.8]],
  '2a': RISE.concat([['.stage > *', 0.75, 'screen', 0, 0.9]]),
  '2b': RISE.concat([['.stage > *', 0.75, 'screen', 0, 0.9]]),
  '3a': RISE.concat([['.qrbox', 0.8, 'rise', 0, 0.6], ['.phone', 1.1, 'rise', 0, 0.6], ['.beam', 1.7, 'grow', 0, 0.8], ['.phone .seat', 2.4, 'pop', 0, 0.5]]),
  '3b': RISE.concat([['.stage > *', 0.75, 'screen', 0, 0.9]]),
  '4a': RISE.concat([['.net > g:nth-of-type(2)', 0.8, 'fade', 0, 0.5],
                     ['.net > g:first-of-type path:nth-child(1)', 1.4, 'draw', 0, 0.8], ['.net > g:nth-of-type(3)', 2.0, 'fade', 0, 0.5],
                     ['.net > g:first-of-type path:nth-child(2)', 2.5, 'draw', 0, 0.8], ['.net > g:nth-of-type(4)', 3.1, 'fade', 0, 0.5],
                     ['.net > g:first-of-type path:nth-child(3)', 3.6, 'draw', 0, 0.7], ['.net > g:nth-of-type(5)', 4.1, 'fade', 0, 0.5]]),
  '4b': RISE.concat([['.home', 0.8, 'rise', 0.35, 0.7], ['.wire', 1.7, 'grow', 0, 0.7], ['.home .seat', 2.1, 'pop', 0.4, 0.5]]),
  '5a': RISE.concat([['.stage > *', 0.75, 'screen', 0, 0.9]]),
  '5b': RISE.concat([['.stage > *', 0.75, 'screen', 0, 0.9]]),
  '6a': RISE.concat([['.stage > *', 0.75, 'screen', 0, 0.9]]),
  '6b': RISE.concat([['.stage > *', 0.75, 'screen', 0, 0.9]]),
  '7a': RISE.concat([['.row5 img', 0.6, 'rise', 0.12, 0.6]]),
  '7b': [['.lock > *', 0.25, 'rise', 0.22, 0.7]]
};
var plan = [];
names.forEach(function (n, i) {
  var start = CUTS[n], end = i + 1 < names.length ? CUTS[names[i + 1]] : END;
  var parts = [];
  (MOVES[n] || []).forEach(function (m) {
    Array.prototype.forEach.call(shots[n].querySelectorAll(m[0]), function (el, k) { parts.push({ el: el, at: m[1] + k * m[3], kind: m[2], len: m[4] }); });
  });
  plan.push({ el: shots[n], start: start, end: end, parts: parts, first: i === 0, last: i + 1 === names.length });
});
function seek(t) {
  plan.forEach(function (s) {
    var on = t >= s.start - 0.001 && t < s.end + FADE;
    var o = (s.first ? 1 : clamp((t - s.start) / FADE)) * (s.last ? 1 : 1 - clamp((t - s.end) / FADE));
    s.el.style.opacity = on ? o : 0;
    s.el.style.zIndex = on ? Math.round(s.start * 10) : 0;
    if (!on) return;
    var local = t - s.start, dur = s.end - s.start;
    s.el.querySelectorAll('.floor').forEach(function (f) { f.style.backgroundPosition = '0 ' + (t * 26) + 'px, 0 0'; });
    s.parts.forEach(function (p) {
      var x = (local - p.at) / p.len, e = ease(x), st = p.el.style;
      if (p.kind === 'rise') { st.opacity = e; st.transform = 'translateY(' + ((1 - e) * 34) + 'px)'; }
      else if (p.kind === 'fade') { st.opacity = e; }
      else if (p.kind === 'screen') { st.opacity = e; st.transform = 'translateY(' + ((1 - e) * 46) + 'px) scale(' + (0.955 + 0.045 * e + 0.035 * clamp(local / dur)) + ')'; }
      else if (p.kind === 'push') { st.transform = 'scale(' + (1.1 - 0.1 * ease(local / p.len)) + ')'; }
      else if (p.kind === 'pop') { st.opacity = clamp(x * 3); st.transform = 'scale(' + (0.3 + 0.7 * back(x)) + ')'; }
      else if (p.kind === 'drop') { st.opacity = clamp(x * 3); st.transform = 'translateY(' + ((1 - back(x)) * -150) + 'px)'; }
      else if (p.kind === 'grow') { st.transformOrigin = '0 50%%'; st.transform = 'scaleX(' + e + ')'; }
      else if (p.kind === 'draw') { st.opacity = x > 0 ? 1 : 0; st.strokeDashoffset = 1 - e; }
    });
  });
}
window.seek = seek; window.END = END;
seek(+(new URLSearchParams(location.search).get('t') || 0));
</script></body></html>
''' % (style, logo, shots, json.dumps(CUTS), END)
open(os.path.join(HERE, 'video.html'), 'w', encoding='utf-8', newline='\n').write(page)
print('video.html: %d shots, %d s' % (len(frames), END))
