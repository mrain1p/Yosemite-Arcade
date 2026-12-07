// Touch rules for a controller face (pad_<Family>.html + pad_<Family>.json), one copy for every place a face is
// played by finger: the phone page (phone.html, on the TV's Wi-Fi or the server) and the app's own game screen on a
// phone or tablet (touchpad.html). Each place draws the face and says where its touches go (opts.out()).
//
// Every control's touch area is larger than its drawing; a thumb that slides from one button onto another moves the
// press there (never onto Home); sticks centre where the thumb lands; the D-pad takes diagonals and sliding; a short
// vibration on every press. Gamepad indices: 0 south, 1 east, 2 west, 3 north, 4/5 LB/RB, 6/7 LT/RT, 8 select,
// 9 start, 10/11 stick clicks, 12-15 d-pad, 16 home (the app's game menu, never the game's), 17 extra; axes 0/1 left,
// 2/3 right.
//
// opts: surface (the element that takes the pointers), stage (the element the face is drawn into),
// out() -> {button(i, v), axis(i, v), key(name, v), mouse(dx, dy), mouseMask(m)} or null, buzz(ms),
// skip(target) -> true for a pointer that is not the face's (a bar or menu over it).
(function () {
  window.PadTouch = function (opts) {
    var pad = null, scale = 1, offX = 0, offY = 0, pointers = {}, held = {}, digi = {}, mouseMask = 0, mouseRest = [0, 0];
    var buttons = {}, axes = [0, 0, 0, 0];

    function out() { return opts.out(); }
    function buzz(ms) { if (opts.buzz) opts.buzz(ms); }
    function btn(i, v) { if (buttons[i] === v) return; buttons[i] = v; var o = out(); if (o) o.button(i, v); }
    function axis(i, v) { v = Math.round(v * 100) / 100; if (axes[i] === v) return; axes[i] = v; var o = out(); if (o) o.axis(i, v); }

    // ---- hit testing in design pixels (the face's own units) ----
    function rect(c, w, h, x, y, grow) {
      var ax = Math.abs(x - c.x) / (w / 2 + grow), ay = Math.abs(y - c.y) / (h / 2 + grow), m = Math.max(ax, ay);
      return m <= 1 ? m : null;
    }
    function score(c, x, y) {
      var d;
      switch (c.t) {
        case 'btn':
          if (c.shape === 'pad') return rect(c, c.d, c.h, x, y, 8);
          d = Math.hypot(x - c.x, y - c.y) / (Math.max(c.d, c.h) / 2 + 10); return d <= 1 ? d : null;
        case 'pill': case 'key': case 'shoulder': return rect(c, c.w, c.h, x, y, 8);
        case 'trackpad': return rect(c, c.w, c.h, x, y, 0);
        case 'dpad': d = Math.hypot(x - c.x, y - c.y) / (c.s / 2 + 14); return d <= 1 ? d : null;
        case 'kidney':
          var r = Math.hypot(x - c.cx, y - c.cy), a = Math.atan2(y - c.cy, x - c.cx) * 180 / Math.PI, da = Math.abs(((a - c.mid) % 360 + 540) % 360 - 180);
          if (Math.abs(r - c.r) <= c.w / 2 + 8 && da <= c.span / 2 + 12) return Math.abs(r - c.r) / (c.w / 2 + 8);
          return null;
        case 'stick': d = Math.hypot(x - c.x, y - c.y) / (c.B / 2 + 44); return d <= 1 ? d : null;
      }
      return null;
    }
    function hit(x, y, noSticks) {
      var best = null, bs = 9;
      pad.controls.forEach(function (c) {
        if (c.t === 'stick') return;
        var s = score(c, x, y); if (s !== null && s < bs) { bs = s; best = c; }
      });
      if (best || noSticks) return best;
      pad.controls.forEach(function (c) {
        if (c.t !== 'stick') return;
        var s = score(c, x, y); if (s !== null && s < bs) { bs = s; best = c; }
      });
      return best;
    }

    // ---- what a control sends ----
    function act(idx, v) {
      if (typeof idx === 'number') return btn(idx, v);
      if (idx.indexOf('key:') === 0) { var o = out(); return o && o.key(idx.slice(4), v); }
      if (idx.indexOf('mouse:') === 0) return mouseBtn(+idx.slice(6), v);
      if (idx[0] === 'a') {                       // a stick direction as a button: 'a3-', 'a2+'
        var ax = +idx[1], sg = idx[2] === '-' ? 'n' : 'p';
        digi[ax] = digi[ax] || { n: 0, p: 0 }; digi[ax][sg] = v ? 1 : 0;
        axis(ax, digi[ax].p - digi[ax].n);
      }
    }
    function visual(c, on) {
      var el = pad.el.querySelector('[data-c="' + c.n + '"]');
      if (c.t === 'kidney') el = pad.el.querySelector('[data-kid="' + c.n + '"]');
      if (el) el.classList.toggle('on', !!on);
    }
    function press(c, v) {
      var n = (held[c.n] || 0) + (v ? 1 : -1);
      if (n < 0) n = 0;
      held[c.n] = n;
      if (v && n === 1) { act(c.idx, 1); visual(c, 1); buzz(12); }
      if (!v && n === 0) { act(c.idx, 0); visual(c, 0); }
    }
    function tap(idx) { act(idx, 1); buzz(12); setTimeout(function () { act(idx, 0); }, 90); }

    var DIRS = [[15], [15, 13], [13], [13, 14], [14], [14, 12], [12], [12, 15]];   // right, down-right, ... (8 sectors)
    function dirsOf(dx, dy, dead) {
      if (Math.hypot(dx, dy) < dead) return [];
      var a = Math.atan2(dy, dx), k = Math.round(a / (Math.PI / 4));
      return DIRS[(k + 8) % 8];
    }
    function dpadSet(st, c, dirs) {
      var old = st.dirs || [], map = { 12: 0, 13: 1, 14: 2, 15: 3 }, idx = c.idx || [12, 13, 14, 15];
      [12, 13, 14, 15].forEach(function (d) {
        var was = old.indexOf(d) >= 0, now = dirs.indexOf(d) >= 0;
        if (was !== now) act(idx[map[d]], now ? 1 : 0);
      });
      if (dirs.length && dirs.join() !== old.join()) buzz(10);
      st.dirs = dirs;
      var el = pad.el.querySelector('[data-dpad="' + c.n + '"]') || pad.el.querySelector('[data-cap="' + c.n + '"]');
      if (el && c.t === 'dpad') {
        var tx = (dirs.indexOf(15) >= 0) - (dirs.indexOf(14) >= 0), ty = (dirs.indexOf(13) >= 0) - (dirs.indexOf(12) >= 0);
        el.style.transform = dirs.length ? 'translate(' + tx * 2 + 'px,' + ty * 2 + 'px)' : '';
        el.style.filter = dirs.length ? 'brightness(.9) drop-shadow(0 3px 4px rgba(0,0,0,.35))' : '';
      }
    }
    function stickMove(st, p) {
      var c = st.c, R = c.B * 0.30, dx = p.x - st.ox, dy = p.y - st.oy, m = Math.hypot(dx, dy) / R, nx = dx / R, ny = dy / R;
      if (m > 1) { nx /= m; ny /= m; m = 1; }
      var caps = pad.el.querySelectorAll('[data-cap="' + c.n + '"]'), tr = c.B * 0.12;
      Array.prototype.forEach.call(caps, function (e) { e.style.transform = 'translate(' + (nx * tr) + 'px,' + (ny * tr) + 'px)'; });
      if (c.digital) return dpadSet(st, c, dirsOf(nx, ny, 0.35));
      var k = m < 0.12 ? 0 : (m - 0.12) / 0.88 / (m || 1);    // dead zone in the middle
      axis(c.axes[0], nx * k); axis(c.axes[1], ny * k);
    }
    function stickRelease(st) {
      var c = st.c, caps = pad.el.querySelectorAll('[data-cap="' + c.n + '"]');
      Array.prototype.forEach.call(caps, function (e) { e.style.transform = ''; });
      if (c.digital) dpadSet(st, c, []); else { axis(c.axes[0], 0); axis(c.axes[1], 0); }
    }
    function mouseMove(dx, dy) {
      mouseRest[0] += dx; mouseRest[1] += dy;
      var ix = Math.trunc(mouseRest[0]), iy = Math.trunc(mouseRest[1]);
      if (!ix && !iy) return;
      mouseRest[0] -= ix; mouseRest[1] -= iy;
      var o = out(); if (o) o.mouse(ix, iy);
    }
    function mouseBtn(n, v) {
      var bit = n === 1 ? 1 : n === 2 ? 2 : n === 4 ? 8 : n === 5 ? 16 : 4;   // 4 / 5 = wheel up / down
      mouseMask = v ? (mouseMask | bit) : (mouseMask & ~bit);
      var o = out(); if (o) o.mouseMask(mouseMask);
    }

    // ---- pointers ----
    function design(e) { return { x: (e.clientX - offX) / scale, y: (e.clientY - offY) / scale }; }
    function onDown(e) {
      if (!pad || (opts.skip && opts.skip(e.target))) return;
      e.preventDefault();
      var p = design(e), c = hit(p.x, p.y);
      if (!c) return;
      try { opts.surface.setPointerCapture(e.pointerId); } catch (x) { }
      var st = { c: c, ox: p.x, oy: p.y, lx: p.x, ly: p.y, t: Date.now(), moved: 0 };
      pointers[e.pointerId] = st;
      if (c.t === 'stick') { if (c.digital) { st.ox = c.x; st.oy = c.y; } stickMove(st, p); buzz(8); }
      else if (c.t === 'dpad') dpadSet(st, c, dirsOf(p.x - c.x, p.y - c.y, c.s * 0.11));
      else if (c.t !== 'trackpad') press(c, 1);
    }
    function onMove(e) {
      var st = pointers[e.pointerId]; if (!st) return;
      e.preventDefault();
      var p = design(e), c = st.c;
      st.moved = Math.max(st.moved, Math.hypot(p.x - st.ox, p.y - st.oy));
      if (c.t === 'stick') stickMove(st, p);
      else if (c.t === 'dpad') dpadSet(st, c, dirsOf(p.x - c.x, p.y - c.y, c.s * 0.11));
      else if (c.t === 'trackpad') { mouseMove((p.x - st.lx) * 2.2, (p.y - st.ly) * 2.2); st.lx = p.x; st.ly = p.y; }
      else {
        var h = hit(p.x, p.y, true);
        // slide onto a neighbour; never onto Home (16 opens the game menu: only a fresh touch-down presses it)
        if (h && h !== c && h.t !== 'dpad' && h.t !== 'trackpad' && h.idx !== 16) { press(c, 0); st.c = h; press(h, 1); }
      }
    }
    // A thumb lifted: a quick touch on a stick is its click, on the trackpad a mouse click. Taps: false when the
    // release is forced (Home, the page hidden, a new face): letting go then never clicks anything.
    function end(id, taps) {
      var st = pointers[id]; if (!st) return;
      delete pointers[id];
      var c = st.c, quick = taps && Date.now() - st.t < 220;
      if (c.t === 'stick') { stickRelease(st); if (c.click != null && quick && st.moved < 8) tap(c.click); }
      else if (c.t === 'dpad') dpadSet(st, c, []);
      else if (c.t === 'trackpad') { if (quick && st.moved < 6) { mouseBtn(1, 1); setTimeout(function () { mouseBtn(1, 0); }, 60); } }
      else press(c, 0);
    }
    function onUp(e) { end(e.pointerId, true); }
    function releaseAll() {
      Object.keys(pointers).forEach(function (id) { end(id, false); });
      pointers = {};
      if (pad) pad.controls.forEach(function (c) { if (held[c.n]) { held[c.n] = 1; press(c, 0); } });
      held = {};
    }
    var s = opts.surface;
    s.addEventListener('pointerdown', onDown);
    s.addEventListener('pointermove', onMove);
    s.addEventListener('pointerup', onUp);
    s.addEventListener('pointercancel', function (e) { end(e.pointerId, false); }); // taken away, not lifted: no click
    document.addEventListener('visibilitychange', function () { if (document.hidden) releaseAll(); });

    return {
      /** Draws the face (its html) into the stage and takes its touch map; returns the map (name, shell, controls). */
      load: function (html, map) {
        releaseAll();
        opts.stage.innerHTML = html;
        pad = map; pad.el = opts.stage;
        pad.controls.forEach(function (c) { c.x0 = c.x; if (c.cx != null) c.cx0 = c.cx; });
        return pad;
      },
      /**
       * Where the face is on the surface: design px * scale + (offX, offY). On a screen wider than an upright face
       * (tr > 0), the right hand's pieces sit tr design px further right and the middle ones tc (side "r" / "c").
       */
      frame: function (sc, ox, oy, tr, tc) {
        scale = sc; offX = ox; offY = oy;
        if (!pad) return;
        pad.controls.forEach(function (c) {
          var d = c.side === 'r' ? (tr || 0) : c.side === 'c' ? (tc || 0) : 0;
          c.x = c.x0 + d;
          if (c.cx0 != null) c.cx = c.cx0 + d;
        });
      },
      releaseAll: releaseAll,
      /** The control a touch at (x, y) in design px would press, or null (what the page lays over the face keeps off it). */
      at: function (x, y) { return pad ? hit(x, y) : null; },
      /** A new seat: what was sent before counts for nothing there. */
      forget: function () { buttons = {}; axes = [0, 0, 0, 0]; },
      isDown: function (i) { return !!buttons[i]; },
      get pad() { return pad; }
    };
  };
})();
