// Does each control on a console's phone pad send the right thing? A headless Chrome opens the phone page
// like a phone would, joins as a player and touches the pad's controls by their label, printing what the
// page sent for each touch. padrun.sh wraps this (starts the game on the TV, reads the QR, quits after).
//
//   node tests/device/padtest.mjs <phone page url> <action>...
//   node tests/device/padtest.mjs http://<tv address>:<port>/<secret>/ A wait:1500 Start:400 drag:Stick:40:0 shot:pad
//
// Actions: "Label" or "Label:holdMs" = touch the control with that aria-label (default 250 ms),
// "wait:ms", "shot:name" = save the phone's view as name.png, "drag:Label:dx:dy" = touch and slide
// "both:L:R:ms" = two controls held together (two fingers), e.g. Mario Kart 8 Deluxe's "Press L+R".
// (sticks, trackpads). Labels are the pad's own: A, B, Start, Stick, D-pad, ... (see app/assets/pad_*.html).
// When a pad has the same label twice (two "Stick"s), "Label#2" is the second one in the page, "Label#1"
// the first (same as plain "Label"); it works everywhere a label does: "Stick#2:400", "drag:Stick#2:0:40".
//
// Needs a local Chrome (env CHROME = path to chrome when it isn't in the usual place). No npm packages
// (Node 22+).
//
// A healthy run prints "joined:" with the seat, the pad's name as the page shows it in its top bar, and
// every label on the pad, then one line per touch:
//   A -> ["b,0,1","b,0,0"] | toast:
// (LAN page: b,/a,/k,/m, messages to the TV; a page that talks to the stream itself: js,b / kd / m2, and our own
// room frames as "room,0x51,<kind>,<index>,<value>" or "room,0x52,0,<TV number hi>,<lo>" for Home by a TV).
// "NO CONTROL <label>" = no control with that label on this pad. Page errors are printed at the end.
// It proves what the page sent, not that the game reacted: look at the TV for that.
import { spawn } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const URL_ = process.argv[2], acts = process.argv.slice(3);
if (!URL_) { console.error('usage: node tests/device/padtest.mjs <phone page url> <action>...'); process.exit(2); }
const CHROME = process.env.CHROME || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe'
  : process.platform === 'darwin' ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : 'google-chrome');
const PORT = 9335;
const chrome = spawn(CHROME, [
  '--headless=new', `--remote-debugging-port=${PORT}`, `--user-data-dir=${mkdtempSync(join(tmpdir(), 'padtest-'))}`,
  '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--no-first-run', 'about:blank'], { stdio: 'ignore' });
