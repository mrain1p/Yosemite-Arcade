// Records tools/video/video.html into a video, frame by frame, with Chrome and ffmpeg (both must be installed).
//
//   python tools/video/build_film.py; python tools/video/music.py
//   node tools/video/render.mjs [out.mp4] [--fps 30] [--from 0] [--to 50] [--sheet sheet.png]
//
// --sheet writes a contact sheet instead of a video, for a quick look: one picture every --every seconds (1.25),
// --cols to a row (5), each --wide pixels (480).
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const opt = (n, d) => { const i = args.indexOf('--' + n); return i < 0 ? d : args.splice(i, 2)[1]; };
const fps = +opt('fps', 30), from = +opt('from', 0), sheet = opt('sheet', null), every = +opt('every', 1.25), cols = +opt('cols', 5), wide = +opt('wide', 480);
let to = opt('to', null);
const out = args[0] || path.join(here, '..', '..', 'docs', 'video', 'yosemite-arcade.mp4');
const music = existsSync(path.join(here, 'music.wav')) ? path.join(here, 'music.wav') : null;   // made by music.py; without it the video is silent
const chrome = process.env.CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const port = 9300 + Math.floor(Math.random() * 500);

const browser = spawn(chrome, ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--force-device-scale-factor=1',
  '--window-size=1920,1080', '--remote-debugging-port=' + port, '--user-data-dir=' + mkdtempSync(path.join(tmpdir(), 'ya-video-')),
  pathToFileURL(path.join(here, 'video.html')).href], { stdio: 'ignore' });
try {
  let page;
  for (let i = 0; i < 60 && !page; i++) {
    await new Promise(r => setTimeout(r, 250));
    try { page = (await (await fetch(`http://127.0.0.1:${port}/json`)).json()).find(p => p.type === 'page'); } catch {}
  }
  if (!page) throw new Error('Chrome did not start');
  const ws = new WebSocket(page.webSocketDebuggerUrl);
  await new Promise((ok, no) => { ws.onopen = ok; ws.onerror = no; });
  let id = 0; const waiting = new Map();
  ws.onmessage = m => { const d = JSON.parse(m.data); if (waiting.has(d.id)) { waiting.get(d.id)(d); waiting.delete(d.id); } };
  const send = (method, params = {}) => new Promise((ok, no) => { waiting.set(++id, d => d.error ? no(new Error(d.error.message)) : ok(d.result)); ws.send(JSON.stringify({ id, method, params })); });
  const js = async expr => (await send('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true })).result.value;
  await send('Emulation.setDeviceMetricsOverride', { width: 1920, height: 1080, deviceScaleFactor: 1, mobile: false });
  await js(`new Promise(r => document.readyState === 'complete' ? r() : addEventListener('load', r))`);
  await js(`Promise.all(Array.from(document.images).concat(window.PRE || []).map(i => i.decode().catch(() => {}))).then(() => 1)`);
  to = to === null ? await js('END') : +to;

  const step = sheet ? every : 1 / fps, n = Math.round((to - from) / step);
  const ff = spawn('ffmpeg', sheet
    ? ['-loglevel', 'error', '-y', '-f', 'image2pipe', '-c:v', 'mjpeg', '-i', '-', '-vf', `scale=${wide}:-1,tile=${cols}x${Math.ceil(n / cols)}`, '-frames:v', '1', sheet]
    : ['-loglevel', 'error', '-y', '-f', 'image2pipe', '-framerate', String(fps), '-c:v', 'mjpeg', '-i', '-',
       ...(music ? ['-ss', String(from), '-i', music, '-c:a', 'aac', '-b:a', '256k', '-shortest'] : []),
       '-vf', 'scale=in_range=full:out_range=tv:out_color_matrix=bt709', '-c:v', 'libx264', '-preset', 'slow', '-crf', '15', '-pix_fmt', 'yuv420p', '-color_range', 'tv', '-colorspace', 'bt709', '-color_primaries', 'bt709', '-color_trc', 'bt709', '-movflags', '+faststart', out],
    { stdio: ['pipe', 'inherit', 'inherit'] });
  await js(`seek(${from}); new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r))).then(() => 1)`);   // the first picture can come out one step stale
  for (let i = 0; i < n; i++) {
    await js(`seek(${(from + i * step).toFixed(4)}); Promise.all(Array.from(document.querySelectorAll('img[data-clip]')).map(i => i.decode().catch(() => {}))).then(() => 1)`);
    const shot = await send('Page.captureScreenshot', { format: 'jpeg', quality: sheet ? 90 : 100, clip: { x: 0, y: 0, width: 1920, height: 1080, scale: 1 } });
    if (!ff.stdin.write(Buffer.from(shot.data, 'base64'))) await new Promise(r => ff.stdin.once('drain', r));
    if (i % 150 === 0) console.log(`frame ${i} of ${n}`);
  }
  ff.stdin.end();
  await new Promise(r => ff.on('close', r));
  console.log('wrote ' + (sheet || out));
  ws.close();
} finally {
  browser.kill();
}
