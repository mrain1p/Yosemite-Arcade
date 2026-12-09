// Are messages private? Sits in the hangout (the RomM netplay room Yosemite Arcade uses for messages and
// parties) as a silent extra member and prints everything that reaches it. Messages, replies, party invites
// and party chat are addressed to named people, so none of them should show up here; only the things meant
// for everyone should: through the room (to "*") only a newcomer's first "here", and sent privately to each
// connection (to the listener) "here" beacons, party-open, party-closed and game-over (docs/architecture.md,
// rule 11). Any of those to "*" other than a first "here" is a leak too.
//
//   ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<file with a test token> node tests/device/listener.mjs [seconds]
//
// ROMM_URL = the server's address (no trailing slash). ARCADE_TOKEN_FILE = path to a text file holding a RomM
// client token of a test account (only used to look the room up; the token is never printed). Default 120 s.
// No npm packages (Node 22+). The room name below must match Hangout.NAME in the app.
//
// A healthy run prints "joined the hangout", "users-updated: <names>" as devices come and go, a device's
// "here" to the listener about once a minute (its beacon, private), and one to "*" when it first comes. Anything like
// "BROADCAST msg ..." or "EVENT webrtc-signal ..." while two other devices message each other = a leak.
// "no hangout open" = no signed-in device has opened the room yet (it needs one with the website sign-in).
// It proves what a third member receives, not what the two devices show on screen.
import fs from 'node:fs';
const secs = +(process.argv[2] || 120);
const ROOM = 'Yosemite Arcade hangout · ';
const B = (process.env.ROMM_URL || '').replace(/\/+$/, '');
const tokenFile = process.env.ARCADE_TOKEN_FILE;
if (!B || !tokenFile) { console.error('set ROMM_URL (server address) and ARCADE_TOKEN_FILE (file with a test token)'); process.exit(2); }
const token = fs.readFileSync(tokenFile, 'utf8').trim();
const H = { Authorization: 'Bearer ' + token };
const first = await (await fetch(B + '/api/roms?limit=1&order_by=id&order_dir=asc', { headers: H })).json();
const gid = (first.items || first)[0].id;
const list = await (await fetch(B + '/api/netplay/list?game_id=' + gid, { headers: H })).json();
let best = null, pw = null;
for (const [id, r] of Object.entries(list)) {
  const n = r.room_name || '';
  if (n.startsWith(ROOM) && (!best || id < best)) { best = id; pw = n.slice(ROOM.length); }
}
if (!best) { console.log('no hangout open'); process.exit(1); }
const ws = new WebSocket(B.replace('http', 'ws') + '/netplay/socket.io/?EIO=4&transport=websocket');
const t0 = Date.now();
const log = (s) => console.log(((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's ' + s);
ws.onmessage = (e) => {
  const t = String(e.data);
  if (t === '2') { ws.send('3'); return; }
  if (t.startsWith('0')) { ws.send('40'); return; }
  if (t.startsWith('40')) {
    ws.send('421' + JSON.stringify(['join-room', { extra: { sessionid: best, userid: 'listener#' + Math.random().toString(36).slice(2, 8), player_name: 'listener' }, password: pw }]));
    return;
  }
  if (t.startsWith('431')) { log('joined the hangout'); return; }
  if (t.startsWith('42')) {
    const [ev, d] = JSON.parse(t.slice(2));
    if (ev === 'users-updated') { log('users-updated: ' + Object.values(d || {}).map(p => p.player_name).join(', ')); return; }
    if (ev === 'data-message') { log('BROADCAST ' + (d.type || '?') + ' from ' + d.from + ' to ' + JSON.stringify(d.to) + ' ' + JSON.stringify(d).slice(0, 220)); return; }
    log('EVENT ' + ev + ' ' + JSON.stringify(d).slice(0, 200));
  }
};
setTimeout(() => { ws.close(); process.exit(0); }, secs * 1000);
