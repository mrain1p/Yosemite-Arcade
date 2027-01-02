/* Yosemite Arcade — RomM page layer (RomM's main frame only).
 *
 * Loaded at document start, before RomM draws, on the server's own origins only. The shell prepends
 * window.__arcadeCfg = { wasm32, width (css px or 0), perf, sounds, debug, nativeAudio, shareActivity, touch }.
 *
 *   1. TV layout: RomM asks for width=device-width, which on a TV is ~960 CSS
 *      px and gets RomM's squeezed tablet layout. Request a wider layout
 *      viewport (1600 by default) instead; the WebView scales it to fit the screen.
 *   2. Performance mode: RomM's own "reduced motion" setting, and the
 *      decorative blurs (ambient art, glows, frosted glass) removed. Those are
 *      what TV GPUs choke on; nothing functional depends on them.
 *   3. A clear focus highlight, so you can always see what is selected.
 *   4. Remote/shell helpers. RomM's new UI already does spatial focus
 *      navigation on arrow keys and turns a controller's B into Escape-then-back;
 *      these only fill the gaps and always go through RomM's own behaviour:
 *        - first arrow press on a page with nothing focused focuses the content
 *        - __arcadeEscape():    Escape (closes menus/dialogs); 'game' in a running
 *                               in-browser game (the shell opens the game menu)
 *   5. Game-card actions. Each RomM card has an action bar (play/stream,
 *      download, collections, favorite, more, status) that only appears on
 *      mouse hover, and arrow navigation jumps card to card, so a TV can't
 *      reach it. On a focused card:
 *        - Y (controller) starts the game: Stream, else Play
 *        - X (controller) or long-press OK (remote, via __arcadeCardActions)
 *          opens the bar: arrows move between its buttons, A presses one
 *          (More opens RomM's full menu), B / Back closes the bar
 *   6. In-game controls for the shell's game menu, always the game's own buttons:
 *      in-browser games use EmulatorJS's menu bar with RomM's "Save and quit" /
 *      "Quit", and pause while the menu is open (streams play in the app's own
 *      player, never on this page). Also for
 *      in-browser games on a TV: no touch controls (a phone keeps them), OK presses START GAME,
 *      EmulatorJS's loader waits until RomM has set the game up, and the game fills the screen.
 *   7. RomM's home through its router (Back's last step)
 *   8. Optional navigation sound cues, played by the shell
 *   9. Focus keeper: the TV WebView moves focus by itself when pages change;
 *      put it back on what you last selected, or the page's main item.
 *  10. Debug mode: presses and page changes to the on-TV event log.
 *  11. Self-check: what this layer expects of RomM's page, and one event-log line when it isn't there.
 *  Download buttons are hidden: a TV can't download games (streaming-only).
 */
