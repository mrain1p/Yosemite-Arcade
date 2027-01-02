// What does a guest that can't keep up do to the host's picture? Claims a game as one test account, joins it as the
// other, and lets the guest misbehave in turns while the host's frames are timed. No device needed.
//
//   ROMM_URL=http://<romm> ROMM_ORIGIN=https://<away address> TOKEN_FILE=<host's token> TOKEN_FILE2=<guest's token> \
//     node tests/device/slowguest.mjs <rom id> [seconds per phase, 20] [phases, comma separated]
//
// Phases: alone | good (a guest that keeps up) | key<seconds> (asks a keyframe every so many seconds, as a decoder that
// falls behind does) | slow<kbit/s> (a guest whose line takes no more than that) | frozen (a guest that stops reading).
// Per phase, of the host: frames a second, the share that came late (over 34 ms after the one before), the longest gap,
// keyframes, the biggest frame, kbit/s, and the seat's own rate (CC_RATE). Ends the game without saving a state.
import tls from 'node:tls';
import { readFileSync } from 'node:fs';
import { randomBytes } from 'node:crypto';
const env = process.env, B = env.ROMM_URL, O = env.ROMM_ORIGIN, rom = +process.argv[2], secs = +(process.argv[3] || 20);
const phases = (process.argv[4] || 'alone,good,key1.5,key3,key8,slow4000,slow1500,frozen,alone').split(',');
if (!B || !O || !rom || !env.TOKEN_FILE || !env.TOKEN_FILE2) { console.log('ROMM_URL ROMM_ORIGIN TOKEN_FILE TOKEN_FILE2 and a rom id are needed'); process.exit(2); }
const tok = [env.TOKEN_FILE, env.TOKEN_FILE2].map(f => readFileSync(f, 'utf8').trim());
const sleep = ms => new Promise(r => setTimeout(r, ms));
const api = async (who, method, path, body) => {
  const r = await fetch(B + path, { method, headers: { Authorization: 'Bearer ' + tok[who], 'Content-Type': 'application/json' }, body: body && JSON.stringify(body) });
  const t = await r.text(); let j = null; try { j = JSON.parse(t); } catch { }
  return { s: r.status, j, t };
};
const b64u = s => Buffer.from(s).toString('base64url');
const SET = 'SETTINGS,' + JSON.stringify({ encoder: 'h264enc', framerate: 60, video_bitrate: 16000, audio_bitrate: 128000, rate_control_mode: 'cbr', useCssScaling: false, displayScale: 1, video_fullcolor: false, video_10bit: false, manual_resolution: false, initialClientWidth: 1920, initialClientHeight: 1080 });
const place = url => { const u = new URL(url, O); return { station: u.pathname.replace(/\/$/, '') || '/streaming', token: u.searchParams.get('token') }; };

/** A websocket client whose reading can be held back: the kernel's window then fills, as on a slow line. */
function slowSocket(p) {
  const u = new URL(O), s = tls.connect({ host: u.hostname, port: +(u.port || 443), servername: u.hostname, highWaterMark: 16384 });
  const g = { kbps: 0, frozen: false, bytes: 0, closed: null, up: false };
  g.send = t => {
    const d = Buffer.from(t), m = randomBytes(4), h = d.length < 126 ? Buffer.from([0x81, 0x80 | d.length]) : Buffer.from([0x81, 0xfe, d.length >> 8, d.length & 255]);
    const x = Buffer.alloc(d.length); for (let i = 0; i < d.length; i++) x[i] = d[i] ^ m[i & 3];
    if (!s.destroyed) s.write(Buffer.concat([h, m, x]));
  };
  s.on('secureConnect', () => s.write(`GET ${p.station}/stream/api/websockets?token=${encodeURIComponent(p.token)} HTTP/1.1\r\nHost: ${u.host}\r\nOrigin: ${O}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: ${randomBytes(16).toString('base64')}\r\nSec-WebSocket-Protocol: selkies, selkies.token.${b64u(p.token)}\r\n\r\n`));
  s.on('data', d => {
    if (!g.up) { g.up = true; console.log('  guest:', d.toString('latin1').split('\r\n')[0]); g.send(SET); }
    g.bytes += d.length;
    if (g.frozen) s.pause();
    else if (g.kbps) { s.pause(); setTimeout(() => s.resume(), d.length * 8 / g.kbps); }
  });
  s.on('error', e => { g.closed = e.code; }); s.on('close', () => { g.closed = g.closed || 'closed'; });
  g.set = (kbps, frozen) => { g.kbps = kbps; g.frozen = frozen; if (!frozen) s.resume(); };
  g.end = () => s.destroy();
  return g;
}

