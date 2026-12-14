// Does the phone page's camera strip (the pictures shown while playing, #padCams) keep off every control of every
// face? No TV and no stream server needed: a headless Chrome opens the app's own phone.html through a pretend
// PhoneHub (as faces.mjs does), joins, puts made-up camera tiles in the strip (a friend; you and a friend; you and
// three friends), and checks the strip at several phone sizes, sideways and upright.
//
//   node tests/device/padcams.mjs <assets dir> [out dir] [--family F] [--shots]
//   node tests/device/padcams.mjs app/assets <scratch>/padcams --family N64 --shots
//
// Sideways, for every tile shown: inside the face and the window, below the bar, over no drawing of the face (the
// same elements the page's notes keep off: not the backdrop or .deco), and no face px inside it that pad_touch.js's
// own rules (PadTouch.at, from a second PadTouch with the face's json) give to a control. Then real touches at each
// tile's centre and near its four corners must send nothing. The waiting note (the hub says "wait") must not overlap
// a tile, and must not cover more of the face with the strip than without it. Upright (the face is hidden behind
// "turn sideways"): the strip sits inside the window, under the bar, with every tile shown.
// A family where the strip has no room for every tile prints how many it showed, and their height in face px (a
// note, not a failure: yours gives way first, then the last friends'; with room for none, none shows).
//
// Needs a local Chrome (env CHROME). Ports 8769 (the pretend hub) and 9343 (Chrome). No npm packages (Node 22+).
// Writes nothing but the shots (--shots: <out dir>/cams-<F>-<W>x<H>-<n>.png for the largest case).
// A healthy run ends with "0 families with problems" and exits 0; a problem prints an indented line under its family.
// It proves placement against the page's own touch rules and drawings, with made-up tiles. It does not prove how a
// real camera looks, that the tiles come and go with real pictures (direct mode, a stream server), or a real
// phone's notch and rounded corners (see design/untested.md).
import http from 'node:http';
import { readFileSync, writeFileSync, existsSync, mkdirSync, readdirSync, mkdtempSync, rmSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { spawn, spawnSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import path from 'node:path';

const HUB_PORT = 8769, CDP_PORT = 9343;
const USAGE = 'usage: node tests/device/padcams.mjs <assets dir> [out dir] [--family F] [--shots]';
const SIDEWAYS = [[844, 390], [915, 412], [740, 360], [667, 375], [932, 430], [1024, 768]], UPRIGHT = [[390, 844], [360, 740]];
const CASES = [{ me: false, friends: 1 }, { me: true, friends: 1 }, { me: true, friends: 3 }];
const argv = process.argv.slice(2), pos = [];
let only = null, shots = false, usage = false;
for (let i = 0; i < argv.length; i++) {
  if (argv[i] === '--family') { only = argv[++i]; if (!only) usage = true; }
  else if (argv[i] === '--shots') shots = true;
  else if (argv[i].startsWith('--')) usage = true;
  else pos.push(argv[i]);
}
const [assets, outDir] = pos;
if (usage || pos.length < 1 || pos.length > 2 || (shots && !outDir)) { console.error(USAGE); process.exit(2); }
const CHROME = process.env.CHROME || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe'
  : process.platform === 'darwin' ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : 'google-chrome');
if (/[\\/]/.test(CHROME) && !existsSync(CHROME)) { console.error('stopped: no Chrome at ' + CHROME + ': set CHROME to its path'); process.exit(1); }
if (!existsSync(path.join(assets, 'phone.html'))) { console.error('no phone.html in ' + assets); process.exit(2); }
if (shots) mkdirSync(outDir, { recursive: true });
const read = f => readFileSync(path.join(assets, f), 'utf8');
const index = JSON.parse(read('pad_index.json'));
const slugOf = {};
for (const [s, f] of Object.entries(index)) if (!(f in slugOf)) slugOf[f] = s;
const onDisk = readdirSync(assets).map(f => /^pad_([A-Za-z0-9]+)\.json$/.exec(f)).filter(m => m && m[1] !== 'index').map(m => m[1]).sort();
let fams = onDisk;
if (only) { if (!onDisk.includes(only)) { console.error('no pad_' + only + '.json in ' + assets); process.exit(2); } fams = [only]; }
const served = { ...index };
for (const f of fams) if (!slugOf[f] && f !== 'Default') served['zz-cams-' + f] = f;

// ---- the pretend hub: a seat (player 2), then "wait", so the waiting note shows over the face ----
let slug = '';
const srv = http.createServer((q, r) => {
  const rest = new URL(q.url, 'http://x').pathname.replace(/^\/s\//, '');
  if (rest === '') { r.writeHead(200, { 'content-type': 'text/html; charset=utf-8' }); return r.end(readFileSync(path.join(assets, 'phone.html'))); }
  if (rest === 'pad_index.json') { r.writeHead(200, { 'content-type': 'application/json' }); return r.end(JSON.stringify(served)); }
  if (/^pad_[A-Za-z0-9]+\.(html|json|js|css)$/.test(rest) && existsSync(path.join(assets, rest))) {
    r.writeHead(200, rest.endsWith('.js') ? { 'content-type': 'text/javascript; charset=utf-8' } : rest.endsWith('.css') ? { 'content-type': 'text/css; charset=utf-8' } : {});
    return r.end(readFileSync(path.join(assets, rest)));
  }
  if (rest === 'info') {
    r.writeHead(200, { 'content-type': 'application/json' });
    return r.end(JSON.stringify({ game: 'Test Game', console: 'Test Console', slug, players: 1, host: 'Robin', seats: [{ n: 1, name: 'Robin', phone: false }], seatsKnown: true, free: 3 }));
  }
  r.writeHead(404); r.end();
});
const frameOf = s => { const b = Buffer.from(s); return Buffer.concat([Buffer.from([0x81, b.length]), b]); };
srv.on('upgrade', (q, sock) => {
  const acc = createHash('sha1').update(q.headers['sec-websocket-key'] + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64');
  sock.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + acc + '\r\n\r\n');
  sock.once('data', () => { sock.write(frameOf('slot,2')); setTimeout(() => { try { sock.write(frameOf('wait')); } catch (e) { } }, 100); });
  sock.on('error', () => { });
});

// ---- Chrome ----
const prof = mkdtempSync(path.join(tmpdir(), 'padcams-'));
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
async function cleanup() {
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
const touch = (type, x, y) => send('Input.dispatchTouchEvent', { type, touchPoints: type === 'touchEnd' ? [] : [{ x, y, id: 1 }] });

const RECORD = `window.__sent = [];
(function () {
  var S = WebSocket.prototype.send;
  WebSocket.prototype.send = function (d) { if (typeof d === 'string' && /^(b|a|k|m|mb),/.test(d)) window.__sent.push(d); return S.apply(this, arguments); };
})();`;

// made-up tiles in the strip, as the page makes them (a picture, a name), then the page lays itself out again
const PUT = c => `(function () {
  var b = document.getElementById('padCams'); b.innerHTML = '';
  var names = ${JSON.stringify((c.me ? ['You'] : []).concat(['Sam', 'Alex Longname-Person', 'Kim'].slice(0, c.friends)))};
  names.forEach(function (n, i) {
    var t = document.createElement('div'); t.className = 'tile pic' + (n === 'You' && ${c.me} ? ' me' : '');
    t.innerHTML = '<canvas width="240" height="180"></canvas><div class="nm"></div>'; t.lastChild.textContent = n;
    var g = t.firstChild.getContext('2d'); g.fillStyle = 'hsl(' + (i * 80) + ' 50% 40%)'; g.fillRect(0, 0, 240, 180);
    b.appendChild(t);
  });
  dispatchEvent(new Event('resize'));
  return names.length;
})()`;

// what the strip covers: its shown tiles (screen px), and every problem found against the face
const CHECK = `JSON.stringify((function () {
  var box = document.getElementById('padCams'), st = document.getElementById('stage'), sr = st.getBoundingClientRect(), s = sr.width / st.offsetWidth; // (the stage is 844 + the spare width, less on a phone narrower than the face)
  var bar = document.getElementById('bar').getBoundingClientRect(), W = innerWidth, H = innerHeight, tall = H > W, bad = [];
  var shown = [].filter.call(box.children, function (e) { return getComputedStyle(e).display !== 'none'; }).map(function (e) {
    var r = e.getBoundingClientRect(); return { l: r.left, t: r.top, r: r.right, b: r.bottom, me: e.classList.contains('me') };
  });
  var on = box.classList.contains('on') && getComputedStyle(box).display !== 'none';
  if (!on) shown = [];
  var T = window.__T, cs = getComputedStyle(st);
  // the page's Spread moved each hand (PadTouch.place): the same move for this check's own touch map
  T.frame(1, 0, 0, { l: parseFloat(cs.getPropertyValue('--tl')) || 0, c: parseFloat(cs.getPropertyValue('--tc')) || 0, r: parseFloat(cs.getPropertyValue('--tr')) || 0 });
  var drawn = [].filter.call(st.querySelectorAll('*'), function (e) { return !e.closest('.stagebg,.deco'); }).map(function (e) { return e.getBoundingClientRect(); })
    .filter(function (r) { return r.width && r.height && r.width * r.height <= sr.width * sr.height / 4; });
  var over = function (a, r) { return Math.min(a.r, r.right) - Math.max(a.l, r.left) > 0.5 && Math.min(a.b, r.bottom) - Math.max(a.t, r.top) > 0.5; };
  shown.forEach(function (a, i) {
    var nm = 'tile ' + (i + 1);
    if (a.l < -0.5 || a.t < -0.5 || a.r > W + 0.5 || a.b > H + 0.5) bad.push(nm + ' leaves the window');
    if (a.t < bar.bottom - 0.5) bad.push(nm + ' is under the bar');
    if (tall) return;
    if (a.l < sr.left - 0.5 || a.r > sr.right + 0.5 || a.t < sr.top - 0.5 || a.b > sr.bottom + 0.5) bad.push(nm + ' leaves the face');
    var hit = {}, x0 = (a.l - sr.left) / s, x1 = (a.r - sr.left) / s, y0 = (a.t - sr.top) / s, y1 = (a.b - sr.top) / s;
    for (var y = y0; y <= y1 + 0.01; y = y < y1 && y + 1 > y1 ? y1 : y + 1)
      for (var x = x0; x <= x1 + 0.01; x = x < x1 && x + 1 > x1 ? x1 : x + 1) {
        var c = T.at(x, y); if (c) hit[(c.label || c.sym || c.t) + ' (n' + c.n + ')'] = 1;
        if (x >= x1) break;
      }
    var k = Object.keys(hit); if (k.length) bad.push(nm + ' is in the touch area of ' + k.join(', '));
    var d = drawn.filter(function (r) { return over(a, r); }).length; if (d) bad.push(nm + ' covers ' + d + ' drawn element(s) of the face');
  });
  var note = document.getElementById('waiting'), nr = note.getBoundingClientRect(), noteOn = note.classList.contains('on') && nr.width > 0;
  var nb = { l: nr.left, t: nr.top, r: nr.right, b: nr.bottom };
  if (noteOn && shown.some(function (a) { return over(a, nr); })) bad.push('the waiting note overlaps the strip');
  var noteCover = 0;
  if (noteOn && !tall) drawn.forEach(function (r) { var ix = Math.min(nb.r, r.right) - Math.max(nb.l, r.left), iy = Math.min(nb.b, r.bottom) - Math.max(nb.t, r.top); if (ix > 0 && iy > 0) noteCover += ix * iy; });
  var h = shown.length ? (shown[0].b - shown[0].t) / s : 0;
  return { on: on, shown: shown, bad: bad, h: Math.round(h), noteOn: noteOn, noteCover: Math.round(noteCover) };
})())`;

async function phonePage(fam) {
  for (let tries = 0; tries < 2; tries++) {
    await send('Page.navigate', { url: 'http://127.0.0.1:' + HUB_PORT + '/s/' });
    let ok = await until(`document.readyState === 'complete' && !!document.getElementById('play') && !document.getElementById('play').hidden && typeof PadTouch === 'function'`, 10000);
    if (ok) {
      await ev(`document.getElementById('name').value = 'Sam'; document.getElementById('play').click(); 1`);
      ok = await until(`document.getElementById('pad').classList.contains('on') && document.querySelectorAll('#stage [data-c], #stage [data-cap], #stage [data-dpad]').length > 0 && document.getElementById('waiting').classList.contains('on')`, 10000);
    }
    if (ok) {
      // a second set of the touch rules, with this face's own map, to ask what a touch anywhere reaches
      const json = read('pad_' + fam + '.json');
      await ev(`window.__T = PadTouch({ surface: document.createElement('div'), stage: document.createElement('div'), out: function () { return null; } }); window.__T.load('', ${json}); 1`);
      await sleep(200);
      return true;
    }
  }
  return false;
}

const t0 = Date.now();
let failed = false, probs = 0, short = 0;
try {
  await new Promise((res, rej) => { srv.once('error', rej); srv.listen(HUB_PORT, '127.0.0.1', res); })
    .catch(e => { throw new Error('port ' + HUB_PORT + ' (the pretend hub) is not free: ' + e.code); });
  chrome = spawn(CHROME, ['--headless=new', '--remote-debugging-port=' + CDP_PORT, '--user-data-dir=' + prof, '--no-first-run', 'about:blank'], { stdio: 'ignore' });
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

  for (const fam of fams) {
    const lines = [], sizes = [], from = exc.length;
    try {
      slug = slugOf[fam] || (fam === 'Default' ? 'zz-not-a-console' : 'zz-cams-' + fam);
      await send('Emulation.setDeviceMetricsOverride', { width: 844, height: 390, deviceScaleFactor: 1, mobile: true });
      if (!await phonePage(fam)) { lines.push('the page never showed the face with its waiting note (join or load failed)'); }
      else for (const [W, H] of SIDEWAYS.concat(UPRIGHT)) {
        await send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: 1, mobile: true });
        await sleep(60);
        await ev(`document.getElementById('padCams').innerHTML = ''; dispatchEvent(new Event('resize')); 1`);
        const bare = JSON.parse(await ev(CHECK));
        const got = [];
        for (const c of CASES) {
          const n = await ev(PUT(c));
          await sleep(30);
          const r = JSON.parse(await ev(CHECK));
          const at = W + 'x' + H + ' ' + n + ' tile' + (n > 1 ? 's' : '');
          r.bad.forEach(b => lines.push(at + ': ' + b));
          if (r.noteOn && r.noteCover > bare.noteCover + 1) lines.push(at + ': the waiting note covers ' + r.noteCover + ' px of drawings with the strip, ' + bare.noteCover + ' without');
          if (H > W && r.shown.length !== n) lines.push(at + ': upright shows ' + r.shown.length + ' of ' + n);
          if (H < W && r.shown.length < n) { short++; got.push(r.shown.length + '/' + n + (r.shown.length ? '@' + r.h : '')); }
          else if (H < W) got.push(n + '@' + r.h);
          if (r.shown.length && r.shown.some(a => a.me) && r.shown.length < n && n > 1) lines.push(at + ': your own picture stayed while a friend\'s gave way');
          // real touches on what is shown: the centre and near the corners of each tile press nothing
          await ev('window.__sent.splice(0); 1');
          for (const a of r.shown) for (const [x, y] of [[(a.l + a.r) / 2, (a.t + a.b) / 2], [a.l + 3, a.t + 3], [a.r - 3, a.t + 3], [a.l + 3, a.b - 3], [a.r - 3, a.b - 3]]) {
            await touch('touchStart', x, y); await touch('touchEnd', x, y);
          }
          await sleep(120);
          const sent = JSON.parse(await ev('JSON.stringify(window.__sent.splice(0))'));
          if (sent.length) lines.push(at + ': a touch on the strip sent ' + sent.join(' '));
          if (shots && c === CASES[CASES.length - 1]) {
            const s = await send('Page.captureScreenshot', { format: 'png' });
            writeFileSync(path.join(outDir, 'cams-' + fam + '-' + W + 'x' + H + '-' + n + '.png'), Buffer.from(s.result.data, 'base64'));
          }
        }
        if (W > H) sizes.push(W + 'x' + H + ' ' + got.join(' '));
      }
    } catch (e) {
      if (!cdp || cdp.readyState !== 1 || chrome.exitCode !== null) throw e;
      lines.push((e && e.message || String(e)) + ' (the rest of this family not checked)');
    }
    exc.slice(from).slice(0, 3).forEach(x => lines.push('EXC ' + x));
    if (lines.length) { failed = true; probs++; }
    console.log(fam.padEnd(14) + (sizes.length ? sizes.join(' · ') : '-') + (lines.length ? ' · BAD' : ' · ok'));
    for (const l of lines) console.log('    ' + l);
  }
  console.log(fams.length + ' families · tiles shown as count@height (face px) per size, for 1, 2 and 4 pictures · ' + short + ' cases with fewer than all shown · ' + exc.length + ' script errors · ' + probs + ' families with problems · ' + Math.round((Date.now() - t0) / 1000) + ' s');
} catch (e) {
  failed = true;
  console.error('stopped: ' + (e && e.message || e));
} finally {
  await cleanup();
}
process.exit(failed ? 1 : 0);