(function () {
  'use strict';
  if (window.top !== window || window.__arcadeRemote) return;
  window.__arcadeRemote = true;
  var cfg = window.__arcadeCfg || { width: 1600, perf: true, sounds: false };

  // Privacy: RomM's page tells the server what is being played (its "now playing" for other users) over its live
  // socket. Unless the user switched "Show what I'm playing to others" on, those notes are dropped here. The events
  // the page sends are noted by name (11. self-check: a game with no activity note means RomM renamed it, and
  // this filter would no longer hide anything).
  var socketSeen = { activity: false, names: [] };
  if (window.WebSocket && !WebSocket.prototype.__arcadeQuiet) {
    var wsSend = WebSocket.prototype.send;
    WebSocket.prototype.send = function (d) {
      if (typeof d === 'string' && d.indexOf('42["') === 0) {
        if (d.indexOf('42["activity:') === 0) {
          socketSeen.activity = true;
          if (!cfg.shareActivity) return;
        } else if (socketSeen.names.length < 8) {
          var name = d.slice(4, 60).split('"')[0];
          if (socketSeen.names.indexOf(name) < 0) socketSeen.names.push(name);
        }
      }
      return wsSend.apply(this, arguments);
    };
    WebSocket.prototype.__arcadeQuiet = true;
  }

  /* ---- 0. in-browser games: sound through Yosemite Arcade's own output ----------------------
   * A TV's web view plays sound late and unevenly (0.7 s behind on the Google TV Streamer). The
   * emulator (RetroArch's rwebaudio) queues its sound as 10 ms AudioBuffers: each one is copied to
   * Yosemite Arcade as it's queued (PageAudio plays it through the low-delay output), and the page itself
   * is silenced. Only on the player page (/rom/ID/ejs); the page's own timing isn't touched. */
  (function () {
    var Base = window.BaseAudioContext || window.AudioContext;
    if (!cfg.nativeAudio || typeof ArcadeTV === 'undefined' || !Base || !window.AudioBufferSourceNode) return;
    var on = true, taps = [];
    var onPlayer = function () { return /\/rom\/\d+\/ejs/.test(location.pathname); };
    var dest = Object.getOwnPropertyDescriptor(Base.prototype, 'destination');
    if (!dest || !dest.get) return;
    var connect = AudioNode.prototype.connect; // the browser's own: RomM wraps connect later and reads destination in it
    // The page's speakers become a silent tap point: everything it plays goes through a gain of 0.
    Object.defineProperty(Base.prototype, 'destination', {
      configurable: true, enumerable: true,
      get: function () {
        var real = dest.get.call(this);
        if (!on || !onPlayer()) return real;
        if (!this.__arcadeMute) {
          var g = this.createGain();
          g.gain.value = 0;
          this.__arcadeMute = g; // before connecting: anything that asks for the destination meanwhile gets the tap
          connect.call(g, real);
          taps.push(g);
        }
        return this.__arcadeMute;
      }
    });
    // The emulator keeps its sound queue by the audio clock (which chunks have finished playing). On a TV
    // that clock moves in big steps (171 ms on the Google TV Streamer: the output's block size), so the
    // emulator's bookkeeping can end up that far off and it stalls its own sound in bursts. The page is
    // silent and Yosemite Arcade plays the chunks, so the tapped page gets a smooth clock instead.
    var clock = Object.getOwnPropertyDescriptor(Base.prototype, 'currentTime');
    if (clock && clock.get) Object.defineProperty(Base.prototype, 'currentTime', {
      configurable: true, enumerable: true,
      get: function () {
        var real = clock.get.call(this);
        if (!on || !this.__arcadeMute || real === 0) return real;
        var now = performance.now() / 1000;
        if (this.__arcadeT0 === undefined) this.__arcadeT0 = now - real;
        return now - this.__arcadeT0;
      }
    });
    var pend = null, pendPcm = null, pendAt = 0, pendCap = 0, pendRate = 0;
    var flush = function () {
      var head = new DataView(pend);
      head.setUint8(0, 65); head.setUint8(1, 85); head.setUint8(2, 2); head.setUint32(4, pendRate, true);
      ArcadeTV.postMessage(pendAt === pendCap ? pend : pend.slice(0, 8 + pendAt * 4));
      pend = null; pendAt = 0;
    };
    var start = AudioBufferSourceNode.prototype.start;
    AudioBufferSourceNode.prototype.start = function (when, offset) {
      try {
        var b = this.buffer;
        if (on && b && this.context.__arcadeMute) {
          var n = b.length, skip = offset > 0 ? Math.min(n, Math.round(offset * b.sampleRate)) : 0;
          var L = b.getChannelData(0), R = b.numberOfChannels > 1 ? b.getChannelData(1) : L;
          var em = window.EJS_emulator, quiet = em && em.muted; // the emulator's own Mute still works
          // two chunks (20 ms) per message: half the hand-overs to the app, which matters on a slow TV
          var frames = n - skip;
          if (!pend || pendRate !== b.sampleRate || pendAt + frames > pendCap) {
            if (pend && pendAt) flush();
            pendCap = Math.max(960, frames * 2);
            pend = new ArrayBuffer(8 + pendCap * 4);
            pendPcm = new Int16Array(pend, 8);
            pendRate = b.sampleRate;
            pendAt = 0;
          }
          var o = pendAt * 2;
          if (quiet) for (var z = 0; z < frames * 2; z++) pendPcm[o++] = 0;
          else for (var i = skip; i < n; i++) {
            var l = L[i], r = R[i];
            pendPcm[o++] = l >= 1 ? 32767 : l <= -1 ? -32768 : (l * 32767) | 0;
            pendPcm[o++] = r >= 1 ? 32767 : r <= -1 ? -32768 : (r * 32767) | 0;
          }
          pendAt += frames;
          if (pendAt >= pendCap) flush();
        }
      } catch (e) { }
      return start.apply(this, arguments);
    };
    // Yosemite Arcade couldn't open its output on this TV: the page plays its own sound again.
    window.__arcadeNativeAudio = function (want) {
      on = !!want;
      for (var i = 0; i < taps.length; i++) try { taps[i].gain.value = on ? 0 : 1; } catch (e) { }
    };
  })();

  /* At document start nothing is parsed yet (not even <html>). Run fn now and
     on every parser step until it succeeds; stop at DOMContentLoaded. Done, it leaves nothing behind. */
  function whenParsed(fn) {
    if (fn()) return;
    var mo = new MutationObserver(function () { if (fn()) done(); });
    var last = function () { fn(); done(); };
    var done = function () { mo.disconnect(); document.removeEventListener('DOMContentLoaded', last); };
    mo.observe(document, { childList: true, subtree: true });
    document.addEventListener('DOMContentLoaded', last);
  }

  /* ---- 1. TV layout ------------------------------------------------------- */
  if (cfg.width > 0) {
    var want = 'width=' + cfg.width;
    var setViewport = function () {
      var head = document.head;
      if (!head) return false;
      var m = head.querySelector('meta[name="viewport"]');
      if (!m) { m = document.createElement('meta'); m.name = 'viewport'; head.appendChild(m); }
      if (m.content !== want) m.content = want;
      return true;
    };
    whenParsed(setViewport);
  }

  /* ---- 1b. An in-browser game's picture size -------------------------------- */
  // RetroArch in EmulatorJS makes its canvas as many pixels as the browser says the canvas covers on the device
  // (ResizeObserver's devicePixelContentBoxSize; without that, its size times devicePixelRatio). Under the wide
  // viewport that is 3200x1800 on a Fire TV and 2560x1440 on a Google TV, more than the 1080p these boxes draw
  // their apps at, and the Fire TV then showed a NES game at 46 frames a second (60 at 1920x1080, measured
  // 2026-12-25; the emulator itself needed 9 ms a frame either way). So on a TV both answers are held to a canvas
  // 1920 wide at most. A phone's page (no wide viewport) keeps its own.
  if (cfg.width > 0) (function () {
    var MAX = 1920;
    var own = Object.getOwnPropertyDescriptor(window, 'devicePixelRatio');
    var real = function () { try { return (own && own.get ? own.get.call(window) : 0) || 1; } catch (e) { return 1; } };
    var first = real();
    try {
      Object.defineProperty(window, 'devicePixelRatio', { configurable: true, get: function () {
        var r = own && own.get ? real() : first, w = window.innerWidth || cfg.width || 0;
        return w > 0 ? Math.min(r, MAX / w) : r;
      } });
    } catch (e) {}
    try {
      var proto = window.ResizeObserverEntry && window.ResizeObserverEntry.prototype;
      var box = proto && Object.getOwnPropertyDescriptor(proto, 'devicePixelContentBoxSize');
      if (box && box.get) Object.defineProperty(proto, 'devicePixelContentBoxSize', { configurable: true, get: function () {
        var b = box.get.call(this), t = this.target;
        if (!b || !b[0] || !t || t.tagName !== 'CANVAS' || b[0].inlineSize <= MAX) return b;
        var k = MAX / b[0].inlineSize;
        return [{ inlineSize: Math.round(b[0].inlineSize * k), blockSize: Math.round(b[0].blockSize * k) }];
      } });
    } catch (e) {}
  })();

  /* ---- 2 + 3. performance mode and focus highlight ------------------------ */
  /* RomM 5.5 keeps each person's settings under "user:<id>:settings...." and moves a plain "settings...." there as it
     loads; older RomM reads the plain name. Both are written: the plain one (older RomM, and a person RomM has no
     settings for yet) and every person's own that is already there. */
  var MOTION = 'settings.v2.reducedMotion', MOTION_OWN = /^user:\d+:settings\.v2\.reducedMotion$/;
  function motionKeys() {
    var out = [];
    for (var i = 0; i < localStorage.length; i++) { var k = localStorage.key(i) || ''; if (MOTION_OWN.test(k)) out.push(k); }
    return out;
  }
  function setReducedMotion(v) {
    localStorage.setItem(MOTION, v);
    motionKeys().forEach(function (k) { localStorage.setItem(k, v); });
  }
  try {
    if (cfg.perf) {
      // RomM's new-UI "reduced motion" switch: also skips the cover-morph view
      // transition, which can stall navigation in a TV WebView.
      setReducedMotion('true');
      localStorage.setItem('arcadeTv.setAnimations', '1');
    } else if (localStorage.getItem('arcadeTv.setAnimations')) {
      setReducedMotion('false'); // we turned it on; turn it back off
      localStorage.removeItem('arcadeTv.setAnimations');
    }
  } catch (e) { }
  var css =
    /* focus highlight: outline (not box-shadow) so it survives performance mode */
    ':focus-visible,html.arcade-tv :focus:not(input):not(textarea){outline:3px solid #c08cff!important;' +
    'outline-offset:3px!important;}' +
    'input:focus,textarea:focus{outline:2px solid #c08cff!important;outline-offset:1px!important;}';
  /* RomM 5.5.0-beta.3 dropped the "v2-" from its class names (r-v2-game-btn became r-game-btn). Every selector
     here is written the old way and stands for both spellings (both, and the style sheet through it), so a
     server on either keeps working. */
  function both(list) {
    return list.split(',').map(function (x) {
      return x.indexOf('r-v2-') < 0 ? x : x + ',' + x.replace(/r-v2-/g, 'r-');
    }).join(',');
  }
  /* performance mode's class names, one list each (the self-check, part 11, looks for them too) */
  /* decorative full-screen art and glows: the heaviest blurs */
  var PERF_ART = '.r-v2-ambient-art,.r-v2-bg__layer,.background-image,.r-v2-ejs__cover-glow,.r-v2-stream__cover-glow,' +
    '.r-box3d__shadow,.r-asset-preview__stage-backdrop';
  /* frosted glass: keep the panel colour, drop the live blur. Named one by one (RomM 5.4.1's
     rules that use backdrop-filter): a universal *,*::before,*::after rule made every style
     recalculation on a 20,000-element page ~7x slower (measured on a Google TV Streamer). */
  var PERF_GLASS = '.r-v2-surface,.r-tooltip,.r-slider-btn-group--tab,.r-combobox-field__panel,.r-date-cal,.r-dropzone__overlay,' +
    '.r-select__panel,.r-select__search,.r-menu__panel,.r-carousel--fullscreen,.r-dialog__panel,.r-drawer__scrim,' +
    '.r-drawer__panel,.r-table__header,.r-backend-banner,.r-v2-game-btn,.card-flags__chip,.sibling-badge,.r-v2-toast,' +
    '.r-v2-match__saving,.r-v2-new-version,.r-v2-upload,.r-v2-mp,.card-row__arrow,.r-btn--translucent,.backdrop-blur,' +
    '.backdrop-blur-sm,.backdrop-blur-md,.backdrop-filter,.mini-player,.r-pinned-toolbar::before,' +
    '.r-pinned-list-header::before,.r-v2-nav-bar::before,.console-root::after';
  /* blur-up image reveals and dimmed grids: show sharp straight away */
  var PERF_SHARP = '.v-img__img--preload,.game-cover__img--reveal,.match-grid__grid--dim,.match-grid__scrim';
  if (cfg.perf) {
    css +=
      PERF_ART + '{display:none!important;}' +
      ':root{--r-glass-bar-filter:none!important;}' +
      PERF_GLASS + '{backdrop-filter:none!important;-webkit-backdrop-filter:none!important;}' +
      PERF_SHARP + '{filter:none!important;}' +
      /* motion: RomM's own reduced-motion setting (set above) already shortens transitions */
      'html,body{scroll-behavior:auto!important;}';
  }
  var addStyle = function () {
    var root = document.head || document.documentElement;
    if (!root) return false;
    if (document.getElementById('arcade-tv-style')) return true;
    var st = document.createElement('style');
    st.id = 'arcade-tv-style';
    st.textContent = css.replace(/([^{}]+)\{/g, function (m, sels) { return both(sels) + '{'; });
    root.appendChild(st);
    document.documentElement.classList.add('arcade-tv');
    return true;
  };
  /* card action bar, when opened from the TV */
  css += '.r-gc.arcade-open .r-gc__overlay,.r-gc.arcade-open .r-v2-game-btn--action-status{opacity:1!important;}' +
    '.r-gc.arcade-open{outline:3px solid #c08cff!important;outline-offset:3px!important;}';

  /* in-browser games: EmulatorJS draws touch controls (the WebView says "Mobile"). Hidden on a TV; a phone or
     tablet (cfg.touch, decided by the shell's Device.touch) plays with them. */
  if (!cfg.touch) css += '.ejs_virtualGamepad_parent,.ejs_virtualGamepad_open{display:none!important;}';
  /* streaming-only: a TV can't download a game, so RomM's Download buttons would do nothing */
  css += '.r-v2-game-btn--action-download{display:none!important;}';
  /* an in-browser game fills the screen (6b): the player's box covers the page, and the boxes it sits in give up
     what would hold it inside them (a transform, a filter, a stacking order) */
  css += '.arcade-ejs-full{position:fixed!important;top:0!important;left:0!important;right:0!important;bottom:0!important;' +
    'width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;margin:0!important;' +
    'padding:0!important;border:0!important;border-radius:0!important;transform:none!important;' +
    'z-index:2147483000!important;background:#000!important;}' +
    '.arcade-ejs-up{transform:none!important;filter:none!important;backdrop-filter:none!important;' +
    '-webkit-backdrop-filter:none!important;perspective:none!important;contain:none!important;' +
    'will-change:auto!important;z-index:auto!important;isolation:auto!important;opacity:1!important;}' +
    'html.arcade-ejs-on,html.arcade-ejs-on body{overflow:hidden!important;}' +
    '.arcade-ejs-full.arcade-ejs-under{z-index:auto!important;}';

  whenParsed(addStyle);

  /* ---- 4. remote / shell helpers ------------------------------------------ */

  var FOCUSABLE = 'a[href],button:not([disabled]),input:not([disabled]),' +
    'select:not([disabled]),textarea:not([disabled]),[tabindex]:not([tabindex="-1"])';
  var ARROWS = { ArrowUp: 1, ArrowDown: 1, ArrowLeft: 1, ArrowRight: 1 };

  function visible(el) {
    var r = el.getBoundingClientRect();
    if (r.width < 4 || r.height < 4) return false;
    if (r.bottom < 0 || r.top > innerHeight || r.right < 0 || r.left > innerWidth) return false;
    var cs = getComputedStyle(el);
    return cs.visibility !== 'hidden' && cs.display !== 'none' && cs.opacity !== '0';
  }

  function firstFocusable() {
    var scopes = [document.querySelector('[role="dialog"]'), document.querySelector('main'), document.body];
    for (var s = 0; s < scopes.length; s++) {
      if (!scopes[s]) continue;
      var list = scopes[s].querySelectorAll(FOCUSABLE);
      for (var i = 0; i < list.length; i++) if (visible(list[i])) return list[i];
    }
    return null;
  }

  // Remote arrows with nothing focused: give RomM's spatial nav a starting point.
  window.addEventListener('keydown', function (e) {
    if (!ARROWS[e.key]) return;
    // only real presses with nothing focused (aimed at the page itself, not at an element)
    if (e.target !== document.body && e.target !== document.documentElement && e.target !== document) return;
    var a = document.activeElement;
    if (a && a !== document.body && a !== document.documentElement) return;
    var el = firstFocusable();
    if (el) {
      el.focus({ preventScroll: false });
      e.preventDefault();
      e.stopImmediatePropagation();
    }
  }, true);

  // RomM's turning 3D cover on a game's page takes every arrow for itself (they turn the box), so a remote
  // that lands on it never leaves: the arrows move on to the nearest thing in that direction instead, and
  // where there is none the press does nothing.
  function nearest(from, key) {
    var f = from.getBoundingClientRect(), fx = f.left + f.width / 2, fy = f.top + f.height / 2;
    var list = document.querySelectorAll(FOCUSABLE), best = null, bestD = 1e12;
    for (var i = 0; i < list.length; i++) {
      var el = list[i];
      if (el === from || from.contains(el) || !visible(el)) continue;
      var r = el.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + r.height / 2;
      var along = key === 'ArrowRight' ? r.left - f.right : key === 'ArrowLeft' ? f.left - r.right
        : key === 'ArrowDown' ? r.top - f.bottom : f.top - r.bottom;
      if (along < -4) continue; // not on that side
      var across = key === 'ArrowRight' || key === 'ArrowLeft' ? Math.abs(y - fy) : Math.abs(x - fx);
      var d = Math.max(along, 0) + across * 2;
      if (d < bestD) { bestD = d; best = el; }
    }
    return best;
  }
  window.addEventListener('keydown', function (e) {
    if (!ARROWS[e.key]) return;
    var a = document.activeElement;
    var box = a && a.closest ? a.closest('.r-box3d') : null;
    if (!box) return;
    var el = nearest(box, e.key);
    if (el) el.focus({ preventScroll: false });
    e.preventDefault();
    e.stopImmediatePropagation();
  }, true);

  /* ---- 5. game-card actions ----------------------------------------------- */
  var ORDER = ['stream', 'play', 'favorite', 'collection', 'more', 'status'];
  var openCard = null;

  function focusedCard() {
    var a = document.activeElement;
    return a && a.closest ? a.closest('.r-gc') : null;
  }
  function cardButtons(card) {
    var out = [];
    ORDER.forEach(function (name) {
      var b = card.querySelector(both('button.r-v2-game-btn--action-' + name));
      if (b && !b.disabled) out.push(b);
    });
    return out;
  }
  function closeCard(refocus) {
    if (!openCard) return;
    var card = openCard;
    openCard = null;
    card.classList.remove('arcade-open');
    if (refocus) card.focus();
  }
  function openActions() {
    var card = openCard || focusedCard();
    if (!card) return false;
    var btns = cardButtons(card);
    if (!btns.length) return false;
    openCard = card;
    card.classList.add('arcade-open');
    btns[0].focus();
    return true;
  }
  function quickPlay() {
    var card = focusedCard();
    if (!card) return false;
    var b = card.querySelector(both('button.r-v2-game-btn--action-stream')) ||
      card.querySelector(both('button.r-v2-game-btn--action-play'));
    if (!b) return false;
    b.click();
    return true;
  }
  window.__arcadeCardActions = function () { return openActions() ? 'opened' : 'none'; };

  // Controller X / Y come from RomM's own gamepad loop as gamepad:buttondown.
  window.addEventListener('gamepad:buttondown', function (e) {
    var name = e.detail && e.detail.name;
    if (name === 'x') { if (openCard) closeCard(true); else openActions(); }
    else if (name === 'y') { if (!openCard) quickPlay(); }
  });

  // While the bar is open, arrows/Escape stay inside it (capture: before RomM).
  window.addEventListener('keydown', function (e) {
    if (!openCard) return;
    var btns = cardButtons(openCard);
    var i = btns.indexOf(document.activeElement);
    if (i < 0) return; // focus left the bar (e.g. RomM's menu opened): let RomM handle it
    var step = 0;
    if (e.key === 'ArrowRight' || e.key === 'ArrowDown') step = 1;
    else if (e.key === 'ArrowLeft' || e.key === 'ArrowUp') step = -1;
    else if (e.key === 'Escape') {
      closeCard(true);
      e.preventDefault(); e.stopImmediatePropagation();
      return;
    } else return;
    btns[(i + step + btns.length) % btns.length].focus();
    e.preventDefault(); e.stopImmediatePropagation();
  }, true);

  // Close the bar once focus moves somewhere else entirely (RomM menus excepted).
  document.addEventListener('focusin', function (e) {
    if (!openCard) return;
    var t = e.target;
    if (openCard.contains(t)) return;
    if (t.closest && t.closest('.v-overlay, [role="menu"], [role="dialog"]')) return;
    closeCard(false);
  });

  /* ---- 6. in-game controls: the game's own buttons, for the shell's game menu ---
     In-browser games (EmulatorJS): its menu bar, whose Save State RomM stores on the server.
     (Streams play in the app's own player, never on this page.) */

  function isPlayer() { return /^\/rom\/\d+\/(ejs|jsdos)\/?$/.test(location.pathname); }
  /* Route changes: RomM's router moves with pushState / replaceState, Back with popstate (9 tells each), and a full
     load runs this script afresh. What matters only on an in-browser game's page waits for these instead of polling
     every page of RomM for the page's whole life. */
  var routeWatchers = [];
  function onRoute(fn) { routeWatchers.push(fn); fn(); }
  function routeChanged() { for (var i = 0; i < routeWatchers.length; i++) try { routeWatchers[i](); } catch (e) { } }
  /* A poll that runs only while an in-browser game's page is up: started and stopped at route changes, with one last
     tick after leaving, so whatever it did there comes off. */
  function whilePlayer(ms, tick) {
    var t = null;
    onRoute(function () {
      if (isPlayer()) { if (!t) t = setInterval(tick, ms); return; }
      if (t) { clearInterval(t); t = null; tick(); }
    });
  }
  function emulator() { var e = window.EJS_emulator; return e && e.started ? e : null; }
  // EmulatorJS's menu bar (RomM relabels some buttons and adds its own "Save and quit" / "Quit").
  // Labels are matched without case; the settings menus reuse the same classes, so only
  // buttons that are actually shown count.
  function shown(b) { return !!b && b.style.display !== 'none' && getComputedStyle(b).display !== 'none'; }
  function ejsButton() {
    var want = {};
    for (var a = 0; a < arguments.length; a++) want[arguments[a].toLowerCase()] = true;
    var list = document.querySelectorAll('.ejs_menu_bar .ejs_menu_button, .ejs_menu_bar button');
    for (var i = 0; i < list.length; i++) {
      var b = list[i];
      var label = (b.getAttribute('aria-label') || b.title || (b.innerText || '').trim()).toLowerCase();
      if (want[label] && shown(b)) return b;
    }
    return null;
  }
  /* RomM writes every label of that bar in the website's language (EJS_Buttons' displayName, its own three by
     i18n), so a button is found first by what no language changes, and by its English label only when that is gone:
     - EmulatorJS's own (Save State, Load State): its list of them, EJS_emulator.elements.bottomBar (RomM reads it too);
     - Mute and Unmute: the two buttons of its volume box, in that order;
     - RomM's own three (Load latest state, Quit, Save and quit) carry no class of their own: by their drawing.
       RomM's Quit is drawn like EmulatorJS's own exit button (kept hidden), so EmulatorJS's buttons never count. */
  function ejsOwn(key) {
    var e = window.EJS_emulator, bar = e && e.elements && e.elements.bottomBar, b = bar && bar[key] && bar[key][0];
    if (Array.isArray(b)) b = b[0]; // (some are kept as [button, icon, text])
    if (b && b.nodeType === 1 && document.contains(b) && shown(b)) return b;
    return ejsDrawn(key);
  }
  // EmulatorJS's own table of its buttons (defaultButtonOptions) names each one's drawing; the button in the bar
  // that carries the same drawing is that button, whatever its label says (RomM's build keeps no list of them).
  function drawingOf(html) { var m = /\sd="([^"]{12,40})/.exec(String(html || '')); return m ? m[1].replace(/\s+/g, ' ') : ''; }
  function ejsDrawn(key) {
    var e = window.EJS_emulator, o = e && e.defaultButtonOptions && e.defaultButtonOptions[key], want = drawingOf(o && o.icon);
    if (!want) return null;
    var list = document.querySelectorAll('.ejs_menu_bar .ejs_menu_button');
    for (var i = 0; i < list.length; i++) if (shown(list[i]) && drawingOf(list[i].innerHTML) === want) return list[i];
    return null;
  }
  function volumeButton(n) {
    var list = document.querySelectorAll('.ejs_menu_bar .ejs_volume_parent .ejs_menu_button');
    return list.length === 2 && shown(list[n]) ? list[n] : null;
  }
  var ROMM_DRAWN = { latest: 'M12,7L17,12H14V16H10V12H7L12,7', quit: 'M 14.000061 7.636414', saveQuit: 'M17,3H5A2,2 0 0,0 3,5V19' };
  function rommButton(drawing) {
    var e = window.EJS_emulator, bar = (e && e.elements && e.elements.bottomBar) || {}, theirs = [];
    for (var k in bar) if (Array.isArray(bar[k])) for (var j = 0; j < bar[k].length; j++) theirs.push(Array.isArray(bar[k][j]) ? bar[k][j][0] : bar[k][j]);
    var list = document.querySelectorAll('.ejs_menu_bar .ejs_menu_button');
    for (var i = 0; i < list.length; i++) {
      if (theirs.indexOf(list[i]) < 0 && list[i].innerHTML.indexOf(drawing) >= 0 && shown(list[i])) return list[i];
    }
    return null;
  }
  var SAVE = ['Save State', 'Save state'], LOAD = ['Load State', 'Load latest state'];
  var CONTROLS = {
    save: { own: function () { return ejsOwn('saveState'); }, labels: SAVE },
    load: { own: function () { return rommButton(ROMM_DRAWN.latest) || ejsOwn('loadState'); }, labels: LOAD }, // (the latest first, as it stands in the bar)
    mute: { own: function () { return volumeButton(0); }, labels: ['Mute'] },
    unmute: { own: function () { return volumeButton(1); }, labels: ['Unmute'] },
    saveExit: { own: function () { return rommButton(ROMM_DRAWN.saveQuit); }, labels: ['Save and quit'] },
    stop: { own: function () { return rommButton(ROMM_DRAWN.quit); }, labels: ['Quit'] }
  };
  function controlOwn(name) { try { return CONTROLS[name].own(); } catch (err) { return null; } }
  function control(name) { return CONTROLS[name] ? controlOwn(name) || ejsButton.apply(null, CONTROLS[name].labels) : null; }
  // RomM stores EmulatorJS saves and states with requests to /api/snapshots (5.5: a save state goes up as one
  // snapshot, with the game's in-game save beside it), /api/states and /api/saves: count the ones in flight, so
  // "Save and quit" leaves only once the state is stored. Up to 0.27.55 only the last two were counted, so the wait
  // missed 5.5's snapshot push.
  // A push RomM refuses is said in the app (savefail), not only in the event log: RomM itself shows a note on a
  // page that Save and quit is just leaving (and reloads as it goes, so the word is sent at once). A 409 that carries
  // a branch is stored (RomM made it a branch and says so itself). Three refusals RomM mends and sends again itself
  // (5.5.0-beta.3, pending-asset: 409 hardcore_downgrade, 404 "Parent snapshot not found", 400 with "missing"): one
  // of those is said only when nothing was stored after it within a moment. No answer at all (status 0: the page
  // went, or no network) is RomM's to keep for later, not said.
  var uploads = 0;
  (function () {
    var isUpload = function (method, url) {
      return /^(POST|PUT|PATCH)$/i.test(method || '') && /\/api\/(snapshots|states|saves)\b/.test(String(url));
    };
    var refused = 0, refusedTimer = null;
    var answered = function (status, body) {
      if ((status >= 200 && status < 300) || (status === 409 && /"branch"/.test(body || ''))) {
        refused = 0;
        if (refusedTimer) { clearTimeout(refusedTimer); refusedTimer = null; }
        return;
      }
      if (!status) return;
      refused = status;
      console.log('[arcade] RomM refused a save upload: ' + status + ' ' + String(body || '').slice(0, 160));
      if (refusedTimer) clearTimeout(refusedTimer);
      var mended = status === 409 && /hardcore_downgrade/.test(body || '') || status === 404 && /Parent snapshot not found/.test(body || '')
        || status === 400 && /"missing"/.test(body || '');
      if (!mended) {
        refusedTimer = null;
        refused = 0;
        try { ArcadeTV.postMessage('savefail:' + status); } catch (e) { }
        return;
      }
      refusedTimer = setTimeout(function tell() {
        if (uploads > 0) { refusedTimer = setTimeout(tell, 1000); return; } // a try again in flight: its answer decides
        refusedTimer = null;
        if (!refused) return;
        try { ArcadeTV.postMessage('savefail:' + refused); } catch (e) { }
        refused = 0;
      }, 2500);
    };
    var origFetch = window.fetch;
    if (origFetch) window.fetch = function (input, init) {
      var url = typeof input === 'string' ? input : input && input.url;
      var method = (init && init.method) || (input && input.method) || 'GET';
      if (!isUpload(method, url)) return origFetch.apply(this, arguments);
      uploads++;
      return origFetch.apply(this, arguments).then(function (r) {
        try {
          if (r.ok) answered(r.status, '');
          else r.clone().text().then(function (t) { answered(r.status, t); }, function () { answered(r.status, ''); });
        } catch (e) { }
        return r;
      }).finally(function () { uploads--; });
    };
    var open = XMLHttpRequest.prototype.open, send = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function (method, url) {
      this.__arcadeUpload = isUpload(method, url);
      return open.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function () {
      if (this.__arcadeUpload) {
        uploads++;
        this.addEventListener('loadend', function () {
          uploads--;
          var body = '';
          try { body = this.responseType === '' || this.responseType === 'text' ? this.responseText : JSON.stringify(this.response); } catch (e) { }
          answered(this.status, body);
        });
      }
      return send.apply(this, arguments);
    };
  })();
  /* A stream's save archive in the emulator's own in-game save (6d explains how it got there): EmulatorJS keeps that
     file in the page's storage (IndexedDB, /data/saves), so it outlived the game, and every later Save and quit of the
     game on this device sent it back as the save and was refused (422), even with nothing picked. A zip is never an
     in-game save: it is taken out of the emulator, in the first 30 s of a game (after RomM has put in what it
     picked) and before the app presses Save state or Save and quit. (RomM 5.6's PSP saves are zips, but never in
     this file: its player unpacks them into the game's save folders, and that emulator keeps no such file.) */
  function noZipSave() {
    var e = emulator(), g = e && e.gameManager, fs = g && g.FS;
    if (!fs || typeof g.getSaveFilePath !== 'function') return;
    try {
      var path = g.getSaveFilePath();
      if (!path || !fs.analyzePath(path).exists) return;
      var head = new Uint8Array(4), f = fs.open(path, 'r'), n = 0;
      try { n = fs.read(f, head, 0, 4, 0); } finally { fs.close(f); }
      if (n === 4 && head[0] === 0x50 && head[1] === 0x4b && head[2] === 3 && head[3] === 4) {
        fs.unlink(path);
        console.log('[arcade] in-browser game: its in-game save was a stream save archive (a zip): taken out of the emulator');
      }
    } catch (err) { }
  }
  function leavePlayer() {
    // back to the game's page the way RomM itself leaves its player
    var m = location.pathname.match(/^\/rom\/(\d+)\//);
    if (history.length > 1) history.back(); else location.replace(m ? '/rom/' + m[1] : '/');
  }
  function playerControls() {
    var out = {};
    if (!emulator()) return out;
    out.save = !!control('save');
    out.load = !!control('load');
    out.mute = !!control('mute');
    out.unmute = !!control('unmute');
    out.saveExit = !!control('saveExit') || out.save;
    out.stop = true;
    return out;
  }
  function playerDo(name) {
    var e = emulator();
    if (!e) return 'none';
    if (name === 'stop') {
      var q = control('stop'); // RomM's own quit, if it has one
      if (q) q.click(); else leavePlayer();
      return 'done';
    }
    if (name === 'saveExit' || name === 'save') noZipSave();
    if (name === 'saveExit') {
      if (e.paused) e.play(); // the state is taken from the running game
      var sq = control('saveExit'); // RomM's own: saves to the server, then leaves
      if (sq) { sq.click(); return 'done'; }
      // (RomM 5.4.1 to 5.5.2 always has its own; what follows runs only if a later RomM drops it)
      var s = control('save');
      if (!s) return 'none';
      var started = Date.now();
      s.click();
      // wait for RomM to store it (at most 15 s), then leave
      var t = setInterval(function () {
        var waited = Date.now() - started;
        if ((waited > 800 && uploads === 0) || waited > 15000) {
          clearInterval(t);
          if (uploads > 0) console.log('[arcade] Save and quit: left after 15 s with the save still uploading');
          leavePlayer();
        }
      }, 200);
      return 'done';
    }
    var b = name === 'save' || name === 'load' || name === 'mute' || name === 'unmute' ? control(name) : null;
    if (!b) return 'none';
    if ((name === 'save' || name === 'load') && e.paused) e.play();
    b.click();
    return 'done';
  }  /* The shell pauses an in-browser game while its menu is open. */
  var pausedByMenu = false;
  window.__arcadeGamePause = function (on) {
    var e = emulator();
    if (!e) return 'none';
    if (on && !e.paused) { e.pause(); pausedByMenu = true; }
    else if (!on && pausedByMenu) { if (e.paused) e.play(); pausedByMenu = false; }
    return 'ok';
  };

  /* What the in-game menu can offer right now, e.g. {"save":true,...,"volume":70}. */
  window.__arcadeStreamControls = function () {
    return JSON.stringify(isPlayer() ? playerControls() : {});
  };
  window.__arcadeStreamDo = function (name) {
    return isPlayer() ? playerDo(name) : 'none';
  };

  /* Play time: RomM sends it with a keepalive POST /api/play-sessions as you leave an in-browser game,
     during its own page reload, and this TV's WebView fails that request ("Failed to fetch"). Keep a
     failed one and send it again, normally, once the page is back (only when it really failed). */
  /* Play time only for a game that ran: RomM's EmulatorJS page starts its play-time clock when Play is pressed, not
     when the game starts, and sends it as the page is left; RomM then marks the game played (first in Continue
     playing). A game that never started here (N64 on a 32-bit TV, refused below and streamed instead; left before
     START GAME) sent one all the same. So a play session from an EmulatorJS visit whose emulator never started is
     not sent. Other players (DOS, Flash, ...) are left as RomM has them. */
  var ejsVisit = null; // the latest EmulatorJS player visit: {rom, ran, left}
  function ejsWatch() {
    var m = location.pathname.match(/^\/rom\/(\d+)\/ejs\/?$/);
    if (!m) { if (ejsVisit) ejsVisit.left = true; return; }
    if (!ejsVisit || ejsVisit.rom !== m[1] || ejsVisit.left) ejsVisit = { rom: m[1], ran: false, left: false };
    if (emulator()) ejsVisit.ran = true;
  }
  function neverRan(body) {
    ejsWatch();
    var v = ejsVisit, s = null;
    if (!v || v.ran) return false;
    try { s = sessionIn(JSON.parse(String(body)), 0); } catch (e) { }
    return !!s && String(s.rom_id) === v.rom;
  }
  window.addEventListener('popstate', ejsWatch);
  try {
    var KEY = 'arcade.playSessions', realFetch = window.fetch;
    window.fetch = function (input, init) {
      var url = typeof input === 'string' ? input : (input && input.url) || '';
      var session = /\/api\/play-sessions$/.test(url.split('?')[0]) && init && String(init.method || '').toUpperCase() === 'POST' && init.body;
      if (session && neverRan(init.body)) {
        console.log('[arcade] play time not sent: the game never started on this page');
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      var p = realFetch.apply(this, arguments);
      if (session && init.keepalive) {
        return p.catch(function (err) {
          try { localStorage.setItem(KEY, JSON.stringify({ body: String(init.body), at: Date.now() })); } catch (e) { }
          throw err;
        });
      }
      return p;
    };
    // the first session in a play-sessions body: an object with rom_id and start_time, however RomM nests it
    var sessionIn = function (v, depth) {
      if (!v || typeof v !== 'object' || depth > 3) return null;
      if (v.rom_id != null && v.start_time) return v;
      var keys = Object.keys(v);
      for (var i = 0; i < keys.length; i++) { var s = sessionIn(v[keys[i]], depth + 1); if (s) return s; }
      return null;
    };
    var when = function (t) { // a time RomM wrote without a zone is UTC
      t = String(t || '');
      return Date.parse(/(Z|[+-]\d\d:?\d\d)$/.test(t) ? t : t + 'Z');
    };
    var resend = function () {
      var raw = localStorage.getItem(KEY);
      if (!raw) return;
      var saved = JSON.parse(raw);
      if (!saved || Date.now() - saved.at > 6 * 3600e3) { localStorage.removeItem(KEY); return; }
      var csrf = (document.cookie.match(/(?:^|; )romm_csrftoken=([^;]+)/) || [])[1];
      var headers = { 'Content-Type': 'application/json' };
      if (csrf) headers['x-csrftoken'] = decodeURIComponent(csrf);
      var send = function () {
        realFetch('/api/play-sessions', { method: 'POST', credentials: 'same-origin', headers: headers, body: saved.body })
          .then(function (r) {
            if (r.ok || (r.status >= 400 && r.status < 500)) localStorage.removeItem(KEY); // sent, or never will be
            console.log('[arcade] play time sent again after a failed keepalive: ' + r.status);
          }).catch(function () { });
      };
      // "Failed to fetch" doesn't prove RomM didn't get it: a session of that game starting at that moment already
      // in RomM's list means it did, and it isn't counted twice (WL-D11)
      var s = null;
      try { s = sessionIn(JSON.parse(saved.body), 0); } catch (e) { }
      var start = s ? when(s.start_time) : NaN;
      if (isNaN(start)) { send(); return; }
      realFetch('/api/play-sessions?rom_id=' + encodeURIComponent(s.rom_id) + '&limit=1000', { credentials: 'same-origin' })
        .then(function (r) { return r.ok ? r.json() : null; })
        .then(function (list) {
          var items = Array.isArray(list) ? list : list && list.items;
          for (var i = 0; items && i < items.length; i++) {
            if (items[i] && Math.abs(when(items[i].start_time) - start) < 2000) {
              localStorage.removeItem(KEY);
              console.log('[arcade] play time had reached RomM after all: not sent again');
              return;
            }
          }
          send();
        }).catch(function () { }); // no answer: kept for the next load
    };
    setTimeout(resend, 4000);
  } catch (e) { }

  /* In-browser games ran at ~30% speed on the TV (Link's Awakening DX: 17 of 59.7 frames a second, page
     65% idle, 180 fps on fast-forward). RetroArch's audio sync paced the game by how fast its 64 ms audio
     buffer drains, and a TV's audio output takes sound in ~170 ms blocks, so the buffer looked full and the
     emulator waited. With audio sync off the screen's refresh paces it (measured: 59.6 fps). EmulatorJS adds
     window.EJS_retroarchOpts to RetroArch's config at start. */
  try {
    var ra = window.EJS_retroarchOpts && typeof window.EJS_retroarchOpts === 'object' && !Array.isArray(window.EJS_retroarchOpts)
      ? window.EJS_retroarchOpts : {};
    ra.audio_sync = false;
    window.EJS_retroarchOpts = ra;
  } catch (e) { }

  /* In-browser games on a TV: EmulatorJS thinks it's on a phone (the WebView says
     "Mobile") and draws touch controls over the game; and when the browser won't
     let it start by itself it shows START GAME, which isn't focusable, so the
     remote's OK went nowhere. OK presses it. */
  /* RomM adds EmulatorJS's loader script and sets the game's settings (window.EJS_core,
     EJS_gameUrl...) in separate steps. When the loader is already cached (any second
     play) it can run first and start an emulator with no game and no core: START GAME
     then fails with "Error downloading core (undefined...)". Hold the loader back until
     the settings are there. */
  var ejsLoaded = false; // EmulatorJS's loader went into this page (6b: from then on the game fills the screen)
  (function () {
    var isLoader = function (n) {
      return n && n.tagName === 'SCRIPT' && /emulatorjs.*\/loader\.js|\/loader\.js(\?|$)/.test(n.src || '');
    };
    var ready = function () { return !!(window.EJS_gameUrl && window.EJS_core && window.EJS_player); };
    /* Cores that can't start in a 32-bit web view: the N64 core asks for more WebAssembly memory
       than a 32-bit page process can reserve ("Out of memory: Cannot allocate Wasm memory"; on a
       busy TV it churns for minutes first). On such TVs don't start them: the shell offers the
       server's stream instead. */
    var TOO_BIG_32 = { mupen64plus_next: 'N64', parallel_n64: 'N64' };
    var tooBig = function () { return cfg.wasm32 && TOO_BIG_32[window.EJS_core]; };
    var refuse = function () {
      var system = TOO_BIG_32[window.EJS_core], player = location.pathname;
      if (typeof ArcadeTV !== 'undefined') {
        try { ArcadeTV.postMessage('toobig:' + system + ':' + player); return; } catch (e) { }
      }
      /* No bridge to the shell (the controller bridge is off, or this web view is too old for it): nobody can offer
         the stream, and the loader is held back, so RomM's player would load for ever. Say so in the event log and go
         back to the game's own page. */
      console.log('[arcade] ' + system + " can't run in this browser (32-bit) and the controller bridge is off: back to the game's page");
      var m = player.match(/^(\/rom\/\d+)\//);
      setTimeout(function () {
        if (location.pathname !== player) return; // left meanwhile
        if (m) go(m[1], true); else history.back();
      }, 0);
    };
    var hold = function (insert, parent, args) {
      var page = location.pathname, waited = 0, t = setInterval(function () {
        waited += 50;
        if (location.pathname !== page || ready() || waited > 10000) {
          clearInterval(t);
          // the player page was left meanwhile: its loader goes into no other page (on one that isn't a player it
          // starts an emulator with no game: "Error downloading core (undefined...)"; another game's has its own)
          if (location.pathname !== page || !isPlayer()) return;
          if (tooBig()) refuse(); else { ejsLoaded = true; noFullscreenRequest(); insert.apply(parent, args); }
        }
      }, 50);
    };
    ['appendChild', 'insertBefore'].forEach(function (m) {
      var orig = Node.prototype[m];
      Node.prototype[m] = function (node) {
        if (isLoader(node) && !ready()) { hold(orig, this, arguments); return node; }
        if (isLoader(node) && tooBig()) { refuse(); return node; }
        if (isLoader(node)) { ejsLoaded = true; noFullscreenRequest(); }
        return orig.apply(this, arguments);
      };
    });
  })();

  window.addEventListener('keydown', function (e) {
    if (e.key !== 'Enter' || !isPlayer()) return;
    var start = document.querySelector('.ejs_start_button');
    if (!start || !start.offsetParent) return;
    start.click();
    e.preventDefault();
    e.stopImmediatePropagation();
  }, true);

  /* ---- 6b. an in-browser game fills the screen ----------------------------------------------
     EmulatorJS asks for full screen when the game starts. Chromium grants that only right after a real press, and
     the app's own start (6c: arcadeplay, a controller's Start) is a script's click: the request was refused
     ("Permissions check failed") and the game stayed small inside RomM's page. So the request is turned off and the
     player's box covers the whole page instead, the same picture full screen gave (the game keeps its shape inside
     it). EmulatorJS's menu bar and a phone's touch pad sit inside that box and stay; the game menu is the app's own.
     A dialog RomM opens outside the box (a question on Quit) shows above it. */
  function noFullscreenRequest() { // also just before the loader goes in: RomM may have deleted these after a game
    ['EJS_fullscreenOnLoaded', 'EJS_fullscreenOnLoad'].forEach(function (k) {
      try {
        var d = Object.getOwnPropertyDescriptor(window, k);
        if (!d || !d.get) Object.defineProperty(window, k, { configurable: true, get: function () { return false; }, set: function () { } });
      } catch (e) { }
    });
  }
  noFullscreenRequest();
  (function () {
    var box = null;
    var undo = function () {
      if (!box) return;
      box.classList.remove('arcade-ejs-full', 'arcade-ejs-under');
      var up = document.querySelectorAll('.arcade-ejs-up');
      for (var i = 0; i < up.length; i++) up[i].classList.remove('arcade-ejs-up');
      document.documentElement.classList.remove('arcade-ejs-on');
      box = null;
    };
    // EmulatorJS has built its player in the box (its start button, the game's canvas): not RomM's launch screen
    var built = function (el) {
      return el.classList.contains('ejs_parent') || !!el.querySelector('.ejs_game,.ejs_start_button,canvas');
    };
    var dialogOutside = function () {
      var ds = document.querySelectorAll('[role="dialog"],[role="alertdialog"]');
      for (var i = 0; i < ds.length; i++) if (!box.contains(ds[i]) && visible(ds[i])) return true;
      return false;
    };
    whilePlayer(300, function () { // (EmulatorJS builds its player some time after the route: polled while there)
      if (!isPlayer()) ejsLoaded = false;
      var sel = isPlayer() && typeof window.EJS_player === 'string' ? window.EJS_player : null;
      var el = null;
      try { el = sel && (ejsLoaded || emulator()) ? document.querySelector(sel) : null; } catch (e) { }
      if (el && !(el.isConnected && built(el))) el = null;
      if (el && el === box) { el.classList.toggle('arcade-ejs-under', dialogOutside()); return; }
      undo();
      if (!el) return;
      box = el;
      el.classList.add('arcade-ejs-full');
      for (var p = el.parentElement; p && p !== document.documentElement; p = p.parentElement) p.classList.add('arcade-ejs-up');
      document.documentElement.classList.add('arcade-ejs-on');
      try { window.dispatchEvent(new Event('resize')); } catch (e) { } // EmulatorJS sizes its canvas on resize
      console.log('[arcade] in-browser game fills the screen');
    });
  })();

  /* ---- 6c. Yosemite Arcade's game page starts the game itself ----------------------------
     Library.playOnTv opens /rom/ID/ejs?arcadeplay=1: RomM's launch screen (states, Play) is skipped by pressing
     its Play as soon as it shows (with what the launch screen picked: RomM's newest, or 6d's). The marker is
     removed at once, so RomM's own Quit reload doesn't start the game again. On the launch screen a controller's
     Start also means Play. */
  (function () {
    /* RomM's Play on a launch screen, by its class (its word follows the website's language): the EmulatorJS
       screen's in-browser one (never the "on this device" one a computer with an emulator gets beside it, or alone
       on .r-ejs__solo), another player's own. The English word only when the classes are gone. */
    function playButton() {
      var own = document.querySelectorAll(both('.r-v2-ejs__play,.r-v2-player__play')), here = [];
      for (var o = 0; o < own.length; o++) {
        if (own[o].offsetParent && !own[o].closest(both('.r-v2-ejs__solo'))) here.push(own[o]);
      }
      for (var h = 0; h < here.length; h++) if (/ejs__play--secondary/.test(here[h].className)) return here[h];
      if (here.length === 1) return here[0];
      var bs = document.querySelectorAll('button');
      for (var i = 0; i < bs.length; i++) {
        if (bs[i].offsetParent && (bs[i].textContent || '').trim() === 'Play') return bs[i];
      }
      return null;
    }
    // RomM's Play once the launch screen has settled what it starts from (6d), still on the launch screen
    function pressPlay() {
      pickUsable(function () {
        var p = isPlayer() && !emulator() ? playButton() : null;
        if (p) p.click();
      });
    }
    // Also called by the app after it sent a live page to that address (the script isn't loaded again then).
    var run = 0;
    function autoPlay() {
      if (!(isPlayer() && /[?&]arcadeplay=1/.test(location.search))) return;
      var mine = ++run, tries = 0;
      try { history.replaceState(history.state, '', location.pathname); } catch (e) { }
      var tick = function () {
        if (mine !== run || !isPlayer() || emulator()) return;
        if (++tries > 60) { missing("Play on this TV found no Play button it could press on RomM's player page"); return; }
        var p = playButton();
        // (an EmulatorJS launch screen waits for its save panel, 6d; DOS's has none)
        if (p && !p.disabled && (launchUi() || !isEjsLaunch() || tries > 12)) { pressPlay(); return; }
        setTimeout(tick, 250);
      };
      setTimeout(tick, 250);
    }
    window.__arcadeAutoPlay = autoPlay;
    autoPlay();
    window.addEventListener('gamepad:buttondown', function (e) {
      var d = e.detail || {};
      if (!isPlayer() || emulator() || (d.button !== 9 && d.index !== 9 && d.name !== 'start')) return;
      if (playButton()) pressPlay();
    });
    // RomM's Start opens its account menu with a click: on the launch screen, Start means Play instead
    window.addEventListener('click', function (e) {
      if (e.isTrusted || !isPlayer() || emulator()) return;
      var t = e.target;
      if (!t || !t.closest || !t.closest('[aria-label^="Account menu"]')) return;
      if (!playButton()) return;
      e.preventDefault();
      e.stopImmediatePropagation();
      pressPlay();
    }, true);
  })();

  /* ---- 6d. the launch screen never starts a game from a stream's save archive ---------------------
     RomM 5.5.0-beta.3's launch screen resumes from the newest save or state of this game, whatever made it. For a
     game played on a stream seat that is the seat's save archive, "<rom> [retroarch <date>].saves.zip" (every
     .zip save on this server is one: RetroArch, Dolphin, Eden, Azahar, Cemu, Vita3K). RomM's player writes the
     zip's bytes into the emulator's in-game save, and its Save and quit sends them back beside the state as the
     game's save: RomM refuses that snapshot (422: the save "is not a SINGLE unit"), so the state was never stored
     (Contra, Battle City, Zanac on 2026-12-10), and a game with a battery save got a zip for one.
     So once each time the launch screen shows, when its pick is a .zip save, it picks instead the newest save or
     state this game's in-browser emulator can use (states RomM greys out for another core are never taken; a
     state wins a tie, as in RomM), else RomM's own "no save" (the card's clear), all with RomM's own controls.
     The player can pick anything after that. Dates come from RomM's /api/saves and /api/states (the rows show
     only "2 hours ago"). Watched as a RomM request (design/upstream/watch.md).
     RomM 5.6's in-browser PSP emulator keeps real saves, and they are zips too (the game's save folders as
     "<rom>.zip"; its player unpacks them onto the memory stick instead of writing them into the in-game save). Two
     things RomM itself writes tell them from a seat's archive, and a zip save is started from only with both: its
     name does not end in ".saves.zip" (RomM's own mark of a seat's archive, kept through a rename), and RomM's list
     of the game's saves says the in-browser PSP emulator made it ("emulator": "ppsspp", the name RomM's player files
     its saves under). Any other zip, or one the list says nothing of, is kept out as before. */
  var ZIP = /\.zip$/i, SEAT_ARCHIVE = /\.saves\.zip$/i, BROWSER_ZIPS = { ppsspp: true };
  // Whether the in-browser emulator can't start from that save. madeBy: RomM's "emulator" for it (/api/saves), if read.
  function archiveSave(name, madeBy) {
    if (!ZIP.test(name)) return false;
    return SEAT_ARCHIVE.test(name) || BROWSER_ZIPS[String(madeBy || '').toLowerCase()] !== true;
  }
  function isEjsLaunch() { return /^\/rom\/\d+\/ejs\/?$/.test(location.pathname) && !emulator(); }
  /* The launch screen's controls, looked up in this one place (RomM 5.5.0-beta.3's EmulatorJS view): its Saves /
     States tabs, the picked save's or state's card, and the rows of the list on show. Null when it isn't there. */
  function launchUi() {
    var panel = document.querySelector('.r-ejs__resume');
    if (!panel) return null;
    var tabs = panel.querySelectorAll('.r-segmented-control__btn');
    var card = panel.querySelector('.r-asset-preview');
    var name = card && card.querySelector('.r-asset-preview__name');
    var rows = function (sel, nameSel) {
      var out = [], list = panel.querySelectorAll(sel);
      for (var i = 0; i < list.length; i++) {
        var n = list[i].querySelector(nameSel);
        if (n) out.push({ name: (n.textContent || '').trim(), el: list[i] });
      }
      return out;
    };
    return {
      savesTab: tabs[0] || null,
      statesTab: tabs[1] || null,
      card: card,
      // the picked save's or state's file name, '' when nothing is picked (yet)
      picked: name ? (name.textContent || '').trim() : '',
      // the picked save's file name, '' when the card shows no save (a state is picked, or nothing)
      pickedSave: card && card.classList.contains('r-asset-preview--save') && name ? (name.textContent || '').trim() : '',
      // a save, or a state of this core, to pick: the tabs' counts ("3/27": 3 of 27 states load here; none: 0)
      anything: Array.prototype.some.call(tabs, function (t) {
        var b = t.querySelector('.r-segmented-control__badge');
        return !!b && parseInt(b.textContent, 10) > 0;
      }),
      clear: panel.querySelector('.r-asset-preview__clear--inline'),
      folds: panel.querySelectorAll('.r-asset-list__fold[aria-expanded="false"]'),
      saves: function () { return rows('.r-asset-list__row', '.r-asset-list__name'); },
      // a state RomM can't load with this core is aria-disabled: never one of these
      states: function () { return rows('.r-asset-strip__tile:not([aria-disabled="true"])', '.r-asset-strip__name-text'); }
    };
  }
  var pick = { path: null, done: false, busy: false, waiters: [] };
  // afresh when the address changes (RomM's router also replaces the same address, to keep its scroll place)
  onRoute(function () { if (pick.path !== location.pathname) pick = { path: location.pathname, done: false, busy: false, waiters: [] }; });
  // The launch screen settles once, then calls back (at once when settled; at most ~6 s even when RomM is slow).
  function pickUsable(cb) {
    var mine = pick;
    if (mine.done) { cb(); return; }
    mine.waiters.push(cb);
    if (mine.busy) return;
    mine.busy = true;
    var finish = function (line) {
      if (mine.done) return;
      mine.done = true;
      if (line) console.log('[arcade] ' + line);
      var w = mine.waiters;
      mine.waiters = [];
      for (var i = 0; i < w.length; i++) try { w[i](); } catch (e) { }
    };
    var later = function (fn) {
      setTimeout(function () {
        if (mine.done || pick !== mine || !isPlayer() || emulator()) { finish(); return; }
        try { fn(); } catch (e) { finish('launch screen: settling the save stopped (' + e.message + '): Play starts from what it shows'); }
      }, 120);
    };
    setTimeout(function () { finish('launch screen: settling the save took too long: Play starts from what it shows'); }, 6000);
    if (!isEjsLaunch()) { finish(); return; }
    /* RomM enables Play as soon as the game is read, and makes its pick only after one more request (the console's
       firmware): settled once the card shows a pick, or there is nothing to pick, or after 1.5 s (a game with
       saves none of which RomM picks). */
    var settleFrom = Date.now();
    (function settle() {
      if (pick !== mine || !isEjsLaunch()) { finish(); return; }
      var s = launchUi();
      if (s && !s.picked && s.anything && Date.now() - settleFrom < 1500) { setTimeout(settle, 100); return; }
      settled();
    })();
    function settled() {
      var ui = launchUi();
      if (!ui) { missing("the in-browser launch screen has no save panel (.r-ejs__resume): a stream's save archive isn't kept out of an in-browser game"); finish(); return; }
      if (!ZIP.test(ui.pickedSave)) { finish(); return; }
      var archive = ui.pickedSave, rom = (location.pathname.match(/^\/rom\/(\d+)\//) || [])[1];
      var json = function (url) {
        return fetch(url, { credentials: 'same-origin' }).then(function (r) { return r.ok ? r.json() : []; }).catch(function () { return []; });
      };
      Promise.all([json('/api/saves?rom_id=' + rom), json('/api/states?rom_id=' + rom)]).then(function (got) {
        var when = { save: {}, state: {} }, madeBy = {}; // (madeBy: each save's emulator, of its newest row)
        [['save', got[0]], ['state', got[1]]].forEach(function (k) {
          var list = Array.isArray(k[1]) ? k[1] : (k[1] && k[1].items) || [];
          for (var i = 0; i < list.length; i++) {
            var a = list[i];
            if (a && a.file_name && a.updated_at && !(when[k[0]][a.file_name] >= a.updated_at)) {
              when[k[0]][a.file_name] = a.updated_at;
              if (k[0] === 'save') madeBy[a.file_name] = a.emulator;
            }
          }
        });
        if (!archiveSave(archive, madeBy[archive])) { finish(); return; } // (the in-browser PSP emulator's own save)
        later(function () {
          var u = launchUi();
          if (!u || !u.savesTab || !u.statesTab || !u.clear) {
            missing("the in-browser launch screen's Saves / States tabs or the save card's clear aren't there: a stream's save archive is started from");
            finish();
            return;
          }
          for (var i = 0; i < u.folds.length; i++) u.folds[i].click(); // older versions of a slot, shown
          later(function () {
            var best = null;
            launchUi().saves().forEach(function (r) {
              var t = when.save[r.name];
              if (t && !archiveSave(r.name, madeBy[r.name]) && (!best || t > best.t)) best = { kind: 'save', name: r.name, t: t };
            });
            launchUi().statesTab.click();
            later(function () {
              launchUi().states().forEach(function (r) {
                var t = when.state[r.name];
                if (t && (!best || t >= best.t)) best = { kind: 'state', name: r.name, t: t };
              });
              var choose = function (u) {
                var rs = best.kind === 'state' ? u.states() : u.saves();
                for (var i = 0; i < rs.length; i++) if (rs[i].name === best.name) { rs[i].el.click(); return true; }
                return false;
              };
              var check = function (what) {
                later(function () {
                  var c = launchUi().card, n = c && c.querySelector('.r-asset-preview__name');
                  var shown = n ? (n.textContent || '').trim() : '';
                  finish(best && shown === best.name || !best && !shown
                    ? 'launch screen: RomM picked a stream save archive (' + archive + '): starting from ' + what + ' instead'
                    : 'launch screen: RomM picked a stream save archive (' + archive + ') and picking ' + what + ' instead didn\'t take: Play starts from ' + (shown || 'nothing'));
                });
              };
              if (best && best.kind === 'state') { choose(launchUi()); check('the state ' + best.name); return; }
              launchUi().savesTab.click();
              later(function () {
                var u = launchUi();
                for (var i = 0; i < u.folds.length; i++) u.folds[i].click();
                later(function () {
                  if (best) { choose(launchUi()); check('the save ' + best.name); return; }
                  launchUi().clear.click(); // RomM's own "no save": the game starts fresh
                  check('no save');
                });
              });
            });
          });
        });
      });
    }
  }
  // the launch screen settles as soon as it shows, so a player who presses Play there also starts from a usable save
  whilePlayer(400, function () {
    if (!pick.done && !pick.busy && isPlayer() && !emulator()) {
      var b = document.querySelector('.r-ejs__play');
      if (b && !b.disabled && launchUi()) pickUsable(function () { });
    }
  });

  /* ---- 7. RomM's router (no page reload): Back's last step, and the shell's routes --------------
     The one place that knows where RomM keeps its router. A page without it (RomM changed) goes by address
     instead, and says so once in the event log. */
  function router() {
    var el = document.querySelector('#app') || document.querySelector('[data-v-app]');
    var app = el && el.__vue_app__;
    return app && app.config && app.config.globalProperties && app.config.globalProperties.$router;
  }
  function go(path, replace) {
    var r = router();
    if (r) return replace ? r.replace(path) : r.push(path);
    missing("RomM's router isn't at #app.__vue_app__: going by address (a full page load)");
    if (replace) location.replace(path); else location.assign(path);
    return null;
  }
  window.__arcadeGo = function (where) {
    if (where !== 'home') return 'none';
    go('/', false);
    return 'ok';
  };
  /* The shell's routes: the library's page (Play on this TV is then told to press Play: the script doesn't run
     again on a route change), a stream's page going back to the game, the stream offered for a core too big. */
  window.__arcadeRoute = function (path, replace) {
    var p = go(path, !!replace);
    if (p && p.then) p.then(function () { if (window.__arcadeAutoPlay) window.__arcadeAutoPlay(); });
    return 'ok';
  };

  /* ---- 8. navigation sounds (optional; played by the shell) ------------------ */
  if (cfg.sounds && typeof ArcadeTV !== 'undefined') {
    var lastSound = 0;
    var cue = function (kind) {
      var now = Date.now();
      if (now - lastSound < 40) return;
      lastSound = now;
      try { ArcadeTV.postMessage('sound:' + kind); } catch (e) { }
    };
    document.addEventListener('focusin', function () { cue('move'); });
    document.addEventListener('click', function () { cue('select'); }, true);
  }

  /* ---- 9. page changes ------------------------------------------------------------ */
  // Did an in-browser game actually run? The shell restarts the page process after one (memory),
  // but not when you only looked at RomM's launch screen and went back.
  // Kept in sessionStorage: RomM's own Quit reloads the page.
  var RAN = 'arcadeTv.gameRan', gameRan = false;
  /* How fast the game really runs: the emulator's own frame count, read at each 2 s step. Steps where the game was
     paused, fast-forwarded, in slow motion or hidden don't count. The app is told the middle value after each minute
     of play ('speed:<frames a second x10>:<steps>'): the game's page then says when streaming would be smoother. */
  var spFrames = -1, spAt = 0, spRates = [], spTold = 0;
  var speedTick = function () {
    var e = emulator(), g = e && e.gameManager, n = -1, now = performance.now();
    try { if (g && typeof g.getFrameNum === 'function') n = g.getFrameNum(); } catch (x) { }
    var idle = !e || e.paused || e.isFastForward || e.isSlowMotion || document.hidden || !(n >= 0);
    if (!idle && spFrames >= 0 && n > spFrames && now - spAt > 1500 && now - spAt < 3000) spRates.push((n - spFrames) * 1000 / (now - spAt));
    spFrames = idle ? -1 : n;
    spAt = now;
    if (spRates.length > 900) { spRates.shift(); spTold--; } // the last half hour
    if (spRates.length - spTold < 30) return;
    spTold = spRates.length;
    var s = spRates.slice().sort(function (a, b) { return a - b; });
    try { if (typeof ArcadeTV !== 'undefined') ArcadeTV.postMessage('speed:' + Math.round(s[s.length >> 1] * 10) + ':' + s.length); } catch (x) { }
  };
  var noteGame = function () {
    if (gameRan || !emulator()) return;
    gameRan = true;
    try { sessionStorage.setItem(RAN, '1'); } catch (e) { }
  };
  // RomM's Quit shuts the emulator down before it leaves: note the game while it runs
  var gameTicks = 0; // 2 s steps of a running game on this page (11. self-check)
  var blindTicks = 0; // 2 s steps of a canvas in the player with no emulator seen
  whilePlayer(2000, function () { // (off a game's page ejsWatch has nothing to watch but the route, told below)
    ejsWatch(); // (whether this visit's game started: its play time goes to RomM only then)
    if (!isPlayer()) return;
    noteGame();
    if (!emulator()) {
      // a game is drawing and the page layer can't see its emulator: Back, saves and play time go without it
      var drawing = false;
      try { drawing = typeof window.EJS_player === 'string' && !!document.querySelector(window.EJS_player + ' canvas'); } catch (e) { }
      if (drawing && ++blindTicks === 10) missing("a game is drawing but EJS_emulator isn't there or never says it started");
      return;
    }
    blindTicks = 0;
    gameTicks++;
    if (gameTicks > 5) speedTick(); // (the first seconds are the core starting)
    if (gameTicks <= 15) noZipSave();
    if (gameTicks === 5) checkEmulator();
    if (gameTicks === 15) checkActivity();
  });
  window.__arcadeTakeGameRan = function () {
    noteGame();
    var r = gameRan;
    try { r = r || sessionStorage.getItem(RAN) === '1'; sessionStorage.removeItem(RAN); } catch (e) { }
    gameRan = false;
    return r;
  };
  ['pushState', 'replaceState'].forEach(function (m) {
    var orig = history[m];
    history[m] = function () {
      noteGame();
      ejsWatch();
      var before = location.href;
      var r = orig.apply(this, arguments);
      ejsWatch();
      routeChanged();
      if (m === 'pushState' && location.href !== before) keepFocus(false);
      return r;
    };
  });
  window.addEventListener('popstate', function () { noteGame(); routeChanged(); keepFocus(true); });
  // a fresh load (start-up, RomM's own reloads): the browser picks a starting point by itself too
  document.addEventListener('DOMContentLoaded', function () { keepFocus(true); });

  /* ---- 9b. focus keeper ----------------------------------------------------
     A TV WebView (no touchscreen) has the browser's own spatial navigation on.
     When RomM swaps pages, the focused card is removed and the browser picks
     another element by itself (RomM's top tabs, or e.g. Download, which can't
     work on a TV). Then OK goes to the wrong place and Back never lands on the
     card you came from. So after a page change or a fresh load, until the user
     presses something: Back/Forward returns to the item last selected on that
     page, and a new page starts on its main content (a game's Stream/Play button).
     The memory survives RomM's full reloads (it reloads when leaving a game). */
  var lastUserKey = 0, remembered = {}, keepTimer = null;
  // Who chose the focus? RomM (and this layer) call focus(); the user presses keys. The
  // browser's own picks do neither: those are the strays to correct.
  var scriptFocus = null, browserPick = null;
  var origFocus = HTMLElement.prototype.focus;
  HTMLElement.prototype.focus = function () { scriptFocus = this; return origFocus.apply(this, arguments); };
  document.addEventListener('focusin', function (e) {
    browserPick = (e.target !== scriptFocus && Date.now() - lastUserKey > 600) ? e.target : null;
    scriptFocus = null;
  }, true);
  try { remembered = JSON.parse(sessionStorage.getItem('arcadeTv.focus') || '{}'); } catch (e) { }
  function remember(page, k) {
    remembered[page] = k;
    try { sessionStorage.setItem('arcadeTv.focus', JSON.stringify(remembered)); } catch (e) { }
  }
  window.addEventListener('keydown', function (e) {
    if (!e.isTrusted) return;
    lastUserKey = Date.now();
  }, true);
  function pageKey() { return location.pathname + location.search; }
  function itemKey(el) {
    if (!el.getAttribute) return null;
    var k = el.getAttribute('data-focus-key');
    if (k) return { attr: 'data-focus-key', v: k };
    var h = el.getAttribute('href');
    if (h && el.closest('main')) return { attr: 'href', v: h };
    return null;
  }
  function findItem(k) {
    if (!k) return null;
    var list = document.querySelectorAll((k.attr === 'href' ? 'main ' : '') + '[' + k.attr + ']');
    for (var i = 0; i < list.length; i++) if (list[i].getAttribute(k.attr) === k.v) return list[i];
    return null;
  }
  function strayFocus() {
    var a = document.activeElement;
    return !a || a === document.body || a === document.documentElement || a === browserPick || isRowArrow(a) ||
      !!(a.closest && a.closest(both('header, nav, .r-v2-topbar')));
  }
  function mainItem() {
    var main = document.querySelector('main');
    if (!main) return null;
    if (/^\/rom\/\d+\/?$/.test(location.pathname)) {
      // the big Stream / Play action (a link or a button, depending on the platform)
      var big = '.r-v2-game-btn--large:not([disabled]):not([aria-disabled="true"])';
      var b = main.querySelector(both(big + '.r-v2-game-btn--action-stream')) ||
        main.querySelector(both(big + '.r-v2-game-btn--action-play')) || main.querySelector(both(big));
      if (b) return b;
    }
    if (isPlayer() || isStream()) {
      // RomM's game launchers (states, settings, then Play / "Stream on ..."): that button
      // by its class (the word follows the website's language), the English word when the classes are gone
      var plays = main.querySelectorAll(both('.r-v2-ejs__play,.r-v2-player__play,.r-v2-stream__play'));
      for (var q = 0; q < plays.length; q++) if (visible(plays[q])) return plays[q];
      var btns = main.querySelectorAll('button');
      for (var p = 0; p < btns.length; p++) {
        if (/^(Play|Stream\b)/.test((btns[p].innerText || '').trim()) && visible(btns[p])) return btns[p];
      }
    }
    // pages of games (home, platforms, search): the first game
    var cards = main.querySelectorAll('.r-gc');
    for (var c = 0; c < cards.length; c++) if (visible(cards[c])) return cards[c];
    var list = main.querySelectorAll(FOCUSABLE);
    for (var i = 0; i < list.length; i++) if (visible(list[i]) && !isRowArrow(list[i])) return list[i];
    return null;
  }
  // a row's scroll arrows: the browser likes to start on them, but they're never what you want
  function isRowArrow(el) { return /^Scroll (left|right)$/.test(el.getAttribute('aria-label') || ''); }
  // remember the last item selected on each page
  document.addEventListener('focusin', function (e) {
    var t = e.target;
    // the browser's own picks aren't anyone's choice: don't remember them
    if (t === browserPick) return;
    var k = itemKey(t);
    if (k) remember(pageKey(), k);
  }, true);
  function keepFocus(back) {
    if (keepTimer) clearInterval(keepTimer);
    var started = Date.now(), ready = 0, want = back ? remembered[pageKey()] : null;
    keepTimer = setInterval(function () {
      var now = Date.now(), elapsed = now - started;
      // watch for 5 s once the page has its content (slow TVs, fresh loads: the browser's
      // own pick can come seconds later), at most 15 s
      if (!ready && (findItem(want) || mainItem())) ready = now;
      var done = ready ? now - ready > 5000 : elapsed > 15000;
      if (lastUserKey > started || done || emulator()) { clearInterval(keepTimer); keepTimer = null; return; }
      var el = findItem(want);
      if (el) {
        if (document.activeElement !== el) el.focus({ preventScroll: false });
        if (elapsed > 1500) { clearInterval(keepTimer); keepTimer = null; } // held long enough
        return;
      }
      if (want && elapsed < 1500) return; // the page is still loading the item: wait for it
      // a small link inside a game card (its platform badge...): the card itself is what OK should open
      var a = document.activeElement, card = a && a.closest && a.closest('.r-gc');
      if (card && card !== a) { card.focus({ preventScroll: false }); return; }
      if (strayFocus()) { el = mainItem(); if (el) el.focus({ preventScroll: false }); }
    }, 100);
  }

  /* ---- 9c. text fields: tell the shell, so a controller's A opens the TV keyboard --------
     RomM's A is a plain click(), which never brings up the on-screen keyboard on a TV. */
  var editable = function (el) {
    if (!el || !el.tagName) return false;
    if (el.isContentEditable || el.tagName === 'TEXTAREA') return true;
    return el.tagName === 'INPUT' &&
      !/^(button|submit|reset|checkbox|radio|range|color|file|image|hidden)$/i.test(el.type || '');
  };
  var lastEdit = null;
  var tellEdit = function () {
    var on = editable(document.activeElement);
    if (on === lastEdit) return;
    lastEdit = on;
    try { if (typeof ArcadeTV !== 'undefined') ArcadeTV.postMessage('edit:' + (on ? 1 : 0)); } catch (e) { }
  };
  document.addEventListener('focusin', tellEdit, true);
  document.addEventListener('focusout', function () { setTimeout(tellEdit, 0); }, true);

  /* RomM only offers Play for in-browser games when the browser has WebGL. Some TVs
     turn it off: say so instead of the button silently missing. */
  window.__arcadeWebGL = function () {
    try {
      var c = document.createElement('canvas');
      return !!(c.getContext('webgl') || c.getContext('experimental-webgl'));
    } catch (e) { return false; }
  };

  /* ---- 10. debug mode: record presses so "nothing happened" can be traced -------- */
  if (cfg.debug) {
    var describe = function (el) {
      if (!el || !el.tagName) return '?';
      var card = el.closest && el.closest('.r-gc');
      var label = (el.getAttribute && (el.getAttribute('aria-label') || el.getAttribute('title'))) ||
        (el.innerText || '').trim().split('\n')[0];
      return el.tagName.toLowerCase() + (card ? ' (game card)' : '') + (label ? ' "' + label.slice(0, 60) + '"' : '') +
        (el.getAttribute && el.getAttribute('href') ? ' -> ' + el.getAttribute('href') : '');
    };
    // focus nobody asked for (no key, no script): the browser's own pick
    var loadedAt = Date.now();
    document.addEventListener('focusin', function (e) {
      if (e.target === browserPick) console.log('[arcade] browser picked focus: ' + describe(e.target) + ' (' + (Date.now() - loadedAt) + ' ms after load)');
    }, true);
    document.addEventListener('click', function (e) {
      console.log('[arcade] click on ' + describe(e.target) + (e.defaultPrevented ? ' (handled by RomM)' : ''));
    }, true);
    document.addEventListener('keydown', function (e) {
      if (e.key === 'Enter' || e.key === ' ') console.log('[arcade] ' + (e.key === ' ' ? 'Space' : 'Enter') + ' on ' + describe(document.activeElement));
    }, true);
    window.addEventListener('gamepad:buttondown', function (e) {
      var n = e.detail && e.detail.name;
      if (n) console.log('[arcade] controller ' + n.toUpperCase() + ' on ' + describe(document.activeElement));
    });
    window.addEventListener('unhandledrejection', function (e) {
      var r = e.reason;
      console.error('Unhandled promise rejection: ' + (r && (r.stack || r.message) || r));
    });
  }

  /* ---- 11. self-check: what this layer expects of RomM's page --------------------------------
     The layer leans on RomM's internals: its router, its game cards and their buttons, EmulatorJS's menu labels,
     the live socket's activity note. When RomM changes one, the part that used it quietly stops working. So each
     is looked for once a page has settled, and a miss is one line in the event log ("Page layer: ..."), once per
     page load each: the upstream check after a RomM update reads them. Review 2026-12-08, WL-C4. */
  var told = {};
  function missing(what) {
    if (told[what]) return;
    told[what] = true;
    console.log('[arcade] Page layer: ' + what + ' (RomM changed?)');
  }
  var PAGE_CHECKS = [
    { on: function () { return !!document.querySelector('main'); }, found: function () { return !!router(); },
      what: "RomM's router isn't at #app.__vue_app__: Back's last step, Play on this TV and Stream go by address" },
    { on: function () { return !!document.querySelector('main a[href^="/rom/"]') && !/^\/rom\//.test(location.pathname); },
      found: function () { return !!document.querySelector('.r-gc'); },
      what: 'no game card (.r-gc) on a page of games: X, Y, hold OK and the focus keeper find none' },
    { on: function () { return !!document.querySelector('.r-gc'); },
      found: function () { return !!document.querySelector('.r-gc button[class*="game-btn--action-"]'); },
      what: "a game card has no action buttons (.r-game-btn--action-*, before 5.5.0-beta.3 .r-v2-): X, Y and hold OK do nothing" },
    { on: function () { return /^\/rom\/\d+\/?$/.test(location.pathname) && !!document.querySelector('main'); },
      found: function () { return !!document.querySelector('main [class*="game-btn"]'); },
      what: "a game's page has no game button (.r-game-btn, before 5.5.0-beta.3 .r-v2-): the focus keeper can't start on Play / Stream" },
    // performance mode: on a page of games, some of its class names (both spellings; the game button has its own check)
    { on: function () { return cfg.perf && !!document.querySelector('.r-gc'); },
      found: function () { return !!document.querySelector(perfNames()); },
      what: "performance mode found none of its class names on a page of games (.r-nav-bar, .r-surface, ..., before 5.5.0-beta.3 .r-v2-): its blur and art rules do nothing" },
    // performance mode turns on RomM's own reduced motion through its stored setting: still read under that name?
    { on: function () { return cfg.perf && !!document.querySelector('main'); },
      found: reducedMotionKept,
      what: "RomM's reduced-motion setting isn't settings.v2.reducedMotion any more (gone, or RomM keeps its settings under another name): performance mode leaves the motion on" }
  ];
  /* The performance list's names as the page can be asked for them: both spellings, no ::before / ::after, and not
     the game button (its own check above). */
  function perfNames() {
    return both([PERF_ART, PERF_GLASS, PERF_SHARP].join(',').replace(/::(before|after)/g, '').split(',')
      .filter(function (x) { return x.indexOf('game-btn') < 0; }).join(','));
  }
  /* Our 'true' is still there (RomM didn't drop or move it as it loaded), and RomM's own settings, when it keeps any,
     are still under settings.v2. (a settings.* that isn't, and no settings.v2.* but ours, is a new name). */
  function reducedMotionKept() {
    var own = motionKeys();
    if (own.length) { // RomM 5.5: it took ours over under the person's name
      for (var o = 0; o < own.length; o++) if (localStorage.getItem(own[o]) === 'true') return true;
      return false;
    }
    if (localStorage.getItem(MOTION) !== 'true') return false;
    var v2 = 0, other = 0;
    for (var i = 0; i < localStorage.length; i++) {
      var k = localStorage.key(i) || '';
      if (k.indexOf('settings.v2.') === 0) { if (k !== 'settings.v2.reducedMotion') v2++; }
      else if (k.indexOf('settings.') === 0) other++;
    }
    return v2 > 0 || other === 0;
  }
  var checkTimer = null;
  function checkPage() { // a few seconds after a load or a route change, once the page has its content
    if (checkTimer) clearTimeout(checkTimer);
    checkTimer = setTimeout(function () {
      checkTimer = null;
      for (var i = 0; i < PAGE_CHECKS.length; i++) {
        try { if (PAGE_CHECKS[i].on() && !PAGE_CHECKS[i].found()) missing(PAGE_CHECKS[i].what); } catch (e) { }
      }
    }, 8000);
  }
  document.addEventListener('DOMContentLoaded', checkPage);
  window.addEventListener('popstate', checkPage);
  ['pushState', 'replaceState'].forEach(function (m) {
    var orig = history[m];
    history[m] = function () { var r = orig.apply(this, arguments); checkPage(); return r; };
  });
  // 10 s into a game: EmulatorJS's menu bar and the labels the game menu presses
  function checkEmulator() {
    if (!document.querySelector('.ejs_menu_bar')) { missing("EmulatorJS's menu bar (.ejs_menu_bar) wasn't found: the game menu offers none of its buttons"); return; }
    var names = ['save', 'load', 'mute', 'unmute', 'saveExit'], any = false, byLabel = [];
    for (var i = 0; i < names.length; i++) {
      if (!control(names[i])) continue;
      any = true;
      if (!controlOwn(names[i])) byLabel.push(names[i]);
    }
    if (!any) missing("EmulatorJS's menu has none of Save State, Load State, Mute, Save and quit: their labels changed");
    // found, but only by an English word: the game menu loses it when RomM is in another language
    else if (byLabel.length) missing("EmulatorJS's menu: " + byLabel.join(', ') + " found only by the English label, not where EmulatorJS and RomM keep it");
  }
  // 30 s into a game: RomM's "now playing" note went over its socket (what "Show what I'm playing" off drops)
  function checkActivity() {
    if (socketSeen.activity || !socketSeen.names.length) return; // (a socket that said nothing tells nothing)
    missing("no activity: note on RomM's live socket in 30 s of a game (it sent " + socketSeen.names.join(', ')
      + "): \"Show what I'm playing\" off may no longer hide the game");
  }

  function isStream() {
    return /^\/rom\/\d+\/stream/.test(location.pathname) || /^\/stream\//.test(location.pathname);
  }

  /* Escape on whatever has focus, like a controller's B: closes RomM menus and
     dialogs. The shell does the actual back-navigation (never into sign-in). */
  window.__arcadeEscape = function () {
    // an in-browser game keeps every Escape: tell the shell, which opens the game menu
    if (isPlayer() && emulator()) return 'game';
    var target = document.activeElement || document.body;
    var ev = new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', bubbles: true, cancelable: true });
    target.dispatchEvent(ev);
    target.dispatchEvent(new KeyboardEvent('keyup', { key: 'Escape', code: 'Escape', bubbles: true }));
    return ev.defaultPrevented ? 'closed' : 'open';
  };
})();
