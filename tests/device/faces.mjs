// Does every control on every controller face send what its map says, and does a touch on its drawing reach it?
// No TV needed: a headless Chrome touches each control at the centre of its drawing, records what the page sent and
// compares that with the control's idx in the face's json. Use it after regenerating the faces (gen_pads.py,
// gen_tall.py) or changing pad_touch.js, phone.html or touchpad.html, before installing anything.
//
//   node tests/device/faces.mjs <assets dir> <out dir> [--family F] [--set wide|app|tall|solid|both|all] [--shots]
//   node tests/device/faces.mjs app/assets tests/device/shots --family GameCube --shots
//
// Four places a face is played by finger (--set picks them; all is the default, both = wide + tall):
//   wide  the phone page beside a TV: a tiny pretend PhoneHub on localhost serves the app's own phone.html and pad
//         files (as phonepage.mjs does), the console slug is set so the page picks the family, the page is opened at
//         844x390 and joins (#play). Before pressing, the page must name the face ("· Game Boy") in its bar. What
//         the page sends to the TV is recorded by wrapping the websocket's send (as padtest.mjs does).
//   app   the app held sideways: touchpad.html opened from disk with a stand-in for the app's ArcadePad bridge,
//         loaded with TP.load(pad_<F>.html, pad_<F>.json, {tall: false}) as StreamTouchPad.load does, at 915x412
//         (a 20:9 phone). The small bar sits top left over the face, so a control under it is reported.
//   tall  the app held upright: the same, with pad_<F>_tall.* and {tall: true}, in a window 48 + h * scale tall, at
//         390 and 820 wide (scale min(width / 390, 1.12)).
//   solid the controller-only screen (TouchFace with {solid: true, hide: false}): sideways at 915x412 the face is
//         drawn whole, its empty top band (PadTouch.TOP_BAND) under a full-width bar strip (nothing else may sit under
//         it), and upright at 390 and 820 as tall.
// Three more views are measured, not pressed ("fits"): the phone page (wide) and the controller-only screen (solid) on
// a 16:9 phone, 667x375, where nothing drawn may end past the screen's left or right edge (a screen narrower than the
// face: its middle pieces slid off both sides, 2026-12-14); and the app over a 4:3 game on an 800x360 phone at Auto
// (app), where no control may lie on one of another hand or of the middle (a hand moved into the black bar beside
// the picture and a middle piece stayed behind: the Genesis's X under its Y).
// Everything is recorded in one form: b,i,v / a,i,v / k,name,v / m,dx,dy / mb,mask.
// Every control: its drawing must sit on its own touch area (within 6 design px, as buttons and stick caps are drawn
// up to 4 px off for their depth; a kidney: the middle of its arc), and not under the bar. Then a button, pill, key, shoulder or kidney is pressed (its own drawing must light, so a touch
// that reached a neighbour with the same idx is caught) and let go; a D-pad is pressed on each of its four arms; a
// stick is pressed, moved right, moved up and let go (its own cap must move), then tapped (its click, if it has one);
// a trackpad is tapped (left click) and slid (mouse moves). Anything sent after a control was let go is reported
// against it. Buttons past 17 and stick axes past 3 fail. Upright, each control's drawing must also move as far as
// its touch area between 390 and 820 wide (the face's side l / c / r against var(--tr / --tc)).
// A tap is only a tap under 220 ms (pad_touch.js); a fresh Chrome is sometimes slower than that between touch down
// and up, so a tap that took longer is tried again (up to three times; the summary counts them) instead of failing.
// --shots saves <out dir>/wide-<F>.png, app-<F>.png, tall-<F>-<width>.png, solid-<F>.png and solid-<F>-<width>.png.
// app also names, as a note (not a failure), any control other than a shoulder drawn in the cameras' corner: friends'
// camera tiles lie over the top right of the game screen there (RoomMedia), hiding it while a camera is on.
//
// Needs a local Chrome (env CHROME = path to chrome when it isn't in the usual place). Uses ports 8767 (the
// pretend hub) and 9339 (Chrome). No npm packages (Node 22+). Writes nothing but the shots; Chrome's
// profile goes to the system temp folder and is deleted at the end (its path is printed if it could not be).
//
// A healthy run prints one line per family, then a summary, and exits 0:
//   NES           wide 5/5 ok · app 5/5 ok · tall@390 5/5 ok · tall@820 5/5 ok · sides ok
//   PS4           wide 15/15 ok · app 15/15 ok · ... · note: 17 dropped by the app (Touchpad)
//   49 families · wide 517/517 · app 517/517 · tall@390 517/517 · tall@820 517/517 · sides 0 apart (411 controls moved) · fits 0 out (3 views) · 0 script errors · 0 families with problems · 420 s
// Button 17 (PS4's touchpad) is sent as b,17 by both pages, so it passes here, but the app drops it (StreamInput
// sends a phone's buttons 0-15 to the seat; 16, Home, opens the app's menu): the note says so. A problem prints an
// indented line under the family ("X: pressed, sent [] want [b,2,1]", "covered by #bar", "drawing sits 25,0 design px from its touch
// area", "cannot read pad_Pico_tall.json: ...") and the run exits 1; so does any script error on a page ("EXC ...").
// It proves that a touch on each drawing reaches that control and that the page sends the control's idx, with
// made-up seats. It does not prove the idx is the right button for that console, that a "key:" name is in the
// key tables, or sizes and gaps (tests/pads/check_faces.py checks those from the files); nor anything about the
// real hub, a real phone's touch screen, the stream seat, or what the emulator does with the button (see the
// arcade-verify skill for that).
import http from 'node:http';
import { readFileSync, writeFileSync, existsSync, mkdirSync, readdirSync, mkdtempSync, rmSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { spawn, spawnSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import path from 'node:path';

const HUB_PORT = 8767, CDP_PORT = 9339, MAX = 1.12, BAR = 48, NEAR = 6, APP_W = 915, APP_H = 412;
const SMALL_W = 667, SMALL_H = 375, GAME_W = 800, GAME_H = 360;   // "fits": a 16:9 phone; a 20:9 one of 360 dp over a 4:3 game
const USAGE = 'usage: node tests/device/faces.mjs <assets dir> <out dir> [--family F] [--set wide|app|tall|solid|both|all] [--shots]';
const SETS = { wide: ['wide'], app: ['app'], tall: ['tall'], solid: ['solid'], both: ['wide', 'tall'], all: ['wide', 'app', 'tall', 'solid'] };
const argv = process.argv.slice(2), pos = [];
let only = null, set = 'all', shots = false, usage = false;
for (let i = 0; i < argv.length; i++) {
  if (argv[i] === '--family') { only = argv[++i]; if (!only) usage = true; }
  else if (argv[i] === '--set') set = argv[++i];
  else if (argv[i] === '--shots') shots = true;
  else if (argv[i].startsWith('--')) usage = true;
  else pos.push(argv[i]);
}
const [assets, outDir] = pos;
if (usage || pos.length !== 2 || !(set in SETS)) { console.error(USAGE); process.exit(2); }
const sets = SETS[set];
const CHROME = process.env.CHROME || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe'
  : process.platform === 'darwin' ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : 'google-chrome');
if (/[\\/]/.test(CHROME) && !existsSync(CHROME)) { console.error('stopped: no Chrome at ' + CHROME + ': set CHROME to its path'); process.exit(1); }
if (!existsSync(path.join(assets, 'phone.html')) || !existsSync(path.join(assets, 'touchpad.html'))) { console.error('no phone.html / touchpad.html in ' + assets); process.exit(2); }
if (shots) mkdirSync(outDir, { recursive: true });
const read = f => { try { return readFileSync(path.join(assets, f), 'utf8'); } catch (e) { throw new Error('cannot read ' + f + ': ' + e.code); } };
const readJson = f => { const t = read(f); try { return JSON.parse(t); } catch (e) { throw new Error('cannot read ' + f + ': ' + e.message); } };
const t0 = Date.now();

// ---- the families: every pad_<F>.json, in pad_index.json's order, Default last; the slug that picks each ----
let index;
try { index = readJson('pad_index.json'); } catch (e) { console.error('stopped: ' + e.message); process.exit(1); }
const slugOf = {};
for (const [s, f] of Object.entries(index)) if (!(f in slugOf)) slugOf[f] = s;
const onDisk = readdirSync(assets).map(f => /^pad_([A-Za-z0-9]+)\.json$/.exec(f)).filter(m => m && m[1] !== 'index').map(m => m[1]);
let fams = [...Object.keys(slugOf).filter(f => onDisk.includes(f)), ...onDisk.filter(f => !(f in slugOf)).sort((a, b) => (a === 'Default') - (b === 'Default') || a.localeCompare(b))];
if (only) { if (!onDisk.includes(only)) { console.error('no pad_' + only + '.json in ' + assets); process.exit(2); } fams = [only]; }
// a face no slug picks gets a made-up one in the pretend hub's pad_index.json, so it can still be pressed (and reported)
const served = { ...index };
for (const f of fams) if (!slugOf[f] && f !== 'Default') served['zz-faces-' + f] = f;

// ---- what a control's idx should make the page send (LAN form), pressed (v 1) or let go (v 0) ----
function wrong(idx) {
  if (typeof idx === 'number') return Number.isInteger(idx) && idx >= 0 && idx <= 17 ? null : 'button ' + idx + ' is outside 0-17';
  if (typeof idx === 'string' && (/^key:./.test(idx) || /^mouse:[1-5]$/.test(idx) || /^a[0-3][+-]$/.test(idx))) return null;
  return 'idx ' + JSON.stringify(idx) + ' means nothing to pad_touch.js';
}
function msgs(idx, v) {
  if (typeof idx === 'number') return ['b,' + idx + ',' + v];
  if (idx.startsWith('key:')) return ['k,' + idx.slice(4) + ',' + v];
  if (idx.startsWith('mouse:')) { const n = +idx.slice(6), bit = n === 1 ? 1 : n === 2 ? 2 : n === 4 ? 8 : n === 5 ? 16 : 4; return ['mb,' + (v ? bit : 0)]; }
  return ['a,' + idx[1] + ',' + (v ? (idx[2] === '-' ? -1 : 1) : 0)];
}
const same = (a, b) => JSON.stringify([...a].sort()) === JSON.stringify([...b].sort());
const show = a => '[' + a.join(' ') + ']';
const nameOf = c => (c.label || c.sym || '') ? String(c.label || c.sym) : c.t + ' n' + c.n;
// The app held sideways, W css px wide: the first camera tile (RoomMedia: 256 x 192 at 1920 wide, 28 from the top,
// 32 from the right). Controls (not shoulders: they sit on the top edge as on the console) whose drawing's centre is in it.
function camCorner(map, pos, W) {
  const k = W / 1920, x0 = W - (256 + 32) * k, x1 = W - 32 * k, y0 = 28 * k, y1 = (28 + 192) * k;
  return map.controls.filter(c => { const p = pos[c.n]; return c.t !== 'shoulder' && p && p.x >= x0 && p.x <= x1 && p.y >= y0 && p.y <= y1; }).map(nameOf);
}

// ---- the pretend hub (phone.html's LAN mode) ----
let slug = '';
const srv = http.createServer((q, r) => {
  const rest = new URL(q.url, 'http://x').pathname.replace(/^\/s\//, '');
  if (rest === '') { r.writeHead(200, { 'content-type': 'text/html; charset=utf-8' }); return r.end(readFileSync(path.join(assets, 'phone.html'))); }
  if (rest === 'pad_index.json') { r.writeHead(200, { 'content-type': 'application/json' }); return r.end(JSON.stringify(served)); }
  if (/^pad_[A-Za-z0-9]+\.(html|json|js|css)$/.test(rest) && existsSync(path.join(assets, rest))) { // the same names PhoneHub serves
    r.writeHead(200, rest.endsWith('.js') ? { 'content-type': 'text/javascript; charset=utf-8' } : rest.endsWith('.css') ? { 'content-type': 'text/css; charset=utf-8' } : {});
    return r.end(readFileSync(path.join(assets, rest)));
  }
  if (rest === 'info') {
    r.writeHead(200, { 'content-type': 'application/json' });
    return r.end(JSON.stringify({ game: 'Test Game', console: 'Test Console', slug, players: 1, host: 'Robin', seats: [{ n: 1, name: 'Robin', phone: false }], seatsKnown: true, free: 3 }));
  }
  r.writeHead(404); r.end();
});
srv.on('upgrade', (q, sock) => {
  const acc = createHash('sha1').update(q.headers['sec-websocket-key'] + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64');
  sock.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + acc + '\r\n\r\n');
  sock.once('data', () => { const b = Buffer.from('slot,2'); sock.write(Buffer.concat([Buffer.from([0x81, b.length]), b])); });
  sock.on('error', () => { });
});

// ---- Chrome, and the end of the run whatever happens ----
const prof = mkdtempSync(path.join(tmpdir(), 'faces-'));
let chrome = null, chromeGone = null, cdp = null, ended = false;
function stopChrome() {
  if (ended) return; ended = true;
  try { cdp && cdp.close(); } catch (e) { }
  if (chrome && chrome.pid && chrome.exitCode === null) {
    if (process.platform === 'win32') spawnSync('taskkill', ['/pid', String(chrome.pid), '/T', '/F'], { stdio: 'ignore' });
    else try { chrome.kill('SIGKILL'); } catch (e) { }
  }
  try { srv.close(); } catch (e) { }
}
async function cleanup() {     // Chrome's helpers hold the profile for a while after it is stopped
  stopChrome();
  if (chromeGone) await Promise.race([chromeGone, sleep(5000)]);
  for (let i = 0; i < 40 && existsSync(prof); i++) { try { rmSync(prof, { recursive: true, force: true }); } catch (e) { await sleep(500); } }
  if (existsSync(prof)) console.error('could not delete Chrome\'s temporary profile: ' + prof);
}
process.on('SIGINT', () => { stopChrome(); try { rmSync(prof, { recursive: true, force: true, maxRetries: 3 }); } catch (e) { } process.exit(130); });

const sleep = ms => new Promise(r => setTimeout(r, ms));
let id = 0; const pend = new Map(), exc = [];
const send = (method, params = {}) => new Promise((res, rej) => {
  const n = ++id;
  const t = setTimeout(() => { pend.delete(n); rej(new Error('Chrome did not answer ' + method)); }, 20000);
  pend.set(n, m => { clearTimeout(t); res(m); });
  cdp.send(JSON.stringify({ id: n, method, params }));
});
const ev = async x => {
  const r = await send('Runtime.evaluate', { expression: x, awaitPromise: true, returnByValue: true });
  if (r.result && r.result.exceptionDetails) throw new Error('evaluate: ' + (r.result.exceptionDetails.exception?.description || r.result.exceptionDetails.text));
  return r.result && r.result.result && r.result.result.value;
};
const until = async (x, ms) => { for (const end = Date.now() + ms; Date.now() < end; await sleep(50)) if (await ev(x)) return true; return false; };
const shot = async n => { const r = await send('Page.captureScreenshot', { format: 'png' }); writeFileSync(path.join(outDir, n + '.png'), Buffer.from(r.result.data, 'base64')); };
const touch = (type, x, y) => send('Input.dispatchTouchEvent', { type, touchPoints: type === 'touchEnd' ? [] : [{ x, y, id: 1 }] });
const sent = async () => JSON.parse(await ev('JSON.stringify(window.__sent.splice(0))'));

// Recorded on every page: the LAN page's socket messages; on touchpad.html (opened from disk) a stand-in ArcadePad.
// __pt: when the last finger went down and up, by the same clock pad_touch.js uses for a tap.
const RECORD = `window.__sent = []; window.__pt = { d: 0, u: 0 };
addEventListener('pointerdown', function () { window.__pt.d = Date.now(); }, true);
addEventListener('pointerup', function () { window.__pt.u = Date.now(); }, true);
(function () {
  var S = WebSocket.prototype.send;
  WebSocket.prototype.send = function (d) { if (typeof d === 'string' && /^(b|a|k|m|mb),/.test(d)) window.__sent.push(d); return S.apply(this, arguments); };
  if (location.protocol !== 'file:') return;
  var p = function (s) { window.__sent.push(s); };
  window.ArcadePad = { b: function (i, v) { p('b,' + i + ',' + v); }, a: function (i, v) { p('a,' + i + ',' + v); },
    k: function (k, v) { p('k,' + k + ',' + v); }, m: function (x, y) { p('m,' + x + ',' + y); }, mb: function (m) { p('mb,' + m); },
    buzz: function () { }, menu: function () { }, hide: function () { }, mic: function () { }, cam: function () { },
    chat: function () { return '{}'; }, say: function () { }, ready: function () { } };
})();`;

// Where each control is drawn (screen px, and design px in the stage), where its touch area's centre is (design px,
// after the page's frame()), whether something else is on top there, and the page's scale.
const WHERE = skip => `JSON.stringify((function () {
  var st = document.getElementById('stage'), R = st.getBoundingClientRect(), sc = R.width / st.offsetWidth;
  var box = document.getElementById('pad'), W = innerWidth, H = innerHeight, cs = getComputedStyle(st);
  // each hand's move (the player's Spread, PadTouch.place): the stage's --tl / --tc / --tr, added to the json's places
  var sh = { l: parseFloat(cs.getPropertyValue('--tl')) || 0, c: parseFloat(cs.getPropertyValue('--tc')) || 0, r: parseFloat(cs.getPropertyValue('--tr')) || 0 };
  return window.__m.controls.map(function (c) {
    var d = sh[c.side] || 0, bx = (c.x0 != null ? c.x0 : c.x) + d, bcx = (c.cx0 != null ? c.cx0 : c.cx) + d;
    var q = function (a) { return st.querySelector('[' + a + '="' + c.n + '"]'); }, el, x, y, jx = bx, jy = c.y;
    el = c.t === 'kidney' ? q('data-kid') : c.t === 'dpad' ? q('data-dpad') : c.t === 'stick' ? q('data-cap') : q('data-c');
    if (!el) return { n: c.n, none: 1 };
    if (c.t === 'kidney') {          // the middle of the arc the kidney is drawn along: its letter is printed there
      var lb = el.querySelector('text.lb'), lr = lb && lb.getBoundingClientRect();
      if (!lr || !lr.width) return { n: c.n, none: 1 };
      x = lr.left + lr.width / 2; y = lr.top + lr.height / 2; jx = bcx + c.r * Math.cos(c.mid * Math.PI / 180); jy = c.cy + c.r * Math.sin(c.mid * Math.PI / 180);
    } else { var r = el.getBoundingClientRect(); if (!r.width || !r.height) return { n: c.n, none: 1 }; x = r.left + r.width / 2; y = r.top + r.height / 2; }
    var e = document.elementFromPoint(x, y), cover = '';
    if (x < 0 || y < 0 || x >= W || y >= H) cover = 'off screen';
    else if (!e || !box.contains(e)) cover = e ? (e.id ? '#' + e.id : e.tagName.toLowerCase()) : 'nothing';
    else if (e.closest('${skip}')) cover = '#' + (e.closest('${skip}').id || '?');
    return { n: c.n, x: x, y: y, cover: cover, hx: (x - R.left) / sc, hy: (y - R.top) / sc, jx: jx, jy: jy };
  }).concat([{ scale: sc }]);
})())`;

// "fits": what is drawn where, without pressing. edge: every part of the kit that is drawn (controls, wells, trays;
// not a plate half the face wide or more, which may run off as the backdrop does) must end inside the screen's left
// and right edges. over: no control's drawing on one of another side (l / c / r): they move apart from each other,
// so only those can meet (round ones as circles).
const FITS = (edge, over) => `JSON.stringify((function () {
  var st = document.getElementById('stage'), W = innerWidth, half = st.offsetWidth / 2, bad = [], M = {}, cs = [];
  window.__m.controls.forEach(function (c) { M[c.n] = c; });
  function own(el) {
    var a = el.getAttribute('data-c') || el.getAttribute('data-dpad') || el.getAttribute('data-kid'), cap = a == null && el.querySelector('[data-cap]');
    return a != null ? M[a] : cap ? M[cap.getAttribute('data-cap')] : null;
  }
  function name(c) { return c ? String(c.label || c.sym || c.t + ' n' + c.n) : 'a drawn part'; }
  [].forEach.call(st.querySelectorAll('.tk'), function (el) {
    var r = el.getBoundingClientRect(), c = own(el);
    if (!r.width || !r.height || el.offsetWidth >= half || getComputedStyle(el).visibility === 'hidden') return;
    if (${edge} && r.left < -0.5) bad.push(name(c) + ' is drawn ' + Math.round(-r.left) + ' px past the left edge');
    if (${edge} && r.right > W + 0.5) bad.push(name(c) + ' is drawn ' + Math.round(r.right - W) + ' px past the right edge');
    if (c && c.t !== 'kidney') cs.push({ c: c, r: r, round: c.t === 'dpad' || c.t === 'stick' || (c.t === 'btn' && !c.shape && Math.abs(r.width - r.height) < 2) });
  });
  if (${over}) cs.forEach(function (a, i) {
    cs.slice(i + 1).forEach(function (b) {
      if ((a.c.side || 'c') === (b.c.side || 'c')) return;
      var ax = a.r.left + a.r.width / 2, ay = a.r.top + a.r.height / 2, bx = b.r.left + b.r.width / 2, by = b.r.top + b.r.height / 2, d;
      if (a.round && b.round) d = a.r.width / 2 + b.r.width / 2 - Math.hypot(ax - bx, ay - by);
      else if (a.round || b.round) {
        var o = a.round ? a : b, q = a.round ? b.r : a.r, ox = a.round ? ax : bx, oy = a.round ? ay : by;
        d = o.r.width / 2 - Math.hypot(Math.max(q.left - ox, 0, ox - q.right), Math.max(q.top - oy, 0, oy - q.bottom));
      } else d = Math.min(Math.min(a.r.right, b.r.right) - Math.max(a.r.left, b.r.left), Math.min(a.r.bottom, b.r.bottom) - Math.max(a.r.top, b.r.top));
      if (d > 1) bad.push(name(a.c) + ' (side ' + (a.c.side || 'c') + ') lies ' + Math.round(d) + ' px over ' + name(b.c) + ' (side ' + (b.c.side || 'c') + ')');
    });
  });
  return bad;
})())`;

// While a control is held: is its own drawing the one showing it (pad_touch.js lights the control it hit)? If not,
// which control is lit instead.
const LIT = c => `(function () {
  var st = document.getElementById('stage'), n = ${JSON.stringify(String(c.n))}, t = ${JSON.stringify(c.t)}, e;
  if (t === 'dpad') { e = st.querySelector('[data-dpad="' + n + '"]'); return !!(e && e.classList.contains('on') && e.getAttribute('data-dir')) || 'no arm lit'; }
  if (t === 'stick') { e = st.querySelector('[data-cap="' + n + '"]'); return !!(e && e.style.transform) || 'its cap did not move'; }
  e = st.querySelector(t === 'kidney' ? '[data-kid="' + n + '"]' : '[data-c="' + n + '"]');
  if (e && e.classList.contains('on')) return true;
  var o = st.querySelector('[data-c].on, [data-kid].on');
  return o ? 'n' + (o.getAttribute('data-c') || o.getAttribute('data-kid')) + ' lit instead' : 'nothing lit';
})()`;

// Presses one control and checks every message; returns the problems ([] = fine).
async function check(c, at, scale, W, H, names) {
  const bad = [], nm = nameOf(c);
  const collect = async n => {               // a moved finger can reach the page a frame late: wait for it, briefly
    const got = [];
    for (const end = Date.now() + (n ? 600 : 80); ;) {
      got.push(...await sent());
      if ((n && got.length >= n) || Date.now() >= end) return got;
      await sleep(15);
    }
  };
  const step = async (what, want, act, tap) => {
    for (let tries = 0; ; tries++) {
      await act();
      const got = await collect(want.length);
      if (same(got, want)) return true;
      if (tap) {                              // was it a tap at all, by pad_touch.js's clock?
        const gap = await ev('window.__pt.u - window.__pt.d');
        if (gap >= 220 && !got.length) {
          if (tries < 3) { slowTaps++; await sleep(100); await sent(); continue; }
          bad.push(nm + ': ' + what + ', not tested: Chrome took ' + gap + ' ms between touch down and up (a tap is under 220 ms)');
          return false;
        }
      }
      bad.push(nm + ': ' + what + ', sent ' + show(got) + ' want ' + show(want));
      return false;
    }
  };
  const lit = async what => {
    const l = await ev(LIT(c));
    if (l === true) return;
    const other = typeof l === 'string' && /^n(\S+) lit instead$/.exec(l);
    const on = names[other && other[1]] || '?';
    bad.push(nm + ': ' + what + ', but ' + (other ? (/ n\d+$/.test(on) ? on : on + ' (n' + other[1] + ')') + ' lit instead (the touch reached another control)' : l));
  };
  const down = (x, y) => touch('touchStart', Math.min(W - 1, Math.max(0, x)), Math.min(H - 1, Math.max(0, y)));
  const move = async (x, y) => { await touch('touchMove', Math.min(W - 1, Math.max(0, x)), Math.min(H - 1, Math.max(0, y))); await sleep(10); };
  const up = () => touch('touchEnd');
  if (['btn', 'pill', 'key', 'shoulder', 'kidney'].includes(c.t)) {
    const w = wrong(c.idx);
    if (w) return [nm + ': ' + w];
    await step('pressed', msgs(c.idx, 1), () => down(at.x, at.y));
    await lit('pressed');
    await sleep(30);
    await step('let go', msgs(c.idx, 0), up);
  } else if (c.t === 'dpad') {
    const idx = c.idx || [12, 13, 14, 15], a = c.s * 0.3 * scale;
    if (!Array.isArray(idx) || idx.length !== 4) return [nm + ': idx ' + JSON.stringify(c.idx) + ' must be 4 values (up, down, left, right)'];
    const arms = [['up', 0, -a], ['down', 0, a], ['left', -a, 0], ['right', a, 0]];
    for (let k = 0; k < 4; k++) {
      const w = wrong(idx[k]);
      if (w) { bad.push(nm + ': ' + arms[k][0] + ' ' + w); continue; }
      await step(arms[k][0] + ' pressed', msgs(idx[k], 1), () => down(at.x + arms[k][1], at.y + arms[k][2]));
      await lit(arms[k][0] + ' pressed');
      await step(arms[k][0] + ' let go', msgs(idx[k], 0), up);
    }
  } else if (c.t === 'stick') {
    const R = c.B * 0.30 * scale * 1.25, t = Date.now();
    if (c.click != null && wrong(c.click)) bad.push(nm + ': click ' + wrong(c.click));
    if (c.digital) {
      const idx = c.idx || [12, 13, 14, 15];
      if (!Array.isArray(idx) || idx.length !== 4 || idx.some(wrong)) return [...bad, nm + ': idx ' + JSON.stringify(c.idx) + ' must be 4 sendable values (up, down, left, right)'];
      await step('pressed', [], () => down(at.x, at.y));
      await step('moved right', msgs(idx[3], 1), () => move(at.x + R, at.y));
      await lit('moved right');
      await step('moved up', [...msgs(idx[0], 1), ...msgs(idx[3], 0)], () => move(at.x, at.y - R));
      await sleep(Math.max(0, 260 - (Date.now() - t)));            // held long enough not to count as a tap
      await step('let go', msgs(idx[0], 0), up);
    } else {
      const ax = c.axes || [];
      if (ax.length !== 2 || ax[0] === ax[1] || ax.some(v => !Number.isInteger(v) || v < 0 || v > 3)) return [...bad, nm + ': axes ' + JSON.stringify(c.axes) + ' must be two of 0-3 (0/1 left stick, 2/3 right)'];
      await step('pressed', [], () => down(at.x, at.y));
      await step('moved right', ['a,' + ax[0] + ',1'], () => move(at.x + R, at.y));
      await lit('moved right');
      await step('moved up', ['a,' + ax[0] + ',0', 'a,' + ax[1] + ',-1'], () => move(at.x, at.y - R));
      await sleep(Math.max(0, 260 - (Date.now() - t)));
      await step('let go', ['a,' + ax[1] + ',0'], up);
    }
    await sleep(30);
    const want = c.click != null && !wrong(c.click) ? [...msgs(c.click, 1), ...msgs(c.click, 0)] : [];
    await step('tapped', want, async () => { await down(at.x, at.y); await up(); await sleep(180); }, true);
  } else if (c.t === 'trackpad') {
    await step('tapped', ['mb,1', 'mb,0'], async () => { await down(at.x, at.y); await up(); await sleep(150); }, true);
    await down(at.x - 20, at.y);
    for (let i = 1; i <= 4; i++) await move(at.x - 20 + 10 * i, at.y);
    await sleep(300); await up();
    const got = await sent(), mv = got.filter(s => s.startsWith('m,')).map(s => s.split(',').map(Number));
    if (!mv.length || got.length !== mv.length || mv.reduce((s, m) => s + m[1], 0) <= 0 || mv.some(m => m[2] !== 0))
      bad.push(nm + ': slid right, sent ' + show(got) + ' want only m,dx,0 with dx > 0');
  } else bad.push(nm + ': type ' + c.t + ' is not one this check knows');
  return bad;
}

// Runs every control of one loaded face; returns {ok, total, bad[], pos{n: where}}.
async function runFace(map, skip, W, H) {
  let where = JSON.parse(await ev(WHERE(skip)));
  const scale = where.pop().scale, res = { ok: 0, total: map.controls.length, bad: [], pos: {} };
  const names = Object.fromEntries(map.controls.map(c => [String(c.n), nameOf(c)]));
  let prev = null, prevOk = false;
  const late = async () => {                  // anything the last control sent after its checks were done
    const l = await sent();
    if (l.length && prev) { res.bad.push(prev + ': sent after let go ' + show(l)); if (prevOk) res.ok--; }
  };
  for (const c of map.controls) {
    await late();
    prev = nameOf(c); prevOk = false;
    let at = where.find(w => w.n === c.n);
    if (at && at.cover === '#toast' && await until(`getComputedStyle(document.getElementById('toast')).display === 'none'`, 6000)) {
      where = JSON.parse(await ev(WHERE(skip))); where.pop(); at = where.find(w => w.n === c.n);
    }
    if (!at || at.none) { res.bad.push(prev + ': no drawing (no element with its n)'); continue; }
    res.pos[c.n] = at;
    const b = [], dx = at.hx - at.jx, dy = at.hy - at.jy;
    if (Math.abs(dx) > NEAR || Math.abs(dy) > NEAR) b.push(prev + ': drawing sits ' + Math.round(dx) + ',' + Math.round(dy) + ' design px from its touch area');
    if (at.cover) b.push(prev + ': its drawing is covered by ' + at.cover + ' at ' + Math.round(at.x) + ',' + Math.round(at.y));
    else b.push(...await check(c, at, scale, W, H, names));
    if (b.length) res.bad.push(...b); else { res.ok++; prevOk = true; }
  }
  await sleep(150); await late();
  return res;
}

// touchpad.html as StreamTouchPad.load: TP.load(<html as a string>, <the json as it is>, {tall, max}), then the fullest bar
// (TP.bar: the player, the time, Chat with a count, Mic, Camera),
// plus {solid: true, hide: false} for the controller-only screen (solid).
async function touchpad(tp, W, H, html, json, tall, shotName, solid, fits) {
  await send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: 1, mobile: true });
  await send('Page.navigate', { url: tp });
  if (!await until(`document.readyState === 'complete' && !!window.TP`, 10000)) return fits ? ['touchpad.html never got ready'] : { ok: 0, total: JSON.parse(json).controls.length, bad: ['touchpad.html never got ready'], pos: {} };
  await ev(`window.__m = ${json}; TP.load(${JSON.stringify(html)}, window.__m, ${JSON.stringify(Object.assign({ tall, max: MAX }, solid ? { solid: true, hide: false } : {}, fits && fits.opts))}); TP.bar({ name: 'Player 1', short: 'P1', seat: '#9205F2', clock: '9:41', chat: true, unread: 2, mic: true, cam: true, micOn: true, camOn: false }); 1`);
  await sleep(150);
  if (shots) await shot(shotName);
  if (fits) return JSON.parse(await ev(FITS(fits.edge, fits.over)));
  const map = await ev('JSON.stringify(window.__m)').then(JSON.parse);
  return runFace(map, '#bar,#chat', W, H);
}

