// Does a phone's press reach an in-browser game? A headless Chrome opens the TV's phone-controller page like
// a phone would, joins as a player and holds one control, while this script asks the game page inside the
// app's WebView (DevTools on localhost:9222) which gamepads and pressed buttons it sees.
//
//   node tests/device/lanphone.mjs <hub url>
//   node tests/device/lanphone.mjs http://<tv address>:<port>/<secret>/
//
// Needs: an in-browser game running on the TV with "Phones as controllers" open (its QR holds the hub url),
// the app's Debug mode on and the WebView's DevTools socket forwarded to 9222 (loop.ps1 connect), and a
// local Chrome (env CHROME = path to chrome when it isn't in the usual place). No npm packages (Node 22+).
// Env TX / TY = where to touch, in page px on an 844x390 phone (default 732,233: the right-hand button).
// Env TV_DEVTOOLS_PORT = the forwarded port when it isn't 9222.
// Controllers are suspended while one of the app's menus is open: close the game menu before running.
//
// A healthy run prints "page:" (game + console the phone page shows), "joined:" (the seat and the pad's
// controls), then four "TV game sees" lines: idle = a pad with nothing pressed, holds = the same pad with a
// button number in "pressed", released = empty again, after leaving = the pad is gone. It also saves
// lanphone.png (the phone's view) in the current folder.
import { spawn } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const URL_ = process.argv[2];
if (!URL_) { console.error('usage: node tests/device/lanphone.mjs <hub url http://host:port/secret/>'); process.exit(2); }
const CHROME = process.env.CHROME || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe'
  : process.platform === 'darwin' ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : 'google-chrome');
const PORT = 9334;
const TV_PORT = +process.env.TV_DEVTOOLS_PORT || 9222;
const chrome = spawn(CHROME, [
  '--headless=new', `--remote-debugging-port=${PORT}`, `--user-data-dir=${mkdtempSync(join(tmpdir(), 'lanphone-'))}`,
  '--no-first-run', 'about:blank'], { stdio: 'ignore' });
const W = ms => new Promise(r => setTimeout(r, ms));
await W(2500);

let seq = 0;
async function attach(wsUrl) {
  const ws = new WebSocket(wsUrl);
  await new Promise(r => ws.onopen = r);
  const pend = {};
  ws.onmessage = ev => { const m = JSON.parse(ev.data); if (m.id && pend[m.id]) { pend[m.id](m); delete pend[m.id]; } };
  const call = (method, params = {}) => new Promise(r => { const id = ++seq; pend[id] = r; ws.send(JSON.stringify({ id, method, params })); });
  const ev = async expr => { const r = await call('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true }); return r.result?.result?.value ?? r.result?.exceptionDetails?.exception?.description; };
  return { call, ev };
}

const t = await (await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`, { method: 'PUT' })).json();
const phone = await attach(t.webSocketDebuggerUrl);
await phone.call('Emulation.setDeviceMetricsOverride', { width: 844, height: 390, deviceScaleFactor: 2, mobile: true });
await phone.call('Emulation.setTouchEmulationEnabled', { enabled: true });
await phone.call('Page.enable');
await phone.call('Page.navigate', { url: URL_ });
await W(3000);
console.log('page:', await phone.ev(`JSON.stringify({game: document.getElementById('game').textContent, console: document.getElementById('console').textContent})`));
await phone.ev(`document.getElementById('name').value='Tester'; document.getElementById('play').click(); 1`);
await W(4000);
const info = await phone.ev(`JSON.stringify({slot: document.getElementById('slotLabel').textContent, view: [...document.querySelectorAll('.view.on')].map(e=>e.id), controls: [...document.querySelectorAll('[data-c]')].map(e=>{const r=e.getBoundingClientRect();return {c:e.dataset.c,cap:e.dataset.cap||e.textContent.trim().slice(0,6),x:Math.round(r.x+r.width/2),y:Math.round(r.y+r.height/2)}}).slice(0,24)})`);
console.log('joined:', info);
const a = { c: 'A?', cap: 'right button', x: +process.env.TX || 732, y: +process.env.TY || 233 };

const tv = (await (await fetch(`http://127.0.0.1:${TV_PORT}/json`)).json()).find(p => p.type === 'page');
const game = await attach(tv.webSocketDebuggerUrl);
const pads = () => game.ev(`JSON.stringify([...navigator.getGamepads()].map(g=>g&&{id:g.id.slice(0,24),pressed:g.buttons.map((b,i)=>b.pressed?i:-1).filter(i=>i>=0)}))`);
console.log('TV game sees (idle):', await pads());
await phone.call('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: a.x, y: a.y, id: 1 }] });
await W(600);
console.log(`TV game sees (phone holds control ${a.c} "${a.cap}"):`, await pads());
await phone.call('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
await W(400);
console.log('TV game sees (released):', await pads());
const shot = await phone.call('Page.captureScreenshot', { format: 'png' });
writeFileSync('lanphone.png', Buffer.from(shot.result.data, 'base64'));
await phone.ev(`(document.getElementById('leave')||{click(){}}).click(); 1`);
await W(1500);
console.log('TV game sees (after leaving):', await pads());
chrome.kill();
process.exit(0);
