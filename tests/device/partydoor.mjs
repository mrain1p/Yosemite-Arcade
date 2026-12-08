// A made-up person who was never invited knocks at an invite-only party (review 2026-12-08, TG-D1, TG-D2).
//
//   ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<file with a test token> node tests/device/partydoor.mjs [name] [seconds]
//
// Before you start it: on a real device, start a party and set it to Open. The script learns the party's id from
// its listing (sent privately to every connection, this one's too), then waits for the host to make it invite-only
// again (party-closed). Then it:
//   1. writes a line in the party's chat as someone not in it (the host's chat must not show it)
//   2. asks to join (party-join): the host must answer party-refused and never list it in a party-state
// The last line is "PARTYDOOR OK" or "PARTYDOOR FAILED: ...".
// ROMM_URL = the server's address (no trailing slash). ARCADE_TOKEN_FILE = a text file holding a RomM client token
// of a test account (only used to look the room up; never printed). No npm packages (Node 22+).
import fs from 'node:fs';
const NAME = process.argv[2] || 'Mallory';
const secs = +(process.argv[3] || 240);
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
const key = NAME + '#' + rid().slice(0, 6);
let players = {}, party = null, closed = false, refused = false, listed = false;
const failures = [];
const roomKinds = new Set();

const ws = new WebSocket(B.replace('http', 'ws') + '/netplay/socket.io/?EIO=4&transport=websocket');
const msg = (type, body) => ({ arcade: 1, id: rid(), type, from: NAME, fromKey: key, at: Date.now(), ...body });
const tell = (name, type, body) => {
  for (const p of Object.values(players)) {
    if ((p.player_name || '').toLowerCase() !== name.toLowerCase() || !p.socketId) continue;
    ws.send('42' + JSON.stringify(['webrtc-signal', { target: p.socketId, offer: { ...msg(type, body), to: [name] } }]));
  }
};
ws.onmessage = (e) => {
  const t = String(e.data);
  if (t === '2') { ws.send('3'); return; }
  if (t.startsWith('0')) { ws.send('40'); return; }
  if (t.startsWith('40')) {
    ws.send('421' + JSON.stringify(['join-room', { extra: { sessionid: best, userid: key, player_name: NAME }, password: pw }]));
    return;
  }
  if (t.startsWith('431')) {
    log('in the hangout as ' + NAME);
    ws.send('42' + JSON.stringify(['data-message', { ...msg('here', { ask: true, hidden: false, v: '99.0.0' }), to: '*' }]));
    return;
  }
  if (!t.startsWith('42')) return;
  const [ev, m] = JSON.parse(t.slice(2));
  if (ev === 'users-updated') { players = m || {}; return; }
  if (ev === 'data-message') { if (m && m.arcade === 1) roomKinds.add(m.type); return; }
  if (ev !== 'webrtc-signal' || !m.offer || m.offer.arcade !== 1) return;
  const o = m.offer;
  if (o.type === 'here') return;
  log('got ' + o.type + ' from ' + o.from);
  if (o.type === 'party-open' && !party) { party = { pid: o.pid, host: o.from }; log('open party found'); }
  if (o.type === 'party-closed' && party && o.pid === party.pid) closed = true;
  if (o.type === 'party-refused' && party && o.pid === party.pid) refused = true;
  if (o.type === 'party-state' && (o.members || []).some((n) => String(n).toLowerCase() === NAME.toLowerCase())) listed = true;
};

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const until = async (cond, ms) => { const end = Date.now() + ms; while (Date.now() < end) { if (cond()) return true; await sleep(200); } return false; };
const done = (why) => {
  if (why) failures.push(why);
  const leaked = [...roomKinds].filter((k) => k !== 'here');
  if (leaked.length) failures.push('kinds sent to the whole room: ' + leaked.join(', '));
  console.log(failures.length ? 'PARTYDOOR FAILED: ' + failures.join('; ') : 'PARTYDOOR OK');
  process.exit(failures.length ? 1 : 0);
};
setTimeout(() => done('ran out of time'), secs * 1000);

if (!await until(() => party, 120000)) done('no open party was announced (start one and set it to Open)');
log('now make the party invite-only on the host');
if (!await until(() => closed, 120000)) done('the party was not made invite-only');
log('the party is invite-only');
tell(party.host, 'party-chat', { pid: party.pid, text: 'a line from someone not in the party' });
log('wrote in its chat: the host must not show "a line from someone not in the party"');
await sleep(1000);
tell(party.host, 'party-join', { pid: party.pid });
if (!await until(() => refused, 10000)) failures.push('no party-refused');
else log('the host said no');
await sleep(3000);
if (listed) failures.push('the host listed us in the party');
done();