// The phone page: join, then wait until its bar names the face it should show (a reload once if it does not).
async function phonePage(fam, map) {
  const want = fam === 'Default' ? '· Test Console' : map.name ? '· ' + map.name : '';
  let con = null;
  for (let tries = 0; tries < 2; tries++) {
    await send('Page.navigate', { url: 'http://127.0.0.1:' + HUB_PORT + '/s/' });
    let ok = await until(`document.readyState === 'complete' && !!document.getElementById('play') && !document.getElementById('play').hidden && typeof PadTouch === 'function'`, 10000);
    if (ok) {
      await ev(`document.getElementById('name').value = 'Sam'; document.getElementById('play').click(); 1`);
      ok = await until(`document.getElementById('pad').classList.contains('on') && document.querySelectorAll('#stage [data-c], #stage [data-cap], #stage [data-dpad]').length > 0`, 10000);
    }
    if (!ok) continue;
    if (await until(`document.getElementById('con').textContent === ${JSON.stringify(want)}`, 5000)) return null;
    con = await ev(`document.getElementById('con').textContent`);
  }
  return con === null ? 'the page never showed the face (join or load failed)'
    : 'the page shows "' + con + '", want "' + want + '" (wrong face loaded, or none); not pressed';
}

const total = { fams: 0, bad: 0, exc: 0, side: 0, moved: 0, out: 0, sets: {} };
const tally = (k, r) => { const t = total.sets[k] = total.sets[k] || { ok: 0, n: 0 }; t.ok += r.ok; t.n += r.total; };
for (const k of sets) for (const s of k === 'tall' ? ['tall@390', 'tall@820'] : k === 'solid' ? ['solid', 'solid@390', 'solid@820'] : [k]) total.sets[s] = { ok: 0, n: 0 };
let failed = false, slowTaps = 0;
try {
  await new Promise((res, rej) => { srv.once('error', rej); srv.listen(HUB_PORT, '127.0.0.1', res); })
    .catch(e => { throw new Error('port ' + HUB_PORT + ' (the pretend hub) is not free: ' + e.code); });
  chrome = spawn(CHROME, ['--headless=new', '--remote-debugging-port=' + CDP_PORT, '--user-data-dir=' + prof, '--allow-file-access-from-files', '--no-first-run', 'about:blank'], { stdio: 'ignore' });
  chrome.on('error', () => { });
  chromeGone = new Promise(r => chrome.once('exit', r));
  let targets;
  for (let i = 0; i < 150 && !targets && chrome.exitCode === null; i++) { try { const t = await (await fetch('http://127.0.0.1:' + CDP_PORT + '/json')).json(); if (t.some(x => x.type === 'page')) targets = t; } catch (e) { } if (!targets) await sleep(200); }
  if (!targets) throw new Error('Chrome did not start on port ' + CDP_PORT + ': set CHROME to its path, or free the port');
  cdp = new WebSocket(targets.find(t => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((res, rej) => { cdp.onopen = res; cdp.onerror = rej; });
  cdp.onmessage = e => {
    const m = JSON.parse(e.data);
    if (m.id && pend.has(m.id)) { pend.get(m.id)(m); pend.delete(m.id); }
    if (m.method === 'Runtime.exceptionThrown') { const d = m.params.exceptionDetails; exc.push((d.exception?.description || d.text || '').split('\n')[0] + ' (' + (d.url || '').split('/').pop() + ':' + d.lineNumber + ')'); }
  };
  await send('Runtime.enable'); await send('Page.enable');
  await send('Page.addScriptToEvaluateOnNewDocument', { source: RECORD });
  await send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  const tp = 'file:///' + path.resolve(assets, 'touchpad.html').split(path.sep).join('/');

  for (const fam of fams) {
    total.fams++;
    const parts = [], lines = [], notes = new Set();
    const note17 = m => m.controls.filter(c => c.idx === 17).forEach(c => notes.add('17 dropped by the app (' + nameOf(c) + ')'));
    const errs = (k, from) => { const e = exc.slice(from); if (e.length) { total.exc += e.length; lines.push(...e.slice(0, 3).map(x => k + ': EXC ' + x)); } return e.length; };
    const report = (k, r, from) => {
      tally(k, r);
      const e = errs(k, from);
      parts.push(k + ' ' + r.ok + '/' + r.total + (r.bad.length || e ? ' BAD' : ' ok'));
      lines.push(...r.bad.map(b => k + ': ' + b));
    };
    const out = [];                             // "fits": one part for the family, a line per piece that does not
    const fit = (k, bad, from) => { errs(k, from); total.out += bad.length; out.push(...bad.map(b => k + ': ' + b)); };
    try {
      if (sets.includes('wide') || sets.includes('app') || sets.includes('solid')) {
        const map = readJson('pad_' + fam + '.json'), html = read('pad_' + fam + '.html');
        if (!slugOf[fam] && fam !== 'Default') lines.push('wide: no slug in pad_index.json picks this face (pressed with a made-up one)');
        if (sets.includes('wide')) {
          const from = exc.length;
          slug = slugOf[fam] || (fam === 'Default' ? 'zz-not-a-console' : 'zz-faces-' + fam);
          await send('Emulation.setDeviceMetricsOverride', { width: 844, height: 390, deviceScaleFactor: 1, mobile: true });
          const wrongFace = await phonePage(fam, map);
          let r;
          if (wrongFace) r = { ok: 0, total: map.controls.length, bad: [wrongFace] };
          else {
            await sleep(150);
            await ev(`window.__m = { controls: ${JSON.stringify(map.controls)} }; 1`);
            if (shots) await shot('wide-' + fam);
            r = await runFace(map, '#bar,#chatbox,#menu', 844, 390);
            note17(map);
          }
          report('wide', r, from);
          if (!wrongFace) {                     // the same page on a 16:9 phone: it lays itself out again
            const f2 = exc.length;
            await send('Emulation.setDeviceMetricsOverride', { width: SMALL_W, height: SMALL_H, deviceScaleFactor: 1, mobile: true });
            await sleep(250);
            if (shots) await shot('wide-' + fam + '-' + SMALL_W);
            fit('fits wide@' + SMALL_W, JSON.parse(await ev(FITS(true, false))), f2);
          }
        }
        if (sets.includes('app')) {
          const from = exc.length;
          if (fam !== 'Default' && !existsSync(path.join(assets, 'pad_' + fam + '_tall.json'))) lines.push('app: no pad_' + fam + '_tall.json, so the app shows Default sideways too');
          const r = await touchpad(tp, APP_W, APP_H, html, JSON.stringify(map), false, 'app-' + fam);
          note17(map);
          const cam = camCorner(map, r.pos, APP_W);
          if (cam.length) notes.add("in the cameras' corner: " + cam.join(', '));
          report('app', r, from);
          const f2 = exc.length;                // over a 4:3 game on a 360 dp phone, Spread Auto
          fit('fits game@' + GAME_W, await touchpad(tp, GAME_W, GAME_H, html, JSON.stringify(map), false, 'game-' + fam + '-' + GAME_W, false, { edge: true, over: true, opts: { pic: 4 / 3, spread: 1 } }), f2);
        }
        if (sets.includes('solid')) {
          // the controller-only screen, sideways: drawn whole under its bar strip; the bar must cover nothing
          const from = exc.length;
          const r = await touchpad(tp, APP_W, APP_H, html, JSON.stringify(map), false, 'solid-' + fam, true);
          report('solid', r, from);
          const f3 = exc.length;                // the same screen on a 16:9 phone, narrower than the face
          fit('fits solid@' + SMALL_W, await touchpad(tp, SMALL_W, SMALL_H, html, JSON.stringify(map), false, 'solid-' + fam + '-' + SMALL_W + 'w', true, { edge: true, over: false }), f3);
          const tallJson = 'pad_' + fam + '_tall.json';
          if (existsSync(path.join(assets, tallJson))) {
            const tm = readJson(tallJson), th = read('pad_' + fam + '_tall.html'), h = tm.h || 272;
            for (const W of [390, 820]) {
              const s = Math.min(W / 390, MAX), H = Math.round(BAR + h * s), f2 = exc.length;
              report('solid@' + W, await touchpad(tp, W, H, th, JSON.stringify(tm), true, 'solid-' + fam + '-' + W, true), f2);
            }
          }
        }
      }

      if (sets.includes('tall')) {
        const tallJson = 'pad_' + fam + '_tall.json';
        if (!existsSync(path.join(assets, tallJson))) { lines.push('tall: no ' + tallJson + ' (the app would show Default upright)'); parts.push('tall missing'); }
        else {
          const map = readJson(tallJson), html = read('pad_' + fam + '_tall.html'), json = JSON.stringify(map), h = map.h || 272;
          const pos = {};
          for (const W of [390, 820]) {
            const s = Math.min(W / 390, MAX), H = Math.round(BAR + h * s), from = exc.length;
            const r = await touchpad(tp, W, H, html, json, true, 'tall-' + fam + '-' + W);
            note17(map);
            pos[W] = r.pos;
            report('tall@' + W, r, from);
          }
          // the drawing must move as far as the touch area when the screen is wider than the face
          let apart = 0;
          for (const c of map.controls) {
            const a = pos[390][c.n], b = pos[820][c.n];
            if (!a || !b) continue;
            const dj = b.jx - a.jx, dh = b.hx - a.hx;
            if (dh > 1) total.moved++;
            if (Math.abs(dj - dh) > 1.5) { apart++; lines.push('sides: ' + nameOf(c) + ' (side ' + c.side + ') touch area moves ' + dj.toFixed(0) + ', drawing moves ' + dh.toFixed(0)); }
          }
          total.side += apart;
          parts.push(apart ? 'sides ' + apart + ' apart' : 'sides ok');
        }
      }
    } catch (e) {
      if (!cdp || cdp.readyState !== 1 || chrome.exitCode !== null) throw e;   // Chrome is gone: nothing more can be checked
      lines.push((e && e.message || String(e)) + ' (the rest of this family not checked)');
      parts.push('stopped');
    }
    if (sets.some(k => k !== 'tall')) { parts.push(out.length ? 'fits ' + out.length + ' out' : 'fits ok'); lines.push(...out); }
    const bad = lines.length > 0;
    if (bad) { failed = true; total.bad++; }
    console.log(fam.padEnd(14) + parts.join(' · ') + (notes.size ? ' · note: ' + [...notes].join(', ') : ''));
    for (const l of lines) console.log('    ' + l);
  }
  const sum = Object.entries(total.sets).map(([k, t]) => k + ' ' + t.ok + '/' + t.n);
  if (sets.includes('tall')) sum.push('sides ' + total.side + ' apart (' + total.moved + ' controls moved)');
  const fitViews = sets.filter(k => k !== 'tall').length;
  if (fitViews) sum.push('fits ' + total.out + ' out (' + fitViews + (fitViews === 1 ? ' view)' : ' views)'));
  console.log(total.fams + ' families · ' + sum.join(' · ') + ' · ' + total.exc + ' script errors · ' + (slowTaps ? slowTaps + (slowTaps === 1 ? ' slow tap' : ' slow taps') + ' tried again · ' : '') + total.bad + ' families with problems · ' + Math.round((Date.now() - t0) / 1000) + ' s');
} catch (e) {
  failed = true;
  console.error('stopped: ' + (e && e.message || e));
} finally {
  await cleanup();
}
process.exit(failed ? 1 : 0);
