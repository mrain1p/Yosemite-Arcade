#!/usr/bin/env node
// faultproxy.mjs : what does the app show when the server misbehaves? Sits between a device and a RomM
// server and, on command, slows the traffic, holds it, cuts it or refuses it. The screens people see when
// things go wrong (no picture, connection lost, server unreachable, slow game rows) are the least tested
// ones, because the real server is usually fine.
//
//   node tests/device/faultproxy.mjs <server host> <server port> [listen port, default 8899] [--also <listen>=<host>:<port>]...
//
// Then point the app at this PC instead of the server: Settings, server address http://<this PC>:8899
// (from the Android emulator this PC is 10.0.2.2). Use the EMULATOR and the TEST account: the app treats
// the proxy as a new server, so it asks to sign in again, and anything started through it is real.
//
// Type a command and Enter (or append lines to the file given with --control <file>):
//   ok             pass everything (the start state)
//   slow <ms>      hold every piece of data for <ms> before passing it on, both ways
//   stall          hold everything; connections stay open and nothing arrives until `ok`
//   cut            drop every open connection once (a stream dies mid-game); new ones work. With `only`, those it picks
//   down           refuse everything, like a server that is off, until `ok`
//   mute <bytes>   connections opened from now on pass <bytes> from the server, then nothing more from it until
//                  `ok` (what the device sends still goes): a stream that connects but never shows a picture
//   fail           drop each request whose path matches `only` the moment it is sent (a quick failure of
//                  some calls while the rest answer: with `only /api/roms` the game rows fail, the consoles load)
//   only <text>    apply slow / stall only to requests whose path contains <text> (e.g. only /api/roms);
//                  `only` alone clears it. A stream's socket keeps the path it was opened with.
//                  `only raw`: the --also ports alone (an https address's stream and rooms; the main port passes)
//   answer <path> <json>   answer GET requests for exactly <path> (no query) with this JSON, 200, whatever the
//                  mode (`answer <path>` alone forgets it): a server whose stream list is empty, say
//                  `answer /api/streaming/config {"enabled":false,"containers":[]}`
//   status         what is set, and how many connections are open
//   quit
// It prints one line per request (method and path, never the query string or any header).
//
// --also <listen>=<host>:<port> (repeatable) listens on one more port and passes it to another address, under the
// same commands: `--also 443=<server>:443` carries an https address's bytes untouched (TLS end to end). On those
// connections the path can't be read: `only <text>` never matches them (`only raw` picks them alone), and `fail`
// with no `only` drops them at their first bytes; `slow`, `stall`, `cut`, `down` and `mute` reach them. For a stream's socket to go through it, the device must look the https name up to this PC:
// `fakedns.mjs` (the emulator only).
//
// Limits: plain http and ws only on the main port. It passes bytes through untouched, so it cannot stand in front of an
// https address (the certificate would not match). It does not change the server and holds nothing after
// it exits. Node 18+, no npm packages.
import net from 'node:net';
import fs from 'node:fs';
import readline from 'node:readline';

const args = process.argv.slice(2);
let control = null;
const ci = args.indexOf('--control');
if (ci >= 0) { control = args[ci + 1]; args.splice(ci, 2); }
const extra = [];
for (let ai; (ai = args.indexOf('--also')) >= 0; args.splice(ai, 2)) {
  const m = /^(\d+)=([^:]+):(\d+)$/.exec(args[ai + 1] || '');
  if (!m) { console.error('--also wants <listen>=<host>:<port>'); process.exit(2); }
  extra.push({ listen: Number(m[1]), host: m[2], port: Number(m[3]) });
}
const [host, portArg, listenArg] = args;
const port = Number(portArg), listen = Number(listenArg || 8899);
if (!host || !port) { console.error('usage: faultproxy.mjs <server host> <server port> [listen port] [--control <file>]'); process.exit(2); }

let mode = 'ok', slowMs = 0, only = '', muteBytes = 0;
const answers = new Map();             // path -> JSON text this proxy answers itself
let waiters = [];                      // held data waits here until the mode changes
const conns = new Set();
const changed = () => { const w = waiters; waiters = []; w.forEach(f => f()); };
const applies = c => only === 'raw' ? c.raw : !only || (c.path || '').includes(only);
const sleep = ms => new Promise(r => setTimeout(r, ms));

