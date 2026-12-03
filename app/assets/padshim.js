/* Yosemite Arcade — controller shim (+ rumble, + stream stats).
 *
 * Injected by the Android shell at document start into EVERY frame: RomM's
 * own page and the cross-origin stream player RomM embeds in an iframe.
 *
 * Controllers: the shell reads the physical controllers natively and pushes
 * their state here over the "ArcadeTV" channel. This shim answers the page's
 * navigator.getGamepads() with that state in the W3C "standard" mapping, and
 * fires gamepadconnected / gamepaddisconnected. Rumble requests from the page
 * (vibrationActuator.playEffect) go back to the shell, which vibrates the
 * right controller.
 *
 * Stream stats: when the shell turns stats on, a frame that is showing video
 * reports frame rate, delay, data rate and dropped frames once a second. The
 * numbers come from the video element and, when the stream uses WebRTC, from
 * the peer connection (captured here at document start).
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

  function getGamepads() {
    // While an in-browser game runs the controllers are the game's: RomM's own gamepad loop (useGamepad, which
    // opens its account menu on Start and leaves the page on B) gets none; EmulatorJS still gets them all.
    var ejs = window.EJS_emulator;
    if (ejs && ejs.started && (new Error().stack || '').indexOf('useGamepad') >= 0) return [null, null, null, null];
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

  /* ---- stream stats ------------------------------------------------------------ */
  var peers = [];
  if (window.RTCPeerConnection) {
    var Native = window.RTCPeerConnection;
    var Wrapped = function (cfg, opt) {
      var pc = new Native(cfg, opt);
      peers.push(pc);
      return pc;
    };
    Wrapped.prototype = Native.prototype;
    Object.setPrototypeOf(Wrapped, Native); // keep static members (generateCertificate)
    try { window.RTCPeerConnection = Wrapped; } catch (e) { }
  }

  var statsOn = false, statsTimer = null, frameCount = 0, rvfcVideo = null;
  var last = { bytes: 0, t: 0, dropped: 0, total: 0 };

  function bigVideo() {
    var vs = document.getElementsByTagName('video'), best = null, area = 0;
    for (var i = 0; i < vs.length; i++) {
      var r = vs[i].getBoundingClientRect(), a = r.width * r.height;
      if (a > area && !vs[i].paused) { best = vs[i]; area = a; }
    }
    return best;
  }

  function countFrames(v) {
    if (rvfcVideo === v || !v.requestVideoFrameCallback) return;
    rvfcVideo = v;
    var tick = function () { frameCount++; if (statsOn && rvfcVideo === v) v.requestVideoFrameCallback(tick); };
    v.requestVideoFrameCallback(tick);
  }

  function collect() {
    var v = bigVideo();
    if (!v) return; // this frame isn't showing the stream
    countFrames(v);
    var out = { fps: frameCount, res: v.videoWidth + 'x' + v.videoHeight };
    frameCount = 0;
    if (v.getVideoPlaybackQuality) {
      var q = v.getVideoPlaybackQuality();
      out.dropped = Math.max(0, q.droppedVideoFrames - last.dropped);
      last.dropped = q.droppedVideoFrames;
    }
    var live = peers.filter(function (p) { return p.connectionState !== 'closed'; });
    peers = live;
    if (!live.length) { post(out); return; }
    live[0].getStats().then(function (report) {
      var codecs = {}, pair = null, inbound = null;
      report.forEach(function (s) {
        if (s.type === 'codec') codecs[s.id] = s.mimeType;
        if (s.type === 'inbound-rtp' && (s.kind === 'video' || s.mediaType === 'video')) inbound = s;
        if (s.type === 'candidate-pair' && s.state === 'succeeded' && (s.nominated || !pair)) pair = s;
      });
      if (inbound) {
        var now = performance.now();
        if (last.t) out.mbps = Math.round(((inbound.bytesReceived - last.bytes) * 8 / ((now - last.t) / 1000)) / 10000) / 100;
        last.bytes = inbound.bytesReceived; last.t = now;
        if (inbound.framesPerSecond) out.fps = Math.round(inbound.framesPerSecond);
        if (inbound.jitter != null) out.jitterMs = Math.round(inbound.jitter * 1000);
        if (inbound.codecId && codecs[inbound.codecId]) out.codec = codecs[inbound.codecId].replace('video/', '');
      }
      if (pair && pair.currentRoundTripTime != null) out.rttMs = Math.round(pair.currentRoundTripTime * 1000);
      post(out);
    }).catch(function () { post(out); });
  }

  function post(o) {
    try { ArcadeTV.postMessage('stats:' + JSON.stringify(o)); } catch (e) { }
  }

  function setStats(on) {
    statsOn = on;
    if (statsTimer) { clearInterval(statsTimer); statsTimer = null; }
    rvfcVideo = null;
    if (on) statsTimer = setInterval(collect, 1000);
  }

  /* ---- stream player: at most a 1080p picture ------------------------------------
     The stream player asks the server for its window size times the pixel density: on a TV
     that came to 2560x1440, which the server has to render and encode and the TV's web view
     (a 32-bit page process on many TVs) has to decode and hold. On a Google TV Streamer that
     ran its page process out of memory within a minute. Report a pixel density that makes
     the request at most 1920x1080. Only in the stream player's frame. */
  if (/\/streaming\/stream\//.test(location.pathname)) {
    try {
      var realDpr = window.devicePixelRatio || 1;
      Object.defineProperty(window, 'devicePixelRatio', {
        configurable: true,
        get: function () {
          var w = window.innerWidth || 1920, h = window.innerHeight || 1080;
          return Math.max(0.5, Math.min(realDpr, 1920 / w, 1080 / h));
        }
      });
    } catch (e) { }
  }

  /* ---- stream player: a picture bitrate for a TV --------------------------------------
     The player's default is 8 Mbps constant bitrate; at 1080p60 fast motion breaks into
     blocks on a big screen. On a home network 16 Mbps costs the TV nothing more to decode
     (hardware), and the server's congestion control still lowers it when the link can't
     carry it. Set only while the bitrate isn't the user's own choice in the player's
     settings (ours carries a marker; a value without it was picked by hand). */
  if (/\/streaming\/stream\//.test(location.pathname)) {
    try {
      var brLs = window.localStorage, brPre = null;
      for (var bi = 0; bi < brLs.length; bi++) {
        var bk = brLs.key(bi);
        if (/_streaming_stream__encoder$/.test(bk)) { brPre = bk.slice(0, -'_encoder'.length); break; }
      }
      if (!brPre) brPre = (location.origin + location.pathname).replace(/[^a-zA-Z0-9.]/g, '_');
      var brKey = brPre + '_video_bitrate', brMine = brLs.getItem('arcade_video_bitrate');
      var brCur = brLs.getItem(brKey);
      if (brCur === null || brCur === brMine) {
        brLs.setItem(brKey, '16000');
        brLs.setItem(brKey + '_explicit_choice', 'true');
        brLs.setItem('arcade_video_bitrate', '16000');
      }
    } catch (e) { }
  }

  /* ---- stream player: a sound buffer as deep as the TV's audio blocks ----------------
     The player buffers only ~50 ms of sound (aim 2 packets, drop the oldest past ~70 ms),
     made for computers that play audio in small blocks. Many TVs pull audio in big blocks
     (a Google TV Streamer: 8192 samples = 170 ms, AudioContext.baseLatency). Between pulls
     the buffer overflowed and dropped sound; at each pull it ran dry: the sound phased in
     and out. Where blocks are large, size the player's buffer to them: deep enough for one
     block, no deeper (every extra ms is sound behind the picture). The page also throws
     packets away while the buffer reads 80 ms or more; it is told the depth above two
     blocks (what the queue may hold here), so its limit means what it means on a computer. Only in the stream player's
     frame; on TVs with small blocks the player's own sizes stay. */
  if (/\/streaming\/stream\//.test(location.pathname) && window.AudioWorklet && window.AudioContext) {
    var blockMs = 0, bufferMs = 0;
    try {
      Object.defineProperty(window, 'currentAudioBufferDuration', {
        configurable: true,
        // the queue legitimately holds up to two blocks (target + one block of swing)
        get: function () { return blockMs > 40 ? Math.max(0, bufferMs - 2 * blockMs) : bufferMs; },
        set: function (v) { bufferMs = v; }
      });
    } catch (e) { }
    try {
      var NativeAC = window.AudioContext;
      var AC = function (opts) {
        var ctx = new NativeAC(opts);
        try { blockMs = Math.max(blockMs, (ctx.baseLatency || 0) * 1000); } catch (e) { }
        return ctx;
      };
      AC.prototype = NativeAC.prototype;
      Object.setPrototypeOf(AC, NativeAC);
      window.AudioContext = AC;
      var NativeAWN = window.AudioWorkletNode;
      var AWN = function (ctx, name, opts) {
        var node = new NativeAWN(ctx, name, opts);
        try {
          window.__arcadeAudioCtx = ctx;
          node.port.addEventListener('message', function (e) {
            if (e.data && e.data.type === 'audioBufferSize') window.__arcadeAudio = e.data;
          });
        } catch (e) { }
        return node;
      };
      AWN.prototype = NativeAWN.prototype;
      Object.setPrototypeOf(AWN, NativeAWN);
      window.AudioWorkletNode = AWN;
    } catch (e) { }
    var addModule = AudioWorklet.prototype.addModule;
    AudioWorklet.prototype.addModule = function (url, opts) {
      var self = this, args = arguments;
      if (blockMs <= 40) return addModule.apply(self, args);
      return fetch(url).then(function (r) { return r.text(); }).then(function (src) {
        if (src.indexOf('this.TARGET_MAX = 1 + packets(50);') < 0) return addModule.apply(self, args);
        var b = Math.round(blockMs);
        // Output starts once one block plus 10 ms is queued (deepened by late deliveries up
        // to 40 ms more): that sets the delay. The queue then swings by a whole block at
        // every pull, plus the network's unevenness, so the drop-oldest ceiling sits a block
        // above the target; it only catches real pile-ups, it adds no steady delay.
        src = src.replace('this.TARGET_MIN = 2;', 'this.TARGET_MIN = Math.max(2, packets(' + (b + 10) + '));')
          .replace('this.TARGET_MAX = 1 + packets(50);', 'this.TARGET_MAX = 1 + packets(' + (b + 40) + ');')
          .replace('this.MAX_BUFFER_PACKETS = this.TARGET_MAX + packets(20);',
            'this.MAX_BUFFER_PACKETS = this.TARGET_MAX + packets(' + b + ');')
          // counters for the debug tools: samples in, samples out, current target
          .replace('this.audioBufferQueue.push(pcmData);',
            'this.audioBufferQueue.push(pcmData); this.arcIn = (this.arcIn || 0) + pcmData.length / this.channels;')
          .replace('const samplesPerBuffer = output[0].length;',
            'const samplesPerBuffer = output[0].length; this.arcOut = (this.arcOut || 0) + samplesPerBuffer;')
          .replace('level: level', 'level: level, arcIn: this.arcIn, arcOut: this.arcOut, arcTarget: this.target, arcRate: sampleRate');
        var u = URL.createObjectURL(new Blob([src], { type: 'application/javascript' }));
        return addModule.call(self, u, opts);
      }).catch(function () { return addModule.apply(self, args); });
    };
  }

  /* ---- stream player settings ----------------------------------------------------
     The stream player (RomM's /streaming/ page) has its own settings bar, made for a mouse:
     session volume, mute, Gaming Mode, reload, the emulator's menu, invite links. Only the
     frame that has that bar answers; the shell shows these in its game menu. */
  function playerBar() { return document.getElementById('stream-volume-slider') ? document : null; }
  function playerState() {
    var d = playerBar();
    if (!d) return null;
    var v = d.getElementById('stream-volume-slider'), m = d.getElementById('stream-mute-btn');
    var has = function (id) { return !!d.getElementById(id); };
    return {
      volume: Math.round(parseFloat(v.value || '0') * 100),
      muted: !!(m && /\binactive\b/.test(m.className)),
      gaming: has('gaming-mode-btn'), reload: has('reload-stream-btn'), emulator: has('emulator-menu-btn'),
      invite: !!d.querySelector('.invite-copy[data-permission]')
    };
  }
  function playerDo(what) {
    var d = playerBar();
    if (!d) return;
    var click = function (id) { var b = d.getElementById(id); if (b) b.click(); };
    if (what === 'volUp' || what === 'volDown') {
      var v = d.getElementById('stream-volume-slider');
      var x = Math.max(0, Math.min(1, parseFloat(v.value || '0') + (what === 'volUp' ? 0.1 : -0.1)));
      v.value = String(Math.round(x * 100) / 100);
      v.dispatchEvent(new Event('input', { bubbles: true }));
      v.dispatchEvent(new Event('change', { bubbles: true }));
    } else if (what === 'mute') click('stream-mute-btn');
    else if (what === 'gaming') click('gaming-mode-btn');
    else if (what === 'reload') click('reload-stream-btn');
    else if (what === 'emulator') click('emulator-menu-btn');
    else if (what === 'invitePlayer' || what === 'inviteViewer') {
      // the player copies the link to the clipboard: catch it and hand it to the shell (shown as a QR code)
      var perm = what === 'invitePlayer' ? 'participant' : 'readonly';
      var b = d.querySelector('.invite-copy[data-permission="' + perm + '"]');
      if (!b) return;
      var sent = false;
      var send = function (t) { if (!sent && t) { sent = true; try { ArcadeTV.postMessage('streamlink:' + perm + ':' + t); } catch (e) { } } };
      try {
        var clip = navigator.clipboard;
        Object.defineProperty(navigator, 'clipboard', { configurable: true, value: {
          writeText: function (t) { send(t); return Promise.resolve(); },
          readText: function () { return Promise.resolve(''); }, write: function () { return Promise.resolve(); } } });
        setTimeout(function () { try { Object.defineProperty(navigator, 'clipboard', { configurable: true, value: clip }); } catch (e) { } }, 1500);
      } catch (e) { }
      b.click();
    }
    setTimeout(function () { var s = playerState(); if (s) try { ArcadeTV.postMessage('streamui:' + JSON.stringify(s)); } catch (e) { } }, 250);
  }

  /* ---- channel ------------------------------------------------------------------- */
  ArcadeTV.onmessage = function (msg) {
    var data;
    try { data = JSON.parse(msg.data); } catch (e) { return; }
    if (!data) return;
    if (data.pads) applyPads(data.pads);
    if (typeof data.stats === 'boolean') setStats(data.stats);
    if (data.streamUi === 'get') {
      var s = playerState();
      if (s) try { ArcadeTV.postMessage('streamui:' + JSON.stringify(s)); } catch (e) { }
    } else if (typeof data.streamUi === 'string') playerDo(data.streamUi);
  };

  // Register this frame with the shell so it starts receiving state.
  ArcadeTV.postMessage('hello');
})();
