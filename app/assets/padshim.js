/* Yosemite Arcade — controller shim (+ rumble).
 *
 * Injected by the Android shell at document start into every frame of RomM's page.
 *
 * Controllers: the shell reads the physical controllers natively and pushes
 * their state here over the "ArcadeTV" channel. This shim answers the page's
 * navigator.getGamepads() with that state in the W3C "standard" mapping, and
 * fires gamepadconnected / gamepaddisconnected. Rumble requests from the page
 * (vibrationActuator.playEffect) go back to the shell, which vibrates the
 * right controller.
 *
 * (Streams play in the app's own player; RomM's web stream player is never loaded, so the stats, picture,
 * bitrate, sound and settings-bar parts this file had for it are gone: review 2026-12-08, WL-C1.)
 */
(function () {
  'use strict';
  if (window.__arcadeTvPad) return;
  window.__arcadeTvPad = true;
  if (typeof ArcadeTV === 'undefined') return; // channel not offered to this frame

  /* ---- controllers --------------------------------------------------------- */
  var SLOTS = 4;
  var pads = [null, null, null, null];
  var snapshots = [null, null, null, null];

  function makeButton(v) {
    return { pressed: v > 0.5, touched: v > 0, value: v };
  }

  var actuators = [];
  function actuator(slot) {
    if (actuators[slot]) return actuators[slot];
    var send = function (ms, strong, weak) {
      try { ArcadeTV.postMessage('rumble:' + slot + ':' + Math.round(ms) + ':' + strong + ':' + weak); } catch (e) { }
    };
    actuators[slot] = {
      type: 'dual-rumble',
      effects: ['dual-rumble'],
      canPlayEffectType: function (t) { return t === 'dual-rumble'; },
      playEffect: function (type, p) {
        p = p || {};
        send(p.duration || 200, p.strongMagnitude || 0, p.weakMagnitude || 0);
        return Promise.resolve('complete');
      },
      pulse: function (value, duration) { send(duration || 200, value || 0, value || 0); return Promise.resolve(true); },
      reset: function () { send(10, 0, 0); return Promise.resolve('complete'); }
    };
    return actuators[slot];
  }

  function snapshot(slot) {
    var p = pads[slot];
    if (!p) return null;
    return {
      id: p.id + ' (STANDARD GAMEPAD Vendor: arcade Product: tv)',
      index: slot,
      connected: true,
      mapping: 'standard',
      timestamp: p.t,
      buttons: p.b.map(makeButton),
      axes: p.a.slice(),
      hapticActuators: [],
      vibrationActuator: actuator(slot)
    };
  }

  // RomM's loop is told by its name in the call's stack (its own file, assets/useGamepad-*.js). RomM runs that loop
  // only while a pad is in the page (usePadRafFn: with none it pauses, and a probe in another file asks once a
  // second), so the self-check counts only a game's time with a pad here: 15 s of that with no call from the loop,
  // and the event log says so once (tv.js's self-check, WL-C4). Counted from the game's start alone, it spoke on every
  // game played with no controller (0.27.49, RomM 5.5.0-beta.3 unchanged).
  var rommLoopSeen = false, padGameSince = 0, loopTold = false;
  function anyPad() {
    for (var i = 0; i < SLOTS; i++) if (snapshots[i]) return true;
    return false;
  }
  function getGamepads() {
    // While an in-browser game runs the controllers are the game's: RomM's own gamepad loop (useGamepad, which
    // opens its account menu on Start and leaves the page on B) gets none; EmulatorJS still gets them all.
    var ejs = window.EJS_emulator;
    if (ejs && ejs.started) {
      if ((new Error().stack || '').indexOf('useGamepad') >= 0) { rommLoopSeen = true; return [null, null, null, null]; }
      if (rommLoopSeen || loopTold || window.top !== window) { /* nothing to check */ }
      else if (!anyPad()) padGameSince = 0;
      else if (!padGameSince) padGameSince = Date.now();
      else if (Date.now() - padGameSince > 15000) {
        loopTold = true;
        console.log("[arcade] Page layer: RomM's own gamepad loop (useGamepad) wasn't seen in 15 s of a game with a"
          + " controller: if RomM's menus react to the controller during a game, it was renamed (RomM changed?)");
      }
    }
    var out = [];
    for (var i = 0; i < SLOTS; i++) out.push(snapshots[i]);
    return out;
  }

  try {
    Object.defineProperty(Navigator.prototype, 'getGamepads', {
      configurable: true, writable: true, value: getGamepads
    });
  } catch (e) {
    navigator.getGamepads = getGamepads;
  }

  function fire(type, gp) {
    var ev = new Event(type);
    Object.defineProperty(ev, 'gamepad', { value: gp });
    window.dispatchEvent(ev);
  }

  function applyPads(list) {
    var now = performance.now();
    for (var i = 0; i < SLOTS; i++) {
      var incoming = list[i] || null;
      var had = !!pads[i];
      if (incoming) {
        pads[i] = { id: incoming.id, b: incoming.b, a: incoming.a, t: now };
        snapshots[i] = snapshot(i);
        if (!had) fire('gamepadconnected', snapshots[i]);
      } else if (had) {
        var last = snapshots[i];
        pads[i] = null;
        snapshots[i] = null;
        last.connected = false;
        fire('gamepaddisconnected', last);
      }
    }
  }

  /* ---- channel ------------------------------------------------------------------- */
  ArcadeTV.onmessage = function (msg) {
    var data;
    try { data = JSON.parse(msg.data); } catch (e) { return; }
    if (!data) return;
    if (data.pads) applyPads(data.pads);
  };

  // Register this frame with the shell so it starts receiving state.
  ArcadeTV.postMessage('hello');
})();
