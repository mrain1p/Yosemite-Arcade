// Does the phone page look right? No TV needed: a tiny pretend PhoneHub on localhost serves the app's own
// phone.html and pad files, a headless Chrome opens it at phone size, and screenshots of each view are saved.
// Use it after changing app/assets/phone.html or regenerating the pads, before installing anything.
//
//   node tests/device/phonepage.mjs <assets dir> <out dir> [mode] [accent]
//   node tests/device/phonepage.mjs app/assets tests/device/shots full
//
// mode: full (default; the TV reports seats: join, share, pad, pad menu, chat, portrait pad),
//       old  (the TV only reports a player count: join view only),
//       none (no game running: join view only).
// accent: an id from Settings > Accent color (blue, green, orange, pink) as the TV would say it; none = purple.
// Needs a local Chrome (env CHROME = path to chrome when it isn't in the usual place). Uses ports 8765 (the
// pretend hub) and 9333 (Chrome). No npm packages (Node 22+).
//
// A healthy run prints nothing but "LOG ..." lines the page itself writes, and leaves join-<mode>.png,
// share.png, pad.png, pad-169.png, pad-tablet.png, pad-window.png, pad-menu.png, pad-chat.png, pad-portrait.png in <out dir> (plus a "prof" folder:
// Chrome's throwaway profile). "EXC ..." = a script error on the page.
// It proves layout and that the page's scripts run, with made-up data (a GameCube game, two players);
// it proves nothing about the real hub, seats, or presses reaching a game.
import http from 'node:http';
import { readFileSync, writeFileSync, existsSync, mkdirSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { spawn } from 'node:child_process';
import path from 'node:path';

const [assets, outDir, mode = 'full', accent] = process.argv.slice(2);
if (!assets || !outDir) { console.error('usage: node tests/device/phonepage.mjs <assets dir> <out dir> [full|old|none]'); process.exit(2); }
mkdirSync(outDir, { recursive: true });
const CHROME = process.env.CHROME || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe'
  : process.platform === 'darwin' ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : 'google-chrome');
const info = mode === 'old' ? { game: 'Mario Kart: Double Dash', console: 'Nintendo GameCube', slug: 'ngc', players: 1 }
  : { game: 'Mario Kart: Double Dash', console: 'Nintendo GameCube', slug: 'ngc', players: 1, host: 'Robin',
      seats: [{ n: 1, name: 'Robin', phone: false }, { n: 3, name: 'Alex', phone: true }], seatsKnown: true, free: 2 };
if (accent) info.accent = accent;
const srv = http.createServer((q, r) => {
  const u = new URL(q.url, 'http://x');
  const rest = u.pathname.replace(/^\/s\//, '');
  if (rest === '') { r.writeHead(200, { 'content-type': 'text/html; charset=utf-8' }); return r.end(readFileSync(path.join(assets, 'phone.html'))); }
  if (/^pad_[A-Za-z0-9]+\.(html|json|js|css)$/.test(rest) && existsSync(path.join(assets, rest))) { // (pad_touch.js: the touch rules)
    r.writeHead(200, rest.endsWith('.js') ? { 'content-type': 'text/javascript; charset=utf-8' } : rest.endsWith('.css') ? { 'content-type': 'text/css; charset=utf-8' } : {});
    return r.end(readFileSync(path.join(assets, rest)));
  }
  if (rest === 'info') { if (mode === 'none') { r.writeHead(500); return r.end(); } r.writeHead(200, { 'content-type': 'application/json' }); return r.end(JSON.stringify(info)); }
  if (rest === 'invite') { r.writeHead(200, { 'content-type': 'application/json' }); return r.end(JSON.stringify({ url: 'https://example.test/streaming/?invite=abc' + u.searchParams.get('type') })); }
  r.writeHead(404); r.end();
});
srv.on('upgrade', (q, sock) => {
  const acc = createHash('sha1').update(q.headers['sec-websocket-key'] + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64');
  sock.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + acc + '\r\n\r\n');
  const send = t => { const b = Buffer.from(t); sock.write(Buffer.concat([Buffer.from([0x81, b.length]), b])); };
  sock.once('data', () => { send('slot,2'); setTimeout(() => { send('chat,Alex,nice one'); send('chat,Robin,go go'); }, 300); });
  sock.on('error', () => { });
});
await new Promise(res => srv.listen(8765, res));

const chrome = spawn(CHROME, ['--headless=new', '--remote-debugging-port=9333', '--user-data-dir=' + path.resolve(outDir, 'prof'), '--no-first-run', 'about:blank'], { stdio: 'ignore' });
let targets;
for (let i = 0; i < 50; i++) { try { targets = await (await fetch('http://localhost:9333/json')).json(); if (targets.length) break; } catch (e) { } await new Promise(r => setTimeout(r, 200)); }
if (!targets) { console.error('Chrome did not start: set CHROME to its path'); srv.close(); process.exit(1); }
const page = targets.find(t => t.type === 'page');
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise(r => ws.onopen = r);
let id = 0; const pend = new Map();
ws.onmessage = e => { const m = JSON.parse(e.data); if (m.id && pend.has(m.id)) { pend.get(m.id)(m); pend.delete(m.id); } if (m.method === 'Runtime.exceptionThrown') console.log('EXC', JSON.stringify(m.params.exceptionDetails).slice(0, 400)); if (m.method === 'Runtime.consoleAPICalled') console.log('LOG', m.params.args.map(a => a.value).join(' ')); };
const send = (method, params = {}) => new Promise(res => { const n = ++id; pend.set(n, res); ws.send(JSON.stringify({ id: n, method, params })); });
const sleep = ms => new Promise(r => setTimeout(r, ms));
const shot = async (name) => { const r = await send('Page.captureScreenshot', { format: 'png' }); writeFileSync(path.join(outDir, name + '.png'), Buffer.from(r.result.data, 'base64')); };
const ev = async (x) => { const r = await send('Runtime.evaluate', { expression: x, awaitPromise: true }); return r.result && r.result.result && r.result.result.value; };
await send('Runtime.enable'); await send('Page.enable');
await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 1, mobile: true });
await send('Page.navigate', { url: 'http://localhost:8765/s/' });
await sleep(1500);
await ev("localStorage.setItem('arcade.name','Sam'); document.getElementById('name').value='Sam'");
await shot('join-' + mode);
if (mode === 'full') {
  await ev("document.getElementById('shareBtn').click()"); await sleep(600); await shot('share');
  await ev("document.getElementById('shareBack').click()");
  await send('Emulation.setDeviceMetricsOverride', { width: 844, height: 390, deviceScaleFactor: 1, mobile: true });
  await ev("document.getElementById('play').click()"); await sleep(1500); await shot('pad');
  // other screens sideways: the face keeps a phone's size, sits at the bottom, its hands spread (PadTouch.place)
  for (const [nm, w, h] of [['pad-169', 732, 412], ['pad-tablet', 1280, 800], ['pad-window', 760, 560]]) {
    await send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 1, mobile: true }); await sleep(500); await shot(nm);
  }
  await send('Emulation.setDeviceMetricsOverride', { width: 844, height: 390, deviceScaleFactor: 1, mobile: true }); await sleep(400);
  await ev("document.getElementById('gear').click()"); await sleep(300); await shot('pad-menu');
  await ev("document.getElementById('chatBtn').click()"); await sleep(300); await shot('pad-chat');
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 1, mobile: true });
  await ev("document.getElementById('chatClose').click()"); await sleep(300); await shot('pad-portrait');
}
ws.close(); chrome.kill(); srv.close(); process.exit(0);
