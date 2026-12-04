// Why won't a phone join? A headless Chrome opens the TV's phone-controller page like a phone would, presses
// Play, taps the pad a few times, then prints what the page itself knows: its seat, whether it is waiting,
// how many messages it sent and received by kind, its console output and errors, and its visible text.
// Made for the phone page of a guest's TV reached through `adb forward tcp:<port> tcp:<port>`, but any hub
// url works. Reach for padtest.mjs when joining works and the question is a single control.
//
//   node tests/device/dbg.mjs <phone page url>
//   node tests/device/dbg.mjs http://localhost:<port>/<secret>/
//
// Needs a local Chrome (env CHROME = path to chrome when it isn't in the usual place); env PORT = Chrome's
// own DevTools port (default 9361) so it can run next to another test. No npm packages (Node 22+).
//
// A healthy run prints
//   A after play: {"slot":"Player 2","waiting":false,"view":["pad"],"tx":{"sel:hello,Tester A":1},"rx":{"sel:slot,2":1}}
//   after taps:   tx now also counts "sel:b,0" (12 = six taps of the A button at 690,238 on the default
//                 and GameCube pads; the taps at 150,250 land on the left stick and send nothing)
//   dbg / A logs / state: the page's own state after pressing Play a second time as "Tester C";
//                 "EXC ..." in the logs = a script error on the page.
// "waiting":true with a seat = no game is attached on the TV (lobby). No seat at all = the TV said "full".
import { spawn } from 'node:child_process';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const URL_ = process.argv[2];
if (!URL_) { console.error('usage: node tests/device/dbg.mjs <phone page url>'); process.exit(2); }
const CHROME = process.env.CHROME || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe'
  : process.platform === 'darwin' ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : 'google-chrome');
const PORT = +process.env.PORT || 9361;
const prof = mkdtempSync(join(tmpdir(), 'phonetest-'));
const chrome = spawn(CHROME, [
  '--headless=new', `--remote-debugging-port=${PORT}`, `--user-data-dir=${prof}`,
  '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--autoplay-policy=no-user-gesture-required',
  '--no-first-run', 'about:blank'], { stdio: 'ignore' });
const W = ms => new Promise(r => setTimeout(r, ms));
await W(2500);

let seq = 0;
async function page(url) {
  const t = await (await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`, { method: 'PUT' })).json();
  const ws = new WebSocket(t.webSocketDebuggerUrl);
  await new Promise(r => ws.onopen = r);
  const pend = {}; const logs = [];
  ws.onmessage = ev => {
    const m = JSON.parse(ev.data);
    if (m.id && pend[m.id]) { pend[m.id](m); delete pend[m.id]; }
    if (m.method === 'Runtime.consoleAPICalled') logs.push(m.params.args.map(a => a.value ?? a.description).join(' '));
    if (m.method === 'Runtime.exceptionThrown') logs.push('EXC ' + JSON.stringify(m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text));
  };
  const call = (method, params = {}) => new Promise(r => { const id = ++seq; pend[id] = r; ws.send(JSON.stringify({ id, method, params })); });
  await call('Runtime.enable');
  await call('Page.enable');
  await call('Emulation.setDeviceMetricsOverride', { width: 844, height: 390, deviceScaleFactor: 2, mobile: true });
  // count what the page sends and receives, by kind
  await call('Page.addScriptToEvaluateOnNewDocument', { source: `
    window.__rx = {}; window.__tx = {};
    const S = WebSocket.prototype.send;
    WebSocket.prototype.send = function (d) {
      const k = typeof d === 'string' ? (this.url.includes('room') ? 'room:' + (JSON.parse(d).action) : 'sel:' + d.split(',').slice(0, 2).join(',')) : 'bin:' + new Uint8Array(d)[8];
      __tx[k] = (__tx[k] || 0) + 1; return S.call(this, d);
    };
    const desc = Object.getOwnPropertyDescriptor(WebSocket.prototype, 'onmessage');
    Object.defineProperty(WebSocket.prototype, 'onmessage', { set(f) { desc.set.call(this, ev => {
      const d = ev.data; const k = typeof d === 'string' ? (this.url.includes('room') ? 'room:' + (()=>{try{return JSON.parse(d).type}catch(e){return '?'}})() : 'sel:' + d.slice(0, 14)) : (this.url.includes('room') ? 'roombin:' + new Uint8Array(d)[8] : 'selbin');
      __rx[k] = (__rx[k] || 0) + 1; return f.call(this, ev); }); }, get() { return desc.get.call(this); } });
  ` });
  await call('Page.navigate', { url });
  await W(2500);
  const ev = async expr => { const r = await call('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true }); return r.result?.result?.value ?? r.result?.exceptionDetails?.exception?.description; };
  const tap = async (x, y, ms = 150) => {
    await call('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', clickCount: 1 });
    await W(ms);
    await call('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', clickCount: 1 });
  };
  return { ev, tap, logs, call };
}

const A = await page(URL_);
await A.ev(`document.getElementById('name').value='Tester A'; document.getElementById('play').click(); 1`);
await W(5000);
console.log('A after play:', await A.ev(`JSON.stringify({slot: document.getElementById('slotLabel').textContent, waiting: document.getElementById('waiting').classList.contains('on'), view: [...document.querySelectorAll('.view.on,#talk.on')].map(e=>e.id), tx: __tx, rx: __rx, toast: document.getElementById('toast').textContent})`));

for (let i = 0; i < 6; i++) { await A.tap(690, 238, 150); await W(350); await A.tap(150, 250, 400); await W(300); }
console.log('after taps:', await A.ev(`JSON.stringify({slot: document.getElementById('slotLabel').textContent, tx: __tx})`));
await A.ev(`document.getElementById('name').value='Tester C'; document.getElementById('play').click(); 1`);
console.log('dbg:', await A.ev(`JSON.stringify({rs: document.readyState, scripts: document.scripts.length, note: document.getElementById('joinNote').textContent, talkHidden: document.getElementById('talkBtn').hidden, onclick: typeof document.getElementById('play').onclick, tx: typeof __tx, len: document.documentElement.outerHTML.length})`));
console.log('A logs:', A.logs.slice(-15));
console.log('state:', await A.ev(`JSON.stringify({href: location.href.replace(/=[A-Za-z0-9_-]{8,}/g,'=X'), secure: isSecureContext, body: document.body.innerText.slice(0,300)})`));
chrome.kill(); process.exit(0);
