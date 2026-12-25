/* Guide search: every word typed must be in a section; headings count for more. No server, no tracking. */
(function () {
  var box = document.getElementById('q'), out = document.getElementById('results'), cards = document.getElementById('cards');
  if (!box || !window.GUIDE_INDEX) return;
  var idx = window.GUIDE_INDEX;
  function esc(s) { return s.replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
  function run() {
    var words = box.value.toLowerCase().split(/\s+/).filter(Boolean);
    if (!words.length) { out.innerHTML = ''; cards.hidden = false; return; }
    var hits = [];
    idx.forEach(function (e) {
      var head = (e.t + ' ' + e.h).toLowerCase(), text = e.x.toLowerCase(), score = 0;
      for (var i = 0; i < words.length; i++) {
        var w = words[i], inHead = head.indexOf(w) >= 0, n = text.split(w).length - 1;
        if (!inHead && !n) return;
        score += (inHead ? 20 : 0) + Math.min(n, 8);
      }
      hits.push({ e: e, score: score });
    });
    hits.sort(function (a, b) { return b.score - a.score; });
    cards.hidden = true;
    if (!hits.length) { out.innerHTML = '<p class="none">Nothing in the guide matches that. Try fewer or other words.</p>'; return; }
    out.innerHTML = '<p class="count">' + hits.length + (hits.length === 1 ? ' place' : ' places') + ' in the guide</p>' + hits.slice(0, 30).map(function (h) {
      var e = h.e, low = e.x.toLowerCase(), at = low.indexOf(words[0]);
      for (var i = 1; at < 0 && i < words.length; i++) at = low.indexOf(words[i]);
      var from = Math.max(0, at - 70), cut = (from ? '…' : '') + e.x.slice(from, from + 220) + (from + 220 < e.x.length ? '…' : '');
      var s = esc(cut);
      words.forEach(function (w) { s = s.replace(new RegExp('(' + w.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + ')', 'ig'), '<mark>$1</mark>'); });
      return '<a class="hit" href="' + e.p + '.html' + (e.a ? '#' + e.a : '') + '"><b>' + esc(e.h) + '</b>' +
        (e.h !== e.t ? '<small>' + esc(e.t) + '</small>' : '') + '<span>' + s + '</span></a>';
    }).join('');
  }
  var q = new URLSearchParams(location.search).get('q');
  if (q) box.value = q;
  box.addEventListener('input', run);
  run();
})();
