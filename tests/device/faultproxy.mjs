#!/usr/bin/env node
// faultproxy.mjs : what does the app show when the server misbehaves? Sits between a device and a RomM
// server and, on command, slows the traffic, holds it, cuts it or refuses it. The screens people see when
// things go wrong (no picture, connection lost, server unreachable, slow game rows) are the least tested
// ones, because the real server is usually fine.
//
//   node tests/device/faultproxy.mjs <server host> <server port> [listen port, default 8899]
//
// Then point the app at this PC instead of the server: Settings, server address http://<this PC>:8899
// (from the Android emulator this PC is 10.0.2.2). Use the EMULATOR and the TEST account: the app treats
// the proxy as a new server, so it asks to sign in again, and anything started through it is real.
//
// Type a command and Enter (or append lines to the file given with --control <file>):
//   ok             pass everything (the start state)
//   slow <ms>      hold every piece of data for <ms> before passing it on, both ways
//   stall          hold everything; connections stay open and nothing arrives until `ok`
//   cut            drop every open connection once (a stream dies mid-game); new ones work
//   down           refuse everything, like a server that is off, until `ok`
//   fail           drop each request whose path matches `only` the moment it is sent (a quick failure of
//                  some calls while the rest answer: with `only /api/roms` the game rows fail, the consoles load)
//   only <text>    apply slow / stall only to requests whose path contains <text> (e.g. only /api/roms);
//                  `only` alone clears it. A stream's socket keeps the path it was opened with.
//   status         what is set, and how many connections are open
//   quit
// It prints one line per request (method and path, never the query string or any header).
//
// Limits: plain http and ws only. It passes bytes through untouched, so it cannot stand in front of an
// https address (the certificate would not match). It does not change the server and holds nothing after
// it exits. Node 18+, no npm packages.
import net from 'node:net';
import fs from 'node:fs';
import readline from 'node:readline';

const args = process.argv.slice(2);
let control = null;
const ci = args.indexOf('--control');
if (ci >= 0) { control = args[ci + 1]; args.splice(ci, 2); }
const [host, portArg, listenArg] = args;
const port = Number(portArg), listen = Number(listenArg || 8899);
if (!host || !port) { console.error('usage: faultproxy.mjs <server host> <server port> [listen port] [--control <file>]'); process.exit(2); }

let mode = 'ok', slowMs = 0, only = '';
let waiters = [];                      // held data waits here until the mode changes
const conns = new Set();
const changed = () => { const w = waiters; waiters = []; w.forEach(f => f()); };
const applies = c => !only || (c.path || '').includes(only);
const sleep = ms => new Promise(r => setTimeout(r, ms));

async function gate(c) {
  while (mode === 'stall' && applies(c) && !c.dead) await new Promise(r => waiters.push(r));
  if (mode === 'slow' && applies(c)) await sleep(slowMs);
}
function pipe(c, from, to, isClient) {
  let chain = Promise.resolve();
  from.on('data', chunk => {
    if (isClient) {
      const m = /^([A-Z]{3,7}) (\S+) HTTP\/1\.[01]\r\n/.exec(chunk.subarray(0, 2048).toString('latin1'));
      if (m) { c.path = m[2].split('?')[0]; console.log(`  ${m[1]} ${c.path}${applies(c) && mode !== 'ok' ? '   [' + mode + ']' : ''}`); }
      if (mode === 'fail' && applies(c)) { c.close(); return; }
    }
    chain = chain.then(() => gate(c)).then(() => { if (!c.dead && !to.destroyed) to.write(chunk); });
  });
  from.on('end', () => { chain = chain.then(() => { if (!to.destroyed) to.end(); }); });
}
const server = net.createServer(client => {
  if (mode === 'down') { client.destroy(); return; }
  const upstream = net.connect(port, host);
  const c = { client, upstream, path: '', dead: false };
  conns.add(c);
  const close = () => { if (c.dead) return; c.dead = true; conns.delete(c); client.destroy(); upstream.destroy(); changed(); };
  c.close = close;
  client.on('error', close); upstream.on('error', close);
  client.on('close', close); upstream.on('close', close);
  pipe(c, client, upstream, true);
  pipe(c, upstream, client, false);
});
server.on('error', e => { console.error('proxy: ' + e.message); process.exit(1); });
server.listen(listen, '0.0.0.0', () => console.log(`proxy: http://<this PC>:${listen}  ->  ${host}:${port}   (type: ok | slow <ms> | stall | cut | down | only <text> | status | quit)`));

function command(line) {
  const [word, ...rest] = line.trim().split(/\s+/);
  const arg = rest.join(' ');
  switch (word) {
    case '': return;
    case 'ok': mode = 'ok'; break;
    case 'slow': mode = 'slow'; slowMs = Math.max(0, Number(arg) || 1000); break;
    case 'stall': mode = 'stall'; break;
    case 'cut': [...conns].forEach(c => c.close()); console.log('proxy: cut every open connection'); return;
    case 'down': mode = 'down'; [...conns].forEach(c => c.close()); break;
    case 'fail': mode = 'fail'; break;
    case 'only': only = arg; break;
    case 'status': break;
    case 'quit': process.exit(0);
    default: console.log('proxy: unknown command: ' + word); return;
  }
  changed();
  console.log(`proxy: ${mode}${mode === 'slow' ? ' ' + slowMs + ' ms' : ''}${only ? ', only paths containing "' + only + '"' : ''}, ${conns.size} open`);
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
