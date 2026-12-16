// Renders board.html and sheet.html to PNGs with a headless Chrome, one picture per [data-shot] block.
// Same idea as tests/device/phonepage.mjs, but it only opens two local files: no server, no app, no device.
//
//   node tools/pads/tall/render.mjs            -> tools/pads/tall/shots/<name>.png
//   node tools/pads/tall/render.mjs sheet      -> only sheet.html (board = only board.html)
//
// Needs a local Chrome (env CHROME = its path when it is not in the usual place). Uses port 9347.
import { writeFileSync, mkdirSync, rmSync } from 'node:fs';
import { spawn } from 'node:child_process';
import { fileURLToPath, pathToFileURL } from 'node:url';
import os from 'node:os';
import path from 'node:path';

const here = path.dirname(fileURLToPath(import.meta.url));
const only = process.argv[2];
const outDir = path.join(here, 'shots'); mkdirSync(outDir, { recursive: true });
const prof = path.join(os.tmpdir(), 'tall-board-chrome-' + process.pid);
const CHROME = process.env.CHROME || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe'
  : process.platform === 'darwin' ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : 'google-chrome');
const chrome = spawn(CHROME, ['--headless=new', '--remote-debugging-port=9347', '--user-data-dir=' + prof, '--no-first-run', '--hide-scrollbars', 'about:blank'], { stdio: 'ignore' });
let targets;
for (let i = 0; i < 50; i++) { try { targets = await (await fetch('http://localhost:9347/json')).json(); if (targets.length) break; } catch (e) { } await new Promise(r => setTimeout(r, 200)); }
if (!targets) { console.error('Chrome did not start: set CHROME to its path'); process.exit(1); }
const ws = new WebSocket(targets.find(t => t.type === 'page').webSocketDebuggerUrl);
await new Promise(r => ws.onopen = r);
let id = 0; const pend = new Map();
ws.onmessage = e => { const m = JSON.parse(e.data); if (m.id && pend.has(m.id)) { pend.get(m.id)(m); pend.delete(m.id); } if (m.method === 'Runtime.exceptionThrown') console.log('EXC', JSON.stringify(m.params.exceptionDetails).slice(0, 300)); };
const send = (method, params = {}) => new Promise(res => { const n = ++id; pend.set(n, res); ws.send(JSON.stringify({ id: n, method, params })); });
const sleep = ms => new Promise(r => setTimeout(r, ms));
await send('Runtime.enable'); await send('Page.enable');
let count = 0;
for (const [file, width] of [['board.html', 1500], ['sheet.html', 1260]]) {
  if (only && !file.startsWith(only)) continue;
  await send('Emulation.setDeviceMetricsOverride', { width, height: 1000, deviceScaleFactor: 1, mobile: false });
  await send('Page.navigate', { url: pathToFileURL(path.join(here, file)).href });
  await sleep(1200);
  const r = await send('Runtime.evaluate', { returnByValue: true, expression: `JSON.stringify([...document.querySelectorAll('[data-shot]')].map(e => { const b = e.getBoundingClientRect(); return { n: e.dataset.shot, x: b.left + scrollX, y: b.top + scrollY, w: b.width, h: b.height }; }))` });
  for (const s of JSON.parse(r.result.result.value)) {
    const shot = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true, clip: { x: Math.max(0, s.x - 10), y: Math.max(0, s.y - 6), width: s.w + 20, height: s.h + 12, scale: 1 } });
    writeFileSync(path.join(outDir, s.n + '.png'), Buffer.from(shot.result.data, 'base64')); count++;
  }
}
console.log(count + ' pictures in ' + outDir);
ws.close(); chrome.kill();
await sleep(300); try { rmSync(prof, { recursive: true, force: true }); } catch (e) { }
process.exit(0);