const W = ms => new Promise(r => setTimeout(r, ms));
await W(2500);
let seq = 0;
const t = await (await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`, { method: 'PUT' })).json();
const ws = new WebSocket(t.webSocketDebuggerUrl);
await new Promise(r => ws.onopen = r);
const pend = {}, logs = [];
ws.onmessage = ev => {
  const m = JSON.parse(ev.data);
  if (m.id && pend[m.id]) { pend[m.id](m); delete pend[m.id]; }
  if (m.method === 'Runtime.exceptionThrown') logs.push('EXC ' + (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text));
};
const call = (method, params = {}) => new Promise(r => { const id = ++seq; pend[id] = r; ws.send(JSON.stringify({ id, method, params })); });
const ev = async expr => { const r = await call('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true }); return r.result?.result?.value ?? r.result?.exceptionDetails?.exception?.description; };
await call('Runtime.enable');
await call('Emulation.setDeviceMetricsOverride', { width: 844, height: 390, deviceScaleFactor: 2, mobile: true });
await call('Emulation.setTouchEmulationEnabled', { enabled: true });
await call('Page.enable');
// record what the page sends to the stream (keys, mouse, buttons) and its toasts
await call('Page.addScriptToEvaluateOnNewDocument', { source: `
  window.__sent = []; window.__toasts = [];
  const S = WebSocket.prototype.send;
  WebSocket.prototype.send = function (d) {
    if (typeof d === 'string' && /^(kd|ku|m2|js,b|js,a|k,|m,|mb,|b,|a,)/.test(d)) window.__sent.push(d);
    else if (d instanceof ArrayBuffer && d.byteLength === 12) { const b = new Uint8Array(d); if (b[8] >= 0x50 && b[8] <= 0x5f) window.__sent.push('room,0x' + b[8].toString(16) + ',' + b[9] + ',' + b[10] + ',' + b[11]); }
    return S.apply(this, arguments);
  };
` });
await call('Page.navigate', { url: URL_ });
await W(3500);
await ev(`document.getElementById('name').value='Tester'; document.getElementById('play').click(); 1`);
await W(6000);
const state = () => ev(`JSON.stringify({slot: document.getElementById('slotLabel').textContent, pad: ((document.getElementById('con')||{}).textContent||'').replace(/^[^A-Za-z0-9]+/, ''), labels: [...document.querySelectorAll('[data-c]')].map(e => e.getAttribute('aria-label')).join('|')})`);
console.log('joined:', await state());
// "Label#2" = the second control with that label; a label that is itself "#" is "##2"
const where = lab => { const m = /^(.+)#(\d+)$/.exec(lab), name = m ? m[1] : lab, nth = m ? +m[2] : 1;
  return ev(`(() => { const e = [...document.querySelectorAll('[data-c]')].filter(e => e.getAttribute('aria-label') === ${JSON.stringify(name)})[${nth - 1}]; if (!e) return null; const r = e.getBoundingClientRect(); return JSON.stringify({x: r.x + r.width / 2, y: r.y + r.height / 2}); })()`); };
for (const a of acts) {
  const f = a.split(':');
  if (f[0] === 'wait') { await W(+f[1]); continue; }
  if (f[0] === 'shot') { const s = await call('Page.captureScreenshot', { format: 'png' }); writeFileSync(f.slice(1).join(':') + '.png', Buffer.from(s.result.data, 'base64')); continue; }
  if (f[0] === 'both') { // "both:L:R:ms": two controls held together, two fingers (Mario Kart 8's "Press L+R")
    const ps = [JSON.parse(await where(f[1]) || 'null'), JSON.parse(await where(f[2]) || 'null')];
    if (!ps[0] || !ps[1]) { console.log('NO CONTROL', ps[0] ? f[2] : f[1]); continue; }
    await ev('window.__sent.length = 0; 1');
    await call('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: ps.map((p, i) => ({ x: p.x, y: p.y, id: i + 1 })) });
    await W(+f[3] || 400);
    await call('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    await W(350);
    console.log(f[1] + '+' + f[2], '->', await ev('JSON.stringify(window.__sent.slice(0, 8))'));
    continue;
  }
  const lab = f[0] === 'drag' ? f[1] : f[0];
  const p = JSON.parse(await where(lab) || 'null');
  if (!p) { console.log('NO CONTROL', lab); continue; }
  await ev('window.__sent.length = 0; 1');
  await call('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: p.x, y: p.y, id: 1 }] });
  if (f[0] === 'drag') {
    for (let i = 1; i <= 8; i++) { await call('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: p.x + (+f[2]) * i / 8, y: p.y + (+f[3]) * i / 8, id: 1 }] }); await W(40); }
    await W(300);
  } else await W(+f[1] || 250);
  await call('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
  await W(350);
  console.log(lab, '->', await ev('JSON.stringify(window.__sent.slice(0, 8))'), '| toast:', await ev(`(() => { const e = document.getElementById('toast'); return e && e.style.display === 'flex' ? document.getElementById('toastText').textContent : ''; })()`));
}
if (logs.length) console.log(logs.join('\n'));
await ev(`(document.getElementById('leave')||{click(){}}).click(); 1`);
await W(1200);
chrome.kill();
process.exit(0);
