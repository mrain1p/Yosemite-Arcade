// The phone page's Touch (a console with a touch screen, playing on a TV): in a headless Chrome on the page's LAN mode
// with a pretend hub, for DS, 3DS, Switch and Vita: the bar's Touch shows, turns the controller area into one touch
// surface, a drag sends the TV 'm,dx,dy', a tap 'mb,1' then 'mb,0', a finger kept still then dragged holds 'mb,1'
// through the drag, Touch off brings the face back; on SNES there is no Touch. The DS moves its own pointer instead:
// a drag tilts the right stick ('a,2' / 'a,3', back to 0 after), a tap and a hold are button 7 (R2).
// Then the app's controller screen (touchpad.html with {solid, surface}, sideways and upright, a stand-in ArcadePad):
// the same drag, tap and hold for DS and 3DS.
//   node tests/device/touchmode.mjs <assets dir> [--shots <out dir>]
// Ports 8768 (hub) and 9340 (Chrome). Needs Chrome (env CHROME). It checks the page only: RomM's copy sends the same as
// room frame 0x56, which this does not exercise, nor the TV's ring or the seat.
import http from 'node:http';
import { readFileSync, writeFileSync, existsSync, mkdtempSync, rmSync, mkdirSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { spawn, spawnSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import path from 'node:path';

const HUB = 8768, CDP = 9340, assets = process.argv[2];
const shotsAt = process.argv.includes('--shots') ? process.argv[process.argv.indexOf('--shots') + 1] : null;
if (!assets) { console.error('usage: node tests/device/touchmode.mjs <assets dir> [--shots <out dir>]'); process.exit(2); }
if (shotsAt) mkdirSync(shotsAt, { recursive: true });
const CHROME = process.env.CHROME || ['C:/Program Files/Google/Chrome/Application/chrome.exe', 'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
  '/usr/bin/google-chrome', '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'].find(p => existsSync(p)) || 'chrome';
let slug = '';
const srv = http.createServer((q, r) => {
  const rest = new URL(q.url, 'http://x').pathname.replace(/^\/s\//, '');
  if (rest === '') { r.writeHead(200, { 'content-type': 'text/html; charset=utf-8' }); return r.end(readFileSync(path.join(assets, 'phone.html'))); }
  if (/^pad_[A-Za-z0-9]+\.(html|json|js|css)$/.test(rest) && existsSync(path.join(assets, rest))) {
    r.writeHead(200, rest.endsWith('.js') ? { 'content-type': 'text/javascript; charset=utf-8' } : rest.endsWith('.css') ? { 'content-type': 'text/css; charset=utf-8' } : {}); return r.end(readFileSync(path.join(assets, rest)));
  }
  if (rest === 'info') { r.writeHead(200, { 'content-type': 'application/json' }); return r.end(JSON.stringify({ game: 'Test Game', console: 'Test Console', slug, players: 1, host: 'Robin', seats: [{ n: 1, name: 'Robin', phone: false }], seatsKnown: true, free: 3 })); }
  r.writeHead(404); r.end();
});
srv.on('upgrade', (q, sock) => {
  const acc = createHash('sha1').update(q.headers['sec-websocket-key'] + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64');
  sock.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + acc + '\r\n\r\n');
  sock.once('data', () => { const b = Buffer.from('slot,2'); sock.write(Buffer.concat([Buffer.from([0x81, b.length]), b])); });
  sock.on('error', () => { });
});
const sleep = ms => new Promise(r => setTimeout(r, ms));
const prof = mkdtempSync(path.join(tmpdir(), 'touchmode-'));
let chrome, cdp, id = 0; const pend = new Map(), exc = [];
const send = (method, params = {}) => new Promise((res, rej) => { const n = ++id; const t = setTimeout(() => rej(new Error('no answer ' + method)), 20000); pend.set(n, m => { clearTimeout(t); res(m); }); cdp.send(JSON.stringify({ id: n, method, params })); });
const ev = async x => { const r = await send('Runtime.evaluate', { expression: x, awaitPromise: true, returnByValue: true }); if (r.result?.exceptionDetails) throw new Error(r.result.exceptionDetails.exception?.description || r.result.exceptionDetails.text); return r.result?.result?.value; };
const until = async (x, ms) => { for (const end = Date.now() + ms; Date.now() < end; await sleep(50)) if (await ev(x)) return true; return false; };
const tp = (type, x, y) => send('Input.dispatchTouchEvent', { type, touchPoints: type === 'touchEnd' ? [] : [{ x, y, id: 1 }] });
const sent = async () => JSON.parse(await ev('JSON.stringify(window.__sent.splice(0))'));
const RECORD = `window.__sent = []; (function () { var S = WebSocket.prototype.send;
  WebSocket.prototype.send = function (d) { if (typeof d === 'string' && /^(b|a|k|m|mb),/.test(d)) window.__sent.push(d); return S.apply(this, arguments); };
  if (location.protocol !== 'file:') return;
  var p = function (s) { window.__sent.push(s); };
  window.ArcadePad = { b: function (i, v) { p('b,' + i + ',' + v); }, a: function (i, v) { p('a,' + i + ',' + v); },
    k: function (k, v) { p('k,' + k + ',' + v); }, m: function (x, y) { p('m,' + x + ',' + y); }, mb: function (m) { p('mb,' + m); },
    buzz: function () { }, menu: function () { }, hide: function () { }, mic: function () { }, cam: function () { }, touch: function () { },
    pref: function () { }, bar: function () { }, keep: function () { }, chatShown: function () { },
    chat: function () { return '{}'; }, say: function () { }, ready: function () { } }; })();`;
const bad = [];
const want = (ok, what) => { if (!ok) bad.push(slug + ': ' + what); };
async function drag(x0, y0, x1, y1, holdFirst) {
  await tp('touchStart', x0, y0);
  if (holdFirst) await sleep(450);
  for (let k = 1; k <= 8; k++) { await tp('touchMove', x0 + (x1 - x0) * k / 8, y0 + (y1 - y0) * k / 8); await sleep(16); }
  await tp('touchEnd'); await sleep(150);
}
try {
  await new Promise((res, rej) => { srv.once('error', rej); srv.listen(HUB, '127.0.0.1', res); });
  chrome = spawn(CHROME, ['--headless=new', '--remote-debugging-port=' + CDP, '--user-data-dir=' + prof, '--no-first-run', 'about:blank'], { stdio: 'ignore' });
  let targets; for (let i = 0; i < 150 && !targets; i++) { try { const t = await (await fetch('http://127.0.0.1:' + CDP + '/json')).json(); if (t.some(x => x.type === 'page')) targets = t; } catch (e) { } if (!targets) await sleep(200); }
  if (!targets) throw new Error('Chrome did not start');
  cdp = new WebSocket(targets.find(t => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((res, rej) => { cdp.onopen = res; cdp.onerror = rej; });
  cdp.onmessage = e => { const m = JSON.parse(e.data); if (m.id && pend.has(m.id)) { pend.get(m.id)(m); pend.delete(m.id); } if (m.method === 'Runtime.exceptionThrown') exc.push(m.params.exceptionDetails.exception?.description?.split('\n')[0] || m.params.exceptionDetails.text); };
  await send('Runtime.enable'); await send('Page.enable');
  await send('Page.addScriptToEvaluateOnNewDocument', { source: RECORD });
  await send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  await send('Emulation.setDeviceMetricsOverride', { width: 844, height: 390, deviceScaleFactor: 1, mobile: true });
  for (slug of ['nds', '3ds', 'switch', 'psvita', 'snes']) {
    await send('Page.navigate', { url: 'http://127.0.0.1:' + HUB + '/s/' });
    if (!await until(`document.readyState === 'complete' && !!document.getElementById('play') && !document.getElementById('play').hidden && typeof PadTouch === 'function'`, 10000)) { want(false, 'page did not load'); continue; }
    await ev(`document.getElementById('name').value = 'Sam'; document.getElementById('play').click(); 1`);
    if (!await until(`document.getElementById('pad').classList.contains('on') && document.querySelectorAll('#stage [data-c]').length > 0`, 10000)) { want(false, 'face did not load'); continue; }
    await sleep(300);
    const shown = await ev(`!document.getElementById('touchBtn').hidden`);
    if (slug === 'snes') { want(!shown, 'Touch shows on a console without a touch screen'); continue; }
    want(shown, 'no Touch in the bar'); if (!shown) continue;
    await ev(`document.getElementById('touchBtn').click(); 1`);
    want(await until(`!!document.querySelector('#stage .touchface') && document.getElementById('touchBtn').classList.contains('on')`, 3000), 'Touch on did not show the touch surface');
    if (shotsAt) { const r = await send('Page.captureScreenshot', { format: 'png' }); writeFileSync(path.join(shotsAt, 'touch-' + slug + '.png'), Buffer.from(r.result.data, 'base64')); }
    await sent();
    await gestures(slug === 'nds', 150, 150, 650, 320, 60, 360, 400, 200, 600, 250);
    await ev(`document.getElementById('touchBtn').click(); 1`);
    want(await until(`!document.querySelector('#stage .touchface') && document.querySelectorAll('#stage [data-c]').length > 1 && !document.getElementById('touchBtn').classList.contains('on')`, 3000), 'Touch off did not bring the face back');
  }
  // the app's controller screen: touchpad.html with Touch on (PadActivity puts {surface: slug} in the face's options)
  const tpUrl = 'file:///' + path.resolve(assets, 'touchpad.html').split(path.sep).join('/');
  for (const [s, fam] of [['nds', 'DS'], ['3ds', '3DS']]) for (const tall of [false, true]) {
    slug = s + (tall ? ' app upright' : ' app sideways');
    const W = tall ? 390 : 915, H = tall ? 760 : 412;
    await send('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: 1, mobile: true });
    await send('Page.navigate', { url: tpUrl });
    if (!await until(`document.readyState === 'complete' && !!window.TP`, 10000)) { want(false, 'touchpad.html never got ready'); continue; }
    const f = 'pad_' + fam + (tall ? '_tall' : '');
    await ev(`TP.load(${JSON.stringify(readFileSync(path.join(assets, f + '.html'), 'utf8'))}, ${readFileSync(path.join(assets, f + '.json'), 'utf8')}, ${JSON.stringify({ tall, max: 1.12, solid: true, hide: false, surface: s, dev: 'TV' })}); TP.bar({ name: 'Player 1', touch: true, touchOn: true }); 1`);
    await sleep(200);
    want(await ev(`!!document.querySelector('.touchface')`), 'no touch surface');
    if (shotsAt) { const r = await send('Page.captureScreenshot', { format: 'png' }); writeFileSync(path.join(shotsAt, 'touch-' + s + (tall ? '-tall' : '-wide') + '.png'), Buffer.from(r.result.data, 'base64')); }
    const R = await ev(`JSON.stringify(document.querySelector('.touchface').getBoundingClientRect())`).then(JSON.parse);
    const X = t => R.left + R.width * t, Y = t => R.top + R.height * t;
    await sent();
    await gestures(s === 'nds', X(.2), Y(.2), X(.8), Y(.8), X(.1), Y(.9), X(.5), Y(.5), X(.7), Y(.6));
  }
} catch (e) { bad.push('run: ' + e.message); }
finally {
  try { cdp && cdp.close(); } catch (e) { }
  if (chrome?.pid) process.platform === 'win32' ? spawnSync('taskkill', ['/pid', String(chrome.pid), '/T', '/F'], { stdio: 'ignore' }) : chrome.kill('SIGKILL');
  srv.close();
  await sleep(1500); try { rmSync(prof, { recursive: true, force: true, maxRetries: 5 }); } catch (e) { }
}
exc.forEach(x => bad.push('script error: ' + x));
console.log(bad.length ? bad.join('\n') + '\nTOUCH: ' + bad.length + ' problem(s)' : 'TOUCH OK (phone page and the app: DS by its stylus; 3DS, Switch, Vita by the mouse; SNES none)');
process.exit(bad.length ? 1 : 0);

// a drag (the pointer moves, nothing touches), a tap (a touch), a finger still then dragged (held through the drag)
async function gestures(ds, ax, ay, bx, by, tx, ty, hx, hy, ix, iy) {
  const MOVE = ds ? /^a,[23],-?[\d.]+$/ : /^m,-?\d+,-?\d+$/, DOWN = ds ? 'b,7,1' : 'mb,1', UP = ds ? 'b,7,0' : 'mb,0';
  await drag(ax, ay, bx, by);   // a drag: the pointer moves, nothing touches
  let s = await sent();
  want(s.some(m => MOVE.test(m)) && !s.some(m => m === DOWN) && (!ds || s.slice(-2).every(m => /,0$/.test(m))), 'drag sent ' + JSON.stringify(s.slice(0, 6)));
  await tp('touchStart', tx, ty); await sleep(60); await tp('touchEnd'); await sleep(200);   // a tap, in a corner
  s = await sent();
  want(JSON.stringify(s) === JSON.stringify([DOWN, UP]), 'tap sent ' + JSON.stringify(s));
  await drag(hx, hy, ix, iy, true);  // still, then a drag: drawing
  s = await sent();
  const i1 = s.indexOf(DOWN), i0 = s.lastIndexOf(UP);
  want(i1 >= 0 && i0 === s.length - 1 && s.slice(i1, i0).some(m => MOVE.test(m)), 'hold then drag sent ' + JSON.stringify(s));
}
