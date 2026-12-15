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
// A trackpad control with hold (the phone page's Touch): a finger kept still for 350 ms holds the left button until it
// lifts, so a drag after it draws; a tap that never moved clicks whatever its length.
// opts: surface (the element that takes the pointers), stage (the element the face is drawn into),
// out() -> {button(i, v), axis(i, v), key(name, v), mouse(dx, dy), mouseMask(m)} or null, buzz(kind),
// skip(target) -> true for a pointer that is not the face's (a bar or menu over it).
//
// buzz(kind): what the finger just did, for the page to turn into a vibration (the app: the phone's own tuned click
// and tick, TouchFace.buzzFor; the phone page: a short navigator.vibrate). 'press' a button down, 'release' a finger
// lifted off a button or the D-pad, 'dir' the D-pad onto a new direction, 'stick' a thumb onto a stick, 'hold' the
// Touch pad held to draw.
//
// A press shows (the part kit, pad_kit.css, on what this file marks): a control held gets .on on its root ([data-c]: a
// button, pill, key, shoulder, kidney or trackpad sinks and a soft glow shows round its socket); a D-pad gets .on and
// data-dir, the ways held ("u", "ul", ...: those arms light); a stick gets .on while a thumb is on it, its cap the tilt
// ([data-cap]).
(function () {
  window.PadTouch = function (opts) {
    var pad = null, scale = 1, offX = 0, offY = 0, pointers = {}, held = {}, digi = {}, mouseMask = 0, mouseRest = [0, 0];
    var buttons = {}, axes = [0, 0, 0, 0];

    function out() { return opts.out(); }
    function buzz(kind) { if (opts.buzz) opts.buzz(kind); }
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
    // What a press shows is the part kit's (pad_kit.css): the class "on" on the control's root (its data-c; a kidney's,
    // a D-pad's, a stick's and a trackpad's too): a cap sinks on its inner wrapper and a soft glow shows round its
    // socket. Nothing in the control's box moves, so the touch map stays where it is drawn.
    function visual(c, on) {
      var el = pad.el.querySelector('[data-c="' + c.n + '"]');
      if (el) el.classList.toggle('on', !!on);
    }
    // quiet: a release no finger made (slid onto a neighbour, which clicks itself; Home, a new face): no tick
    function press(c, v, quiet) {
      var n = (held[c.n] || 0) + (v ? 1 : -1);
      if (n < 0) n = 0;
      held[c.n] = n;
      if (v && n === 1) { act(c.idx, 1); visual(c, 1); buzz('press'); }
      if (!v && n === 0) { act(c.idx, 0); visual(c, 0); if (!quiet) buzz('release'); }
    }
    function tap(idx) { act(idx, 1); buzz('press'); setTimeout(function () { act(idx, 0); }, 90); }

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
      if (dirs.length && dirs.join() !== old.join()) buzz('dir');
      st.dirs = dirs;
      var el = c.t === 'dpad' && pad.el.querySelector('[data-dpad="' + c.n + '"]');
      if (el) {
        // the arms held (pad_kit.css): each lights from the hub to its end, the cross leans 1 px that way and the
        // well's rim glows on that side (a diagonal: one glow on the diagonal); its resting shadow stays as drawn
        el.classList.toggle('on', dirs.length > 0);
        el.setAttribute('data-dir', dirs.map(function (d) { return { 12: 'u', 13: 'd', 14: 'l', 15: 'r' }[d]; }).join(''));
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
      grab(c, false);
      if (c.digital) dpadSet(st, c, []); else { axis(c.axes[0], 0); axis(c.axes[1], 0); }
    }
    /** A thumb on a stick: it glows round its collar and its cap sinks a little ("on", pad_kit.css); the tilt is the cap's. */
    function grab(c, on) { visual(c, on); }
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

    // A trackpad with stylus [x axis, y axis, button] (the DS's Touch: melonDS moves its own pointer with the right stick
    // and touches with R2): a finger's speed is the stick's tilt, so the pointer follows the finger and stops with it; a
    // tap is the button. Any player's pad reaches it, so it works on any TV, the host's or a friend's.
    var stylusStopT = 0;
    function stylusMove(c, dx, dy) {
      var k = 1 / 7;   // design px per move event at full tilt
      axis(c.stylus[0], Math.max(-1, Math.min(1, dx * k)));
      axis(c.stylus[1], Math.max(-1, Math.min(1, dy * k)));
      clearTimeout(stylusStopT);
      stylusStopT = setTimeout(function () { stylusStop(c); }, 70);   // the finger stopped: so does the pointer
    }
    function stylusStop(c) { clearTimeout(stylusStopT); axis(c.stylus[0], 0); axis(c.stylus[1], 0); }
    function touchBtn(c, v) { if (c.stylus) btn(c.stylus[2], v); else mouseBtn(1, v); }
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
      if (c.t === 'stick') { if (c.digital) { st.ox = c.x; st.oy = c.y; } grab(c, true); stickMove(st, p); buzz('stick'); }
      else if (c.t === 'dpad') dpadSet(st, c, dirsOf(p.x - c.x, p.y - c.y, c.s * 0.11));
      else if (c.t !== 'trackpad') press(c, 1);
      if (c.t === 'trackpad') visual(c, 1);   // (lit while a finger is on it)
      if (c.t === 'trackpad' && c.hold) st.holdT = setTimeout(function () {   // still for a moment: the touch is held while the finger drags
        if (pointers[e.pointerId] === st && st.moved < 8) { st.held = true; touchBtn(c, 1); buzz('hold'); }
      }, 350);
    }
    function onMove(e) {
      var st = pointers[e.pointerId]; if (!st) return;
      e.preventDefault();
      var p = design(e), c = st.c;
      st.moved = Math.max(st.moved, Math.hypot(p.x - st.ox, p.y - st.oy));
      if (c.t === 'stick') stickMove(st, p);
      else if (c.t === 'dpad') dpadSet(st, c, dirsOf(p.x - c.x, p.y - c.y, c.s * 0.11));
      else if (c.t === 'trackpad') {
        if (c.stylus) stylusMove(c, p.x - st.lx, p.y - st.ly); else mouseMove((p.x - st.lx) * 2.2, (p.y - st.ly) * 2.2);
        st.lx = p.x; st.ly = p.y;
      }
      else {
        var h = hit(p.x, p.y, true);
        // slide onto a neighbour; never onto Home (16 opens the game menu: only a fresh touch-down presses it)
        if (h && h !== c && h.t !== 'dpad' && h.t !== 'trackpad' && h.idx !== 16) { press(c, 0, true); st.c = h; press(h, 1); }
      }
    }
    // A thumb lifted: a quick touch on a stick is its click, on the trackpad a mouse click. Taps: false when the
    // release is forced (Home, the page hidden, a new face): letting go then never clicks anything.
    function end(id, taps) {
      var st = pointers[id]; if (!st) return;
      delete pointers[id];
      var c = st.c, quick = taps && Date.now() - st.t < 220;
      if (c.t === 'stick') { stickRelease(st); if (c.click != null && quick && st.moved < 8) tap(c.click); }
      else if (c.t === 'dpad') { if (taps && st.dirs && st.dirs.length) buzz('release'); dpadSet(st, c, []); }
      else if (c.t === 'trackpad') {
        clearTimeout(st.holdT);
        if (!Object.keys(pointers).some(function (id) { return pointers[id].c === c; })) visual(c, 0);
        if (c.stylus) stylusStop(c);
        if (st.held) touchBtn(c, 0);
        else if ((quick || c.hold && taps) && st.moved < 6) { touchBtn(c, 1); setTimeout(function () { touchBtn(c, 0); }, c.stylus ? 90 : 60); }
      }
      else press(c, 0, !taps);
    }
    function onUp(e) { end(e.pointerId, true); }
    function releaseAll() {
      Object.keys(pointers).forEach(function (id) { end(id, false); });
      pointers = {};
      if (pad) pad.controls.forEach(function (c) { if (held[c.n]) { held[c.n] = 1; press(c, 0, true); } });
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
        pad.controls.forEach(function (c) { c.x0 = c.x; c.y0 = c.y; c.w0 = c.w; if (c.cx != null) c.cx0 = c.cx; });
        return pad;
      },
      /**
       * Where the face is on the surface: design px * scale + (offX, offY), each hand's pieces moved by sh.l / sh.c /
       * sh.r design px (side "l" / "c" / "r"; PadTouch.place says how far; the drawing moves by --tl / --tc / --tr),
       * and a piece moved on its own by sh.m[n] = [left, top, width] design px (the drawing: --m<n>x / y / w).
       */
      frame: function (sc, ox, oy, sh) {
        scale = sc; offX = ox; offY = oy; sh = sh || {};
        if (!pad) return;
        pad.controls.forEach(function (c) {
          var d = (c.side === 'r' ? sh.r : c.side === 'c' ? sh.c : c.side === 'l' ? sh.l : 0) || 0, m = sh.m && sh.m[c.n];
          c.x = c.x0 + d + (m ? m[0] + m[2] / 2 : 0);
          c.y = c.y0 + (m ? m[1] : 0);
          if (c.w0 != null) c.w = c.w0 + (m ? m[2] : 0);
          if (c.cx0 != null) c.cx = c.cx0 + d;
        });
      },
      releaseAll: releaseAll,
      /** The control a touch at (x, y) in design px would press, or null (what the page lays over the face keeps off it). */
      at: function (x, y) { return pad ? hit(x, y) : null; },
      /** A new seat: what was sent before counts for nothing there. */
      forget: function () { buttons = {}; axes = [0, 0, 0, 0]; },
      /** A new seat or a new connection while fingers are down: what is held right now is sent again there. */
      resay: function () {
        var b = buttons, a = axes, i;
        buttons = {}; axes = [0, 0, 0, 0];
        for (i in b) if (b[i]) btn(+i, b[i]);
        for (i = 0; i < a.length; i++) if (a[i]) axis(i, a[i]);
      },
      isDown: function (i) { return !!buttons[i]; },
      get pad() { return pad; }
    };
  };

  // ---- Spread: how far apart the two hands' pieces sit, one rule for every face ----
  // A face is drawn for one width (844 sideways, 390 upright). On a longer phone, an open Fold or a tablet that
  // leaves the main controls (D-pad, sticks, face buttons) too close to the screen's edges, far from where the thumbs
  // rest. place() moves each hand's pieces toward the middle until their main controls sit a thumb's reach in
  // from the edge, never closer to the other pieces than GAP; with "Close" it may also draw the face a little
  // smaller to get there. The player's choice (spread): 0 Wide (as drawn), 1 Auto, 2 Close, 3 Medium (Michael,
  // 2026-12-10: "an intermediate option" between Wide and Close; a number of its own, so a choice kept before means
  // what it meant). Medium is halfway between Wide and Close: half Close's reach, half its shrinking. Auto stays its
  // own fixed reach (24 mm). Same numbers on every page: the phone page, the app sideways and upright, the
  // controller-only screen, the checks and the pad lab.
  var MM = 160 / 25.4;                 // css px per mm (Android: 160 dp to the inch; an iPhone's points are close)
  var REACH_MM = [0, 24, 34, 17];      // where a main control's centre wants to be, in from its edge (mm)
  var GAP = 10, SHRINK = 0.85;         // design px kept between pieces of different hands (as drawn: the json's ink); Close draws at least 85 %
  // Between the LEFT and the RIGHT hand more is kept than between a hand and the middle: on a real controller the two
  // thumbs' controls never nearly touch (a Switch Pro Controller's D-pad and right stick sit about a quarter of its
  // width apart), and at GAP the D-pad's well and the right stick's collar ended up touching on a phone (2026-12-13).
  var HANDS_GAP = 28;
  var MID_SHRINK = 0.925;              // Medium draws at least 92.5 % (halfway to Close's)
  // Held upright the face is drawn edge to edge for a 390 dp phone, so its hands have no room to come in: Auto may
  // draw it a little smaller (to TALL_AUTO_SHRINK) to get its main controls off the very edge (Michael, 2026-12-09,
  // the backlog's "upright controllers hug the sides": 11 mm on average from the side before, 15 mm after).
  var TALL_AUTO_SHRINK = 0.95;
  function box(c) {
    var w, h, x = c.x0 != null ? c.x0 : c.x, y = c.y0 != null ? c.y0 : c.y;
    if (c.t === 'kidney') { w = h = 2 * c.r + c.w; x = c.cx0 != null ? c.cx0 : c.cx; y = c.cy; }
    else if (c.t === 'btn') { w = c.d; h = c.h || c.d; }
    else if (c.t === 'dpad') { w = h = c.s; }
    else if (c.t === 'stick') { w = h = c.B; }
    else { w = (c.w0 != null ? c.w0 : c.w) || 40; h = c.h || 40; if (c.angle) w = h = Math.max(w, h); }
    return { l: x - w / 2, r: x + w / 2, t: y - h / 2, b: y + h / 2, x: x };
  }
  function main(c) { return c.t === 'dpad' || c.t === 'stick' || (c.t === 'btn' && c.idx !== 16) || c.t === 'kidney'; }
  /** The least room (design px) between the pieces of two sides that sit side by side, less what they keep between
   *  them: {lc: the left hand and the middle, cr: the middle and the right hand, lr: the two hands}; Infinity where
   *  no two do. */
  function rooms(map) {
    var bx = map.controls.map(function (c) { return { s: c.side || 'c', b: box(c) }; }), most = { lc: Infinity, cr: Infinity, lr: Infinity };
    // and what each hand draws round its controls (wells, sockets, plates): the generators' "ink". Drawings keep
    // GAP apart, or as close as the face draws them if that is closer; above one another, they may pass.
    (map.ink || []).forEach(function (k) { bx.push({ s: k[0], ink: true, b: { l: k[1], t: k[2], r: k[3], b: k[4], x: (k[1] + k[3]) / 2 } }); });
    bx.forEach(function (a) {
      bx.forEach(function (o) {
        if (a.s === o.s || a.s === 'r' || (a.s === 'c' && o.s !== 'r')) return; // each pair once: l-c, l-r, c-r
        var ink = a.ink || o.ink, vg = ink ? 0 : GAP, g = a.s === 'l' && o.s === 'r' ? HANDS_GAP : GAP;
        if (a.b.b + vg <= o.b.t || o.b.b + vg <= a.b.t) return;                // not side by side
        if (o.b.x <= a.b.x) return;                                             // moving in takes it further away
        var drawn = o.b.l - a.b.r, gap = drawn - (ink ? Math.min(g, Math.max(0, drawn)) : g), k = a.s + o.s;
        most[k] = Math.min(most[k], gap);
      });
    });
    return most;
  }
  /** How far (design px) each hand may move in with `extra` spare design px across the face (spread evenly); with
   *  raw, unclamped (below 0: the face's pieces would run into each other at that width). */
  function room(map, extra, raw) {
    var g = rooms(map), most = Math.min(g.lc + extra / 2, (g.lr + extra) / 2, g.cr + extra / 2);
    most = most === Infinity ? 1e4 : most;
    return raw ? most : Math.max(0, most);
  }
  /** How far (design px) the middle pieces and what is drawn with them stay inside the screen's edges with `extra`
   *  spare design px across a face w wide (below 0: one would end past an edge). On a screen narrower than the face
   *  the left hand stays, the right hand comes in by all that is missing and the middle by half of it: a middle piece
   *  drawn near a side (a keypad's tray, a key row from edge to edge) slid off the screen that way, and room() only
   *  looks at pairs of pieces (the controller-only screen on a 16:9 phone cut the Atari 5200's keypads, Arcadia's
   *  Option A and the trackpad's keys at both edges, review round 3). inset: kept from the edge, design px. */
  function edgeRoom(map, w, extra, inset) {
    var most = Infinity;
    function see(side, l, r) { if (side === 'c') most = Math.min(most, Math.min(l, w - r) + extra / 2 - inset); }
    map.controls.forEach(function (c) { var b = box(c); see(c.side || 'c', b.l, b.r); });
    (map.ink || []).forEach(function (k) { see(k[0], k[1], k[3]); });
    return most;
  }
  /**
   * Where a face goes on a W x H css px area: o = {w: the face's design width, h, tall: upright (the spare width
   * goes between the hands) or sideways (centred), max: largest scale, spread: 0 / 1 / 2 / 3, scale: the fitted
   * scale}. Returns {s, ox, sh: {l, c, r}, k}: the scale, the face's left in css px, each hand's move in design px.
   *
   * Sideways the face fills the width the same way (Michael, 2026-12-09: not "shrunk like in MS Paint and left
   * floating in the middle"): the caller gives the scale its height allows, at most SIDE_MAX (a phone's size: the
   * buttons stay thumb-sized on a tablet), and the spare width goes between the hands; on a screen narrower than the
   * face the hands come together as far as their pieces allow and its middle pieces stay on the screen (edgeRoom),
   * and only then is the face drawn smaller. The caller draws the stage 844 + extra wide (its backdrop stretches)
   * and puts it at the bottom.
   */
  window.PadTouch.SIDE_MAX = 1.15;
  /** A sideways face's top band, design px: nothing of it but its backdrop and its shoulders' tops (gen_pads.py check
   *  keeps every touch area below it), for the phone page's bar, which lies over it. The app's controller-only screen
   *  puts it under its own bar's strip (touchpad.html layout). */
  window.PadTouch.TOP_BAND = 44;
  window.PadTouch.place = function (map, W, o) {
    var spread = o.spread == null ? 1 : o.spread, s = o.scale, k = 0, r, pic = !o.tall && o.pic > 0 && o.H > 0;
    var mains = map.controls.filter(main), fill = !o.tall && (!pic || (spread === 2 && !o.shell)); // (Close over the game: as if none)
    if (pic && !fill) s = Math.min(s, W / o.w); // over the game: the face as drawn, no wider than the screen (offPicture)
    if (fill || o.tall) for (var j = 0; j < 40 && W / s - o.w < 0 && (room(map, W / s - o.w, true) < 0 || edgeRoom(map, o.w, W / s - o.w, MARGIN / s) < 0); j++) s *= 0.98;
    function at(s1) {
      // sideways: the spare width (or the want of it) between the hands
      var extra = o.tall || fill ? W / s1 - o.w : 0, ox = o.tall || fill ? 0 : (W - o.w * s1) / 2;
      var dl = Infinity, dr = Infinity; // the main controls' centres from the screen's edges, css px
      mains.forEach(function (c) {
        var b = box(c);
        if (c.side === 'l') dl = Math.min(dl, ox + b.x * s1);
        if (c.side === 'r') dr = Math.min(dr, W - ox - (b.x + extra) * s1);
      });
      var near = Math.min(dl, dr), want = REACH_MM[spread] * MM;
      var need = near === Infinity ? 0 : Math.max(0, (want - near) / s1), free = room(map, extra);
      return { s: s1, ox: ox, extra: extra, need: need, free: free, k: Math.min(need, free), near: near };
    }
    r = at(s);
    // Close, Medium (and Auto held upright): draw a little smaller for the rest of the way
    var lo = spread === 2 ? Math.max(SHRINK, 0.5) : spread === 3 ? MID_SHRINK : spread === 1 && o.tall ? TALL_AUTO_SHRINK : 1;
    if (lo < 1 && r.need > r.free + 1) {
      var f = 1;
      for (var i = 0; i < 8 && f > lo; i++) { f = Math.max(lo, f - 0.025); r = at(s * f); if (r.need <= r.free + 1) break; }
    }
    k = spread ? r.k : 0;
    if (pic && (spread !== 2 || o.shell)) return offPicture(map, W, o, s, spread, at);
    var sh = r.extra || o.tall ? { l: k, c: r.extra / 2, r: r.extra - k } : { l: k, c: 0, r: -k };
    return { s: r.s, ox: r.ox, sh: sh, k: k, nearMm: r.near / MM, extra: r.extra };
  };

  // ---- sideways over the game: each hand keeps to the black bar beside the picture (Michael, 2026-12-08) ----
  // The app's game screen held sideways draws the game as large as it fits, in the middle (GameLayout.middle),
  // and lays the face over the whole screen. A 4:3 game on a phone leaves a black bar each side; the hands used to
  // reach well into the picture (and Spread pushed them further). Clearing the picture and a thumb's comfort pull
  // against each other (a hand clear of a 4:3 picture on a phone has its D-pad some 15 mm from the edge), so Spread
  // says which wins. offPicture() gives each hand its own move: in by Spread only as far as the picture's edge; out
  // toward the screen's edge until it is clear of the picture, but no closer than OFF_EDGE_MM[spread] from a main
  // control's centre to the edge; and when that is not enough the face is drawn smaller, to OFF_SHRINK[spread], until
  // both hands are clear. Wide: the picture first. Medium: a little less so. Auto: halfway. Close: the thumbs first
  // (as on any other screen).
  // A wide game (16:9, no bars) gets the hands as far out as their Spread lets them, and the face as small: less over it.
  var OFF_EDGE_MM = [15, 20, Infinity, 17.5], OFF_SHRINK = [0.85, 0.9, 1, 0.875], MARGIN = 4, MIN_MM = 7.5; // MARGIN: a piece from the edge, css px
  // o.shell (the app's controller screen showing a DS's lower screen: the console's body all over the screen, its touch
  // screen in the middle): the hands go out to the screen's edges, as on the console itself, and the screen between
  // them is as large as it can be (Michael, 2026-12-11: "bring the buttons closer to the outside to have a larger
  // display"). SHELL_EDGE: css px from a hand's outermost control to the edge, by Spread (Wide, Auto, Close, Medium):
  // further in, the screen between them is smaller (PadScreen.between), never under a button.
  var SHELL_EDGE = [20, 24, 60, 40];
  function offPicture(map, W, o, s0, spread, at) {
    var edge = OFF_EDGE_MM[spread] * MM + 0.5, shrink = OFF_SHRINK[spread];
    var pw = Math.min(W, o.H * o.pic), px = (W - pw) / 2, hand = { l: null, r: null }, least = Infinity;
    map.controls.forEach(function (c) {
      if (main(c)) least = Math.min(least, c.t === 'btn' ? Math.min(c.d, c.h || c.d) : c.t === 'dpad' ? c.s : c.t === 'stick' ? c.B : c.w);
      var h = c.side === 'l' || c.side === 'r' ? c.side : null;
      if (!h || c.t === 'shoulder') return; // (the shoulder buttons go their own way: tuck())
      var b = box(c), e = hand[h] || (hand[h] = { l: Infinity, r: -Infinity, ml: Infinity, mr: -Infinity });
      e.l = Math.min(e.l, b.l); e.r = Math.max(e.r, b.r);
      if (main(c)) { e.ml = Math.min(e.ml, b.x); e.mr = Math.max(e.mr, b.x); }
    });
    // Never onto another piece: a hand brought in from the edge for the thumb (least, below) stops GAP short of the
    // middle pieces beside it, and the two hands HANDS_GAP short of each other, as Spread's own move does (room).
    // Over a 4:3 game on a 640 x 360 phone a hand came in past them: the WonderSwan's X2 lay on Y4, the Amiga's
    // button 2 on its mouse pad (review round 3). A hand that moves out is never stopped.
    var gaps = rooms(map), lcMax = Math.max(0, gaps.lc), crMax = Math.max(0, gaps.cr), lrMax = Math.max(0, gaps.lr);
    function lay(s1) {
      var ox = (W - o.w * s1) / 2, want = spread ? at(s1).k : 0, out = { s: s1, ox: ox, clear: true }, far = { l: Infinity, r: Infinity };
      ['l', 'r'].forEach(function (h) {
        var e = hand[h], k = 0;
        if (e) {
          // in design px, + toward the middle. The left hand's pieces from the left edge, the right's mirrored
          var outer = h === 'l' ? ox + e.l * s1 : W - ox - e.r * s1,          // css px from its screen edge
              inner = h === 'l' ? ox + e.r * s1 : W - ox - e.l * s1,          // its inner side, from the same edge
              centre = h === 'l' ? (e.ml < Infinity ? ox + e.ml * s1 : Infinity) : (e.mr > -Infinity ? W - ox - e.mr * s1 : Infinity);
          var most = (px - inner) / s1;                                       // the furthest in that is still clear
          // (a hand drawn closer to the edge than that comes in to it, over the picture or not)
          var least = o.shell ? (SHELL_EDGE[spread] - outer) / s1
            : Math.max((MARGIN - outer) / s1, centre < Infinity ? (edge - centre) / s1 : -Infinity);
          k = o.shell ? least : Math.max(least, Math.min(want, most));
          far[h] = most;
        }
        out[h] = o.shell ? k : Math.min(k, h === 'l' ? lcMax : crMax);
      });
      var over = o.shell ? 0 : out.l + out.r - lrMax;   // the two hands: both give way alike, then the one still coming in
      if (over > 0 && out.l > 0 && out.r > 0) { var cut = Math.min(over / 2, out.l, out.r); out.l -= cut; out.r -= cut; over -= 2 * cut; }
      if (over > 0) ['l', 'r'].forEach(function (h) { var c = Math.min(over, Math.max(0, out[h])); out[h] -= c; over -= c; });
      if (out.l > far.l + 0.5 || out.r > far.r + 0.5) out.clear = false;
      return out;
    }
    // never smaller than a finger can hit: the smallest main control at least MIN_MM (unless drawn smaller)
    if (least < Infinity) shrink = Math.min(1, Math.max(shrink, MIN_MM * MM / (least * s0)));
    var r = lay(s0);
    for (var f = 1; !r.clear && f > shrink + 1e-6;) { f = Math.max(shrink, f - 0.025); r = lay(s0 * f); }
    var near = Infinity;
    map.controls.forEach(function (c) {
      if (!main(c) || (c.side !== 'l' && c.side !== 'r')) return;
      var x = r.ox + (box(c).x + (c.side === 'l' ? r.l : -r.r)) * r.s;
      near = Math.min(near, c.side === 'l' ? x : W - x);
    });
    return { s: r.s, ox: r.ox, sh: { l: r.l, c: 0, r: -r.r, m: tuck(map, W, o, r, px) }, k: Math.max(r.l, r.r), nearMm: near / MM, extra: 0,
      clear: r.clear, pic: [px, (o.H - Math.min(o.H, W / o.pic)) / 2, pw, Math.min(o.H, W / o.pic)] };
  }
  // The shoulder buttons (L / R, triggers) go up against the top edge and into the bar beside the picture: side by
  // side when they fit there, else one above the other (the outer one, a trigger, on top), each as wide as the bar
  // (never narrower than TUCK_MIN_MM). With no bar to speak of (a wide game) they still hug the top, packed to the
  // side. Never onto another piece: a way that would touch one is not taken (stacked, then one row, then as drawn).
  // Select and Start follow, into the bars' bottom corners (below).
  var TUCK_TOP = 6, TUCK_SIDE = 10, TUCK_GAP = 6, TUCK_MIN_MM = 12; // css px from the top, from the side, between them
  var HINGE = 52, HINGE_GAP = 12; // o.shell: the hinge strip's height, and the shoulders' distance from the bar in it (css px)
  var TUCK_FOOT = 24, TUCK_FOOT_SIDE = 18; // the bottom corners: further in (a phone's rounded corners, its gesture
                                           // edge, the word printed under Select / Start)
  function tuck(map, W, o, r, px) {
    var s = r.s, oy = o.H - (o.h || 390) * s, m = {}, others = [];
    map.controls.forEach(function (c) {
      if (c.t === 'shoulder') return;
      var b = box(c), d = c.side === 'l' ? r.l : c.side === 'r' ? -r.r : 0;
      others.push([r.ox + (b.l + d) * s, oy + b.t * s, r.ox + (b.r + d) * s, oy + b.b * s]);
    });
    ['l', 'r'].forEach(function (h) {
      var list = map.controls.filter(function (c) { return c.t === 'shoulder' && c.side === h; });
      if (!list.length) return;
      list.sort(function (a, b) { return h === 'l' ? box(a).l - box(b).l : box(b).r - box(a).r; }); // the outer one first
      var avail = px - TUCK_SIDE - TUCK_GAP, min = TUCK_MIN_MM * MM, ws = [], hs = [], sum = -TUCK_GAP, tall = 0;
      list.forEach(function (c) {
        var b = box(c), w = (b.r - b.l) * s, ht = (b.b - b.t) * s;
        ws.push(w); hs.push(ht); sum += w + TUCK_GAP; tall = Math.max(tall, ht);
      });
      function row() { // each [from the side, top, width] in css px
        var e = TUCK_SIDE, one = list.length === 1 && avail >= min;
        return ws.map(function (w) { var q = [e, TUCK_TOP, one ? Math.min(w, avail) : w]; e += q[2] + TUCK_GAP; return q; });
      }
      function stack() { return ws.map(function (w, i) { return [TUCK_SIDE, TUCK_TOP + i * (tall + TUCK_GAP), Math.min(w, Math.max(avail, min))]; }); }
      var ways = sum <= avail || avail < min ? [row()] : [stack(), row()];
      // o.shell: the console's hinge strip runs along the top (HINGE css px, the bar in its middle) and the shoulder
      // buttons lie in it side by side, as on the console's own top edge, each narrowed to fit beside the bar but
      // never under 0.8 of TUCK_MIN_MM (Michael, 2026-12-14: stacked, a 3DS's ZL over L, "won't fit well")
      if (o.shell) {
        var hroom = W / 2 - (o.bar || 0) / 2 - HINGE_GAP - TUCK_SIDE, each = (hroom - (ws.length - 1) * TUCK_GAP) / ws.length;
        if (each >= min * 0.8) {
          var e2 = TUCK_SIDE;
          ways.unshift(ws.map(function (w, i) { var q = [e2, Math.max(2, (HINGE - hs[i]) / 2), Math.min(w, each)]; e2 += q[2] + TUCK_GAP; return q; }));
        }
      }
      for (var i = 0; i < ways.length; i++) {
        var boxes = ways[i].map(function (q, j) { var x = h === 'l' ? q[0] : W - q[0] - q[2]; return [x, q[1], x + q[2], q[1] + hs[j]]; });
        var clash = boxes.some(function (b) {
          return others.some(function (p) { return b[0] < p[2] + 4 && p[0] < b[2] + 4 && b[1] < p[3] + 4 && p[1] < b[3] + 4; });
        });
        if (clash) continue;
        list.forEach(function (c, j) { // design px: the move of its left (beyond its hand's), its top, its width
          var b = box(c), d = h === 'l' ? r.l : -r.r, q = boxes[j];
          m[c.n] = [(q[0] - r.ox) / s - (b.l + d), (q[1] - oy) / s - b.t, (q[2] - q[0]) / s - (b.r - b.l)];
        });
        break;
      }
      if (m[list[0].n]) list.forEach(function (c) { var b = box(c), q = m[c.n], d = h === 'l' ? r.l : -r.r;
        others.push([r.ox + (b.l + d + q[0]) * s, oy + (b.t + q[1]) * s, r.ox + (b.r + d + q[0] + q[2]) * s, oy + (b.b + q[1]) * s]); });
    });
    // Select (left) and Start (right): down into a bar's bottom corner,
    // only where the bar has room for them clear of every other piece (else as drawn).
    // o.shell (a DS's lower screen in the middle: a pill left as drawn would lie on it): Select with no room on the
    // left (a 3DS: its D-pad is there) goes beside Start on the right, as on the later 3DS's own body.
    var bottom = o.H - TUCK_FOOT;
    (o.shell ? [[9, ['r']], [8, ['r', 'l', 'R']]] : [[8, ['l']], [9, ['r']]]).forEach(function (job) {   // (shell: Select beside Start under the buttons, as on a DS Lite and a 3DS; else the left corner; else, 'R', over Start: a 3DS on a 640 px phone)
      var c = map.controls.filter(function (x) { return x.idx === job[0] && x.side === 'c' && (x.t === 'pill' || x.t === 'btn'); })[0];
      if (!c) return;
      var b = box(c), w = (b.r - b.l) * s, ht = (b.b - b.t) * s, done = false;
      job[1].forEach(function (h) {
        for (var k = 0; k < 4 && !done; k++) for (var j = 0; j < (o.shell ? 2 : 1) && !done; j++) {
          var side = TUCK_FOOT_SIDE + j * (w + TUCK_GAP * 2);                   // (j: one pill's width further in)
          if (o.shell && job[0] === 8 && h === 'r' && k) continue;                // (Select on the right only in Start's own row: stacked over it, its word was hidden and it sat against B on a 640 px phone)
          var x = h === 'l' ? side : W - side - w, y = bottom - ht - k * (ht + TUCK_GAP);
          if (side + w > px - TUCK_GAP) { if (!j) return; continue; }           // no bar for it
          var q = [x, y, x + w, y + ht];
          if (others.some(function (p) { return q[0] < p[2] + 4 && p[0] < q[2] + 4 && q[1] < p[3] + 4 && p[1] < q[3] + 4; })) continue;
          m[c.n] = [(x - r.ox) / s - b.l, (y - oy) / s - b.t, 0]; others.push(q); done = true;
        }
      });
    });
    return m;
  }
  window.PadTouch.HINGE = HINGE;
  window.PadTouch.SPREAD_NAMES = ['Wide', 'Auto', 'Close', 'Medium'];

  // ---- Size: the player's choice of how big the buttons are, one rule for every page (Michael, 2026-12-09) ----
  // Smaller draws the face at SIZE[0] of what it would be; Bigger lets it grow to SIZE[2] where the screen has room
  // (sideways a phone's height is already full, so there it is Normal; upright the hands come in to make room).
  window.PadTouch.SIZE = [0.88, 1, 1.12];
  window.PadTouch.SIZE_NAMES = ['Smaller', 'Normal', 'Bigger'];

  // ---- Brightness: how bright the controller is drawn, every page (Michael, 2026-12-12: "sometimes they are too
  // bright relative to your game"). Bright as drawn; Dim and Dimmer darken the drawing only, never what a touch does.
  window.PadTouch.DIM = [1, 0.7, 0.5];

  // ---- the controller's settings, the same words and the same strip on every page (Michael, 2026-12-09: the phone
  // page and the app showed different menus with different words, and the menu hid the controller it changed). A
  // strip under the bar: each setting a pill with its name and value, a tap goes to the next value and the page lays
  // the face out again at once, so the change shows on the controller under it. Each page lists what applies there.
  window.PadTouch.WORDS = {
    look: 'Controller', size: 'Size', spread: 'Spread', lift: 'Height', pic: 'Picture', see: 'Over the game', dim: 'Brightness', buzz: 'Vibration'
  };
  window.PadTouch.VALUES = {
    size: ['Smaller', 'Normal', 'Bigger'], spread: ['Wide', 'Auto', 'Close', 'Medium'], lift: ['Low', 'Middle', 'High'], pic: ['Top', 'Middle', 'Bottom'],
    see: ['Faint', 'Normal', 'Solid'], dim: ['Bright', 'Dim', 'Dimmer'], buzz: ['Off', 'Light', 'Strong']
  };
  /** The order a tap goes through a setting's values (by number); one not listed goes 0, 1, 2. Spread: Auto, then
   *  Wide, Medium, Close, outward to inward (Medium is number 3: the numbers kept before keep their meaning). */
  window.PadTouch.ORDER = { spread: [1, 0, 3, 2] };
  /** The value a tap on a setting goes to from v (TouchFace.next the same). */
  window.PadTouch.next = function (key, v) {
    var o = window.PadTouch.ORDER[key], n = (window.PadTouch.VALUES[key] || [0, 0, 0]).length;
    if (!o) return ((v | 0) + 1) % n;
    var i = o.indexOf(v | 0);
    return o[(i + 1) % o.length];
  };
  var bandCss = '.pt-band{position:absolute;left:0;right:0;display:none;flex-wrap:wrap;gap:8px;padding:8px 10px;'
    + 'scrollbar-width:none;z-index:8;box-sizing:border-box;align-items:stretch;-webkit-overflow-scrolling:touch}'
    + '.pt-band::-webkit-scrollbar{display:none}.pt-band.on{display:flex}'
    + '.pt-band button{flex:none;min-height:46px;border:0;margin:0;border-radius:14px;padding:5px 14px;text-align:left;'
    + 'background:rgba(24,21,29,.95);box-shadow:inset 0 0 0 1px #3A3346,0 6px 18px rgba(0,0,0,.45);color:#F5F3F8;'
    + 'font:700 14.5px Roboto,system-ui,sans-serif;display:flex;flex-direction:column;justify-content:center;white-space:nowrap}'
    + '.pt-band button i{font-style:normal;font-weight:500;font-size:11.5px;color:#ADA5BB;padding-bottom:1px}'
    + '.pt-band button:active{background:#2E2838}.pt-band button.go{flex-direction:row;align-items:center;gap:4px}'
    + '.pt-band button.done{background:#F5F3F8;color:#17131F;align-items:center;box-shadow:0 6px 18px rgba(0,0,0,.45)}';
  /**
   * The settings strip in el (made a .pt-band): items() gives the pills now, each {name, value, tap} (a tap that
   * changes something: the strip draws itself again), or {name, go} for one that opens something else (a chevron),
   * and the page's done() closes it. Returns redraw.
   */
  window.PadTouch.band = function (el, items, done) {
    if (!document.getElementById('pt-band-css')) {
      var st = document.createElement('style'); st.id = 'pt-band-css'; st.textContent = bandCss; document.head.appendChild(st);
    }
    el.classList.add('pt-band');
    function txt(t) { return document.createTextNode(t == null ? '' : String(t)); }
    function draw() {
      el.textContent = '';
      items().forEach(function (it) {
        var b = document.createElement('button'); b.type = 'button';
        if (it.go) {
          b.className = 'go'; b.appendChild(txt(it.name + ' ›'));
          b.onclick = function () { it.go(); };
        } else {
          var l = document.createElement('i'); l.appendChild(txt(it.name)); b.appendChild(l); b.appendChild(txt(it.value));
          if (it.off) b.disabled = true;
          b.onclick = function () { it.tap(); draw(); };
        }
        el.appendChild(b);
      });
      var d = document.createElement('button'); d.type = 'button'; d.className = 'done'; d.appendChild(txt('Done'));
      d.onclick = function () { done(); };
      el.appendChild(d);
    }
    draw();
    return draw;
  };

  /** Sideways: the scale for a face h design px tall in H css px, at most SIDE_MAX, for Size choice i. */
  // ---- Touch: the controller area as one touch surface (a console with a touch screen; the phone page's bar and the
  // app's controller screen) ----
  // How each console is touched: 'stylus' the DS (its own pointer, by the right stick and R2: any TV), 'mouse' the
  // others (the TV moves its ring and touches with its own mouse: the TV that started the game), null none.
  window.PadTouch.touchKind = function (slug) {
    if (/^(nds|nintendo-ds-lite|nintendo-dsi|nintendo-dsi-xl)$/.test(slug || '')) return 'stylus';
    if (/^(3ds|new-nintendo-3ds|switch|psvita)$/.test(slug || '')) return 'mouse';
    return null;
  };
  /**
   * The touch surface for a console: {html, map}, w x h design px (844 x 390 sideways, where the top band stays clear
   * for a bar over the face, TOP_BAND, and 8 more; barAbove: the bar has its own strip above the face, as upright, where
   * it is the size of the console's own upright face).
   */
  window.PadTouch.touchSurface = function (slug, dev, shell, w, h, barAbove) {
    w = w || 844; h = h || 390;
    var top = barAbove ? 8 : window.PadTouch.TOP_BAND + 8, c = { n: 0, t: 'trackpad', idx: 'pointer', hold: true, side: 'c', x: w / 2, y: (top + h - 8) / 2, w: w - 16, h: h - 8 - top };
    if (window.PadTouch.touchKind(slug) === 'stylus') c.stylus = [2, 3, 7];
    var where = c.stylus ? 'the pointer on the ' + (dev || 'TV') : 'the ring on the ' + (dev || 'TV');
    return {
      html: '<div class="touchface" style="position: absolute; left: 8px; top: ' + top + 'px; right: 8px; bottom: 8px; border-radius: 22px; ' +
        'background: rgba(255,255,255,.05); box-shadow: inset 0 0 0 1.5px rgba(255,255,255,.14); display: flex; flex-direction: column; align-items: center; ' +
        'justify-content: center; gap: 10px; color: rgba(255,255,255,.72); font-size: 17px; line-height: 1.45; text-align: center; font-family: Roboto, system-ui, sans-serif">' +
        '<b style="font-size: 22px; color: #fff">Touch</b><span>Drag to move ' + where + '. Tap to touch.<br>Hold still a moment, then drag, to draw.</span></div>',
      map: { name: 'Touch', touchFace: true, shell: shell || '#18151d', w: w, h: h, ink: [], controls: [c] }
    };
  };
  window.PadTouch.sideScale = function (H, h, i) {
    var f = window.PadTouch.SIZE[i == null ? 1 : i] || 1;
    return Math.min(window.PadTouch.SIDE_MAX * f, H / h * Math.min(1, f));
  };
})();
