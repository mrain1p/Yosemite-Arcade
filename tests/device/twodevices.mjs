// One made-up person on TWO devices, against a real party. Proves that a device which is NOT in the party
// cannot take the same person's other device out of it (review 2026-12-04, P1), and that party messages sent
// to the whole room under someone's name are ignored (X3).
//
//   ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<file with a test token> node tests/device/twodevices.mjs [name] [seconds]
//
// Before you start it: on a real device or emulator, start a party and set it to Open (anyone on Yosemite
// Arcade can join). The script waits for that party's announcement, then:
//   1. device 1 joins the party; device 2 stays out of it
//   2. device 2 answers the party's state with "I'm not in that party", the way an idle device does
//      (the new way, and the way versions up to 0.26.9 did)
//   3. device 2 sends "left the party" to the whole room with device 1's connection as the sender
//   4. device 1 leaves for real
// After each of 2 and 3 it asks the host for the party again and prints STILL IN (good) or DROPPED (bad).
// The last line is "TWODEVICES OK" or "TWODEVICES FAILED: ...". On the host's screen the made-up person should
// show "joined the party" once and "left the party" once, at the very end.
//
// ROMM_URL = the server's address (no trailing slash). ARCADE_TOKEN_FILE = a text file holding a RomM client
// token of a test account (only used to look the room up and connect; never printed). No npm packages (Node 22+).
// The room name must match Hangout.NAME in the app.
import fs from 'node:fs';
const NAME = process.argv[2] || 'Zed';
const secs = +(process.argv[3] || 150);
const ROOM = 'Yosemite Arcade hangout · ';
const B = (process.env.ROMM_URL || '').replace(/\/+$/, '');
const tokenFile = process.env.ARCADE_TOKEN_FILE;
if (!B || !tokenFile) { console.error('set ROMM_URL (server address) and ARCADE_TOKEN_FILE (file with a test token)'); process.exit(2); }
const H = { Authorization: 'Bearer ' + fs.readFileSync(tokenFile, 'utf8').trim() };
const first = await (await fetch(B + '/api/roms?limit=1&order_by=id&order_dir=asc', { headers: H })).json();
const gid = (first.items || first)[0].id;
const list = await (await fetch(B + '/api/netplay/list?game_id=' + gid, { headers: H })).json();
let best = null, pw = null;
for (const [id, r] of Object.entries(list)) {
  const n = r.room_name || '';
  if (n.startsWith(ROOM) && (!best || id < best)) { best = id; pw = n.slice(ROOM.length); }
}
if (!best) { console.log('no hangout open: open Yosemite Arcade on a device first'); process.exit(1); }

const t0 = Date.now();
const log = (s) => console.log(((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's ' + s);
const rid = () => Math.random().toString(36).slice(2, 12);
let players = {};                      // key -> {socketId, player_name}, as RomM lists the room
let party = null;                      // {pid, host}
const failures = [];

function device(label) {
  const d = { label, key: NAME + '#' + rid().slice(0, 6), ws: null, on: null, lastState: null };
  d.ws = new WebSocket(B.replace('http', 'ws') + '/netplay/socket.io/?EIO=4&transport=websocket');
  const msg = (type, body) => ({ arcade: 1, id: rid(), type, from: NAME, fromKey: d.key, at: Date.now(), ...body });
  d.room = (type, body, as) => d.ws.send('42' + JSON.stringify(['data-message', { ...msg(type, body), to: '*', ...(as || {}) }]));
  d.tell = (name, type, body) => {    // privately, to every connection of that name (as the app does)
    for (const [k, p] of Object.entries(players)) {
      if ((p.player_name || '').toLowerCase() !== name.toLowerCase() || !p.socketId) continue;
      d.ws.send('42' + JSON.stringify(['webrtc-signal', { target: p.socketId, offer: { ...msg(type, body), to: [name] } }]));
    }
  };
  d.ws.onmessage = (e) => {
    const t = String(e.data);
    if (t === '2') { d.ws.send('3'); return; }
    if (t.startsWith('0')) { d.ws.send('40'); return; }
    if (t.startsWith('40')) {
      d.ws.send('421' + JSON.stringify(['join-room', { extra: { sessionid: best, userid: d.key, player_name: NAME }, password: pw }]));
      return;
    }
    if (t.startsWith('431')) {
      log(label + ' is in the hangout');
      const here = () => d.room('here', { ask: true, hidden: false, v: '99.0.0' });
      here(); setInterval(here, 50000);
      return;
    }
    if (!t.startsWith('42')) return;
    const [ev, m] = JSON.parse(t.slice(2));
    if (ev === 'users-updated') { players = m || {}; return; }
    if (ev === 'data-message') {
      if (m.type === 'party-open' && !party && m.from !== NAME) { party = { pid: m.pid, host: m.from }; log('open party of ' + m.from + ' found'); }
      return;
    }
    if (ev !== 'webrtc-signal' || !m.offer || m.offer.arcade !== 1) return;
    const o = m.offer;
    if (o.type === 'here') return;
    if (o.type === 'party-open') { if (!party) { party = { pid: o.pid, host: o.from }; log('open party of ' + o.from + ' found'); } return; }
    log(label + ' got ' + o.type + (o.members ? ' members=' + JSON.stringify(o.members) : ''));
    if (o.type === 'party-state') d.lastState = o;
    if (d.on) d.on(o);
  };
  return d;
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const until = async (what, cond, ms) => {
  const end = Date.now() + ms;
  while (Date.now() < end) { if (cond()) return true; await sleep(200); }
  log('gave up waiting for ' + what);
  return false;
};
const listed = (s) => !!s && (s.members || []).some((n) => String(n).toLowerCase() === NAME.toLowerCase());
const done = (why) => {
  if (why) failures.push(why);
  console.log(failures.length ? 'TWODEVICES FAILED: ' + failures.join('; ') : 'TWODEVICES OK');
  process.exit(failures.length ? 1 : 0);
};
setTimeout(() => done('ran out of time'), secs * 1000);

const one = device('device 1'), two = device('device 2');
if (!await until('an open party', () => party, 90000)) done('no open party was announced (start one and set it to Open)');
const body = () => ({ pid: party.pid });

// 1. device 1 joins
one.tell(party.host, 'party-join', body());
if (!await until('the party', () => listed(one.lastState), 15000)) done('device 1 was not let into the party');
log('device 1 is in the party');

// asks the host for the party again (a member coming back does this) and says whether we are still in it
const stillIn = async (after) => {
  await sleep(1500);
  one.lastState = null;
  one.tell(party.host, 'party-join', body());
  const got = await until('the party again', () => one.lastState, 12000);
  const ok = got && listed(one.lastState);
  log((ok ? 'STILL IN' : 'DROPPED') + ' after ' + after);
  if (!ok) failures.push('dropped after ' + after);
};

// 2. device 2 is not in the party and says so
two.tell(party.host, 'party-leave', { ...body(), stray: true });
await stillIn('the other device said "not in that party"');
two.tell(party.host, 'party-leave', body());
await stillIn('the other device said it the way 0.26.9 did');

// 3. to the whole room, under device 1's connection
two.room('party-leave', body(), { fromKey: one.key });
two.room('party-end', body(), { from: party.host });
await sleep(2000);
if (one.lastState === null) failures.push('no party');
await stillIn('"left the party" sent to the whole room');

// 4. device 1 really leaves
one.tell(party.host, 'party-leave', body());
await sleep(2500);
one.lastState = null;
two.lastState = null;
log('device 1 left: the host should now show "' + NAME + ' left the party" (once)');
done();