const c = await api(0, 'POST', '/api/streaming/sessions', { rom_id: rom, multiplayer: true });
console.log('claim', c.s, c.s === 202 ? c.j.label || c.j.platform : c.t.slice(0, 200)); if (c.s !== 202) process.exit(1);
const { platform: plat, container: cont, claimed_at: at } = c.j, q = `container=${encodeURIComponent(cont)}&claimed_at=${encodeURIComponent(at)}`;
const beat = setInterval(() => api(0, 'POST', `/api/streaming/sessions/${plat}/heartbeat?${q}`).catch(() => { }), 15000);
let code = 0;
try {
  let host = null;
  for (let i = 0; i < 60 && !host; i++) { await sleep(1500); host = (await api(0, 'GET', `/api/streaming/sessions/${plat}/status?claimed_at=${encodeURIComponent(at)}`)).j?.host; }
  if (!host) throw new Error('the game never came up');
  const p = place(host), ws = new WebSocket(O.replace(/^http/, 'ws') + p.station + '/stream/api/websockets?token=' + encodeURIComponent(p.token), { protocols: ['selkies', 'selkies.token.' + b64u(p.token)], headers: { Origin: O } });
  ws.binaryType = 'arraybuffer';
  let id = -1, idAt = 0, bytes = 0, rate = '-', w = null;
  ws.onopen = () => ws.send(SET);
  ws.onclose = e => console.log('host socket closed', e.code, e.reason);
  ws.onmessage = e => {
    if (typeof e.data === 'string') { if (e.data.startsWith('CC_RATE')) rate = e.data.slice(8); return; }
    const d = new Uint8Array(e.data), now = performance.now(); bytes += d.length;
    if (d[0] !== 4 || d.length <= 12) return;
    id = d[2] << 8 | d[3]; idAt = now;
    if (w) { if (w.last) w.gaps.push(now - w.last); w.last = now; w.n++; w.b += d.length; w.max = Math.max(w.max, d.length); if ((d[1] & 15) === 1) w.key++; }
  };
  setInterval(() => { if (ws.readyState === 1 && id >= 0) ws.send(`CLIENT_FRAME_ACK ${id} ${Math.round(performance.now() - idAt)} ${(performance.timeOrigin + performance.now()).toFixed(1)} ${bytes}`); }, 50);
  await sleep(25000);                                   // the game's own start, and the rate's climb
  let guest = null;
  for (const ph of phases) {
    const [, kind, num] = ph.match(/^([a-z]+)([\d.]*)$/);
    if (kind === 'alone') { guest?.end(); guest = null; }
    else if (!guest || guest.closed) {
      const j = await api(1, 'POST', `/api/streaming/sessions/${plat}/join?container=${encodeURIComponent(cont)}`, {});
      if (!j.j?.host) throw new Error('join ' + j.s + ' ' + j.t.slice(0, 200));
      guest = slowSocket(place(j.j.host)); await sleep(3000);
    }
    guest?.set(kind === 'slow' ? +num : 0, kind === 'frozen');
    await sleep(3000);
    const g0 = guest?.bytes || 0; w = { n: 0, b: 0, max: 0, key: 0, gaps: [], last: 0 };
    const t = kind === 'key' ? setInterval(() => guest.send('REQUEST_KEYFRAME'), num * 1000) : null;
    await sleep(secs * 1000); clearInterval(t);
    const r = w; w = null; const g = r.gaps.sort((a, b) => a - b), late = g.filter(x => x > 34).length;
    console.log(ph.padEnd(9), `fps ${(r.n / secs).toFixed(1)}  late ${(100 * late / g.length).toFixed(1)}% (${late})  p99 ${g[Math.floor(g.length * .99)]?.toFixed(0)} ms  longest ${g.at(-1)?.toFixed(0)} ms  keyframes ${r.key}  biggest ${(r.max / 1024).toFixed(0)} KB  ${(r.b * 8 / secs / 1000).toFixed(0)} kbit/s  seat ${rate}` + (guest ? `  | guest took ${((guest.bytes - g0) * 8 / secs / 1000).toFixed(0)} kbit/s${guest.closed ? ', ' + guest.closed : ''}` : ''));
  }
  guest?.end(); ws.close();
} catch (e) { console.log('FAILED', e.message); code = 1; }
clearInterval(beat);
console.log('end', (await api(0, 'DELETE', `/api/streaming/sessions/${plat}?save=false&${q}`)).s);
process.exit(code);
