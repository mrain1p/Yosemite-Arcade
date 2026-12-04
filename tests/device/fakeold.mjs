// A made-up person in the hangout (the RomM netplay room Yosemite Arcade uses for messages and parties).
// Joins under a name you choose and prints what it receives, like listener.mjs. With "old" as the last
// argument it also says "here" the way a version before 0.24.0 did (no version, no hidden flag), so the
// real devices list it as someone whose app is too old for private messages.
//
//   ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<file with a test token> node tests/device/fakeold.mjs <seconds> <name> [old]
//   ... node tests/device/fakeold.mjs 180 Oldie old
//
// ROMM_URL = the server's address (no trailing slash). ARCADE_TOKEN_FILE = path to a text file holding a RomM
// client token of a test account (only used to look the room up; the token is never printed).
// No npm packages (Node 22+). The room name below must match Hangout.NAME in the app.
//
// A healthy run prints "joined the hangout" and the same lines as listener.mjs. On a real device <name> then
// shows up among the people online; with "old", sending <name> a message or a party invite should be refused
// with "<name> needs a newer Yosemite Arcade (0.24.0 or later) to get messages", and this script should
// receive nothing addressed to it. It proves the sender's check, not what a real old version would show.
import fs from 'node:fs';
const secs = +(process.argv[2] || 120);
const NAME = process.argv[3] || 'listener';
const OLD = process.argv[4] === 'old';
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
    ws.send('421' + JSON.stringify(['join-room', { extra: { sessionid: best, userid: NAME + '#' + Math.random().toString(36).slice(2, 8), player_name: NAME }, password: pw }]));
    return;
  }
  if (t.startsWith('431')) {
    log('joined the hangout');
    if (OLD) {
      // the "here" note of a version before 0.24.0: no "v", no "hidden"
      const here = () => ws.send('42' + JSON.stringify(['data-message', { arcade: 1, id: Math.random().toString(36).slice(2, 12), type: 'here', from: NAME, fromKey: NAME + '#old', at: Date.now(), to: '*', ask: true }]));
      here(); setInterval(here, 50000);
    }
    return;
  }
  if (t.startsWith('42')) {
    const [ev, d] = JSON.parse(t.slice(2));
    if (ev === 'users-updated') { log('users-updated: ' + Object.values(d || {}).map(p => p.player_name).join(', ')); return; }
    if (ev === 'data-message') { log('BROADCAST ' + (d.type || '?') + ' from ' + d.from + ' to ' + JSON.stringify(d.to) + ' ' + JSON.stringify(d).slice(0, 220)); return; }
    log('EVENT ' + ev + ' ' + JSON.stringify(d).slice(0, 200));
  }
};
setTimeout(() => { ws.close(); process.exit(0); }, secs * 1000);