async function gate(c) {
  while (mode === 'stall' && applies(c) && !c.dead) await new Promise(r => waiters.push(r));
  if (mode === 'slow' && applies(c)) await sleep(slowMs);
}
/** A muted connection's bytes from the server: what may still pass of this chunk now (the rest waits). */
async function muted(c, chunk) {
  if (c.limit == null) return chunk;
  while (mode === 'mute' && !c.dead && c.down >= c.limit) await new Promise(r => waiters.push(r));
  if (mode !== 'mute') { c.limit = null; return chunk; }
  const room = c.limit - c.down;
  return chunk.length <= room ? chunk : chunk.subarray(0, room);
}
function pipe(c, from, to, isClient) {
  let chain = Promise.resolve();
  const send = async chunk => {
    await gate(c);
    while (!isClient && chunk.length && !c.dead) {   // a muted connection: pass up to its limit, hold the rest
      const now = await muted(c, chunk);
      if (c.dead || to.destroyed) return;
      to.write(now); c.down += now.length; chunk = chunk.subarray(now.length);
    }
    if (isClient && !c.dead && !to.destroyed) to.write(chunk);
  };
  from.on('data', chunk => {
    if (isClient) {
      const m = /^([A-Z]{3,7}) (\S+) HTTP\/1\.[01]\r\n/.exec(chunk.subarray(0, 2048).toString('latin1'));
      if (m) { c.path = m[2].split('?')[0]; console.log(`  ${m[1]} ${c.path}${answers.has(c.path) ? '   [answered]' : applies(c) && mode !== 'ok' ? '   [' + mode + ']' : ''}`); }
      if (m && m[1] === 'GET' && answers.has(c.path)) {
        const body = Buffer.from(answers.get(c.path));
        c.client.end(`HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n` + body.toString('latin1'), 'latin1');
        c.dead = true; conns.delete(c); c.upstream.destroy();
        return;
      }
      if (mode === 'fail' && applies(c)) { c.close(); return; }
    }
    chain = chain.then(() => send(chunk));
  });
  from.on('end', () => { chain = chain.then(() => { if (!to.destroyed) to.end(); }); });
}
const serve = (toHost, toPort, raw) => client => {
  if (mode === 'down') { client.destroy(); return; }
  const upstream = net.connect(toPort, toHost);
  const c = { client, upstream, path: '', dead: false, down: 0, raw, limit: null };
  if (mode === 'mute' && applies(c)) c.limit = muteBytes;
  conns.add(c);
  const close = () => { if (c.dead) return; c.dead = true; conns.delete(c); client.destroy(); upstream.destroy(); changed(); };
  c.close = close;
  client.on('error', close); upstream.on('error', close);
  client.on('close', close); upstream.on('close', close);
  pipe(c, client, upstream, true);
  pipe(c, upstream, client, false);
};
const server = net.createServer(serve(host, port));
server.on('error', e => { console.error('proxy: ' + e.message); process.exit(1); });
server.listen(listen, '0.0.0.0', () => console.log(`proxy: http://<this PC>:${listen}  ->  ${host}:${port}   (type: ok | slow <ms> | stall | cut | down | mute <bytes> | fail | only <text> | status | quit)`));
for (const x of extra) {
  const more = net.createServer(serve(x.host, x.port, true));
  more.on('error', e => { console.error('proxy: ' + x.listen + ': ' + e.message); process.exit(1); });
  more.listen(x.listen, '0.0.0.0', () => console.log(`proxy: also <this PC>:${x.listen}  ->  ${x.host}:${x.port} (passed untouched)`));
}

function command(line) {
  const [word, ...rest] = line.trim().split(/\s+/);
  const arg = rest.join(' ');
  switch (word) {
    case '': return;
    case 'ok': mode = 'ok'; break;
    case 'slow': mode = 'slow'; slowMs = Math.max(0, Number(arg) || 1000); break;
    case 'stall': mode = 'stall'; break;
    case 'cut': { const hit = [...conns].filter(applies); hit.forEach(c => c.close()); console.log(`proxy: cut ${hit.length} open connection(s)${only ? ' picked by only' : ''}`); return; }
    case 'down': mode = 'down'; [...conns].forEach(c => c.close()); break;
    case 'fail': mode = 'fail'; break;
    case 'mute': mode = 'mute'; muteBytes = Math.max(0, Number(arg) || 0); break;
    case 'only': only = arg; break;
    case 'answer': {
      const sp = arg.indexOf(' ');
      const path = sp < 0 ? arg : arg.slice(0, sp), json = sp < 0 ? '' : arg.slice(sp + 1).trim();
      if (!json) answers.delete(path);
      else { try { JSON.parse(json); } catch { console.log('proxy: not JSON: ' + json); return; } answers.set(path, json); }
      console.log(`proxy: answering ${[...answers.keys()].join(', ') || 'nothing'} itself`);
      return;
    }
    case 'status': break;
    case 'quit': process.exit(0);
    default: console.log('proxy: unknown command: ' + word); return;
  }
  changed();
  console.log(`proxy: ${mode}${mode === 'slow' ? ' ' + slowMs + ' ms' : mode === 'mute' ? ' after ' + muteBytes + ' bytes (new connections)' : ''}${only ? ', only paths containing "' + only + '"' : ''}, ${conns.size} open`);
}
readline.createInterface({ input: process.stdin }).on('line', command);
if (control) {
  let seen = 0;
  try { seen = fs.readFileSync(control, 'utf8').split('\n').length - 1; } catch { fs.writeFileSync(control, ''); }
  setInterval(() => {
    let lines; try { lines = fs.readFileSync(control, 'utf8').split('\n'); } catch { return; }
    for (; seen < lines.length - 1; seen++) command(lines[seen]);
  }, 300);
}
