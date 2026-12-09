// The hangout (the RomM netplay room Yosemite Arcade uses for messages and parties) as a test member sees it: the
// server from the environment, the open room, and a socket that joins it under a name. Shared by listener.mjs,
// fakeold.mjs and twodevices.mjs. No npm packages (Node 22+).
import fs from 'node:fs';

/** The start of the room's name; the rest is its password. Must match Hangout.NAME in the app. */
export const ROOM = 'Yosemite Arcade hangout · ';

/**
 * ROMM_URL (the server's address, no trailing slash) and ARCADE_TOKEN_FILE (a text file holding a RomM client token
 * of a test account; only used to look the room up, never printed). Exits with the usage when one is missing.
 */
export function server() {
  const base = (process.env.ROMM_URL || '').replace(/\/+$/, '');
  const tokenFile = process.env.ARCADE_TOKEN_FILE;
  if (!base || !tokenFile) { console.error('set ROMM_URL (server address) and ARCADE_TOKEN_FILE (file with a test token)'); process.exit(2); }
  return { base, headers: { Authorization: 'Bearer ' + fs.readFileSync(tokenFile, 'utf8').trim() } };
}

/** The open hangout as { id, password }: the room with the lowest id whose name starts with ROOM. null: none open. */
export async function findHangout({ base, headers }) {
  const first = await (await fetch(base + '/api/roms?limit=1&order_by=id&order_dir=asc', { headers })).json();
  const gid = (first.items || first)[0].id;
  const list = await (await fetch(base + '/api/netplay/list?game_id=' + gid, { headers })).json();
  let best = null, password = null;
  for (const [id, r] of Object.entries(list)) {
    const n = r.room_name || '';
    if (n.startsWith(ROOM) && (!best || id < best)) { best = id; password = n.slice(ROOM.length); }
  }
  return best ? { id: best, password } : null;
}

/**
 * Opens a socket to the room and joins it as `name` with the connection key `key`. Answers the server's pings.
 * onJoined(ws) once in; onEvent(event, data, ws) for every event after that. Returns the socket.
 */
export function joinHangout(base, room, name, key, { onJoined = () => {}, onEvent = () => {} } = {}) {
  const ws = new WebSocket(base.replace('http', 'ws') + '/netplay/socket.io/?EIO=4&transport=websocket');
  ws.onmessage = (e) => {
    const t = String(e.data);
    if (t === '2') { ws.send('3'); return; }
    if (t.startsWith('0')) { ws.send('40'); return; }
    if (t.startsWith('40')) {
      ws.send('421' + JSON.stringify(['join-room', { extra: { sessionid: room.id, userid: key, player_name: name }, password: room.password }]));
      return;
    }
    if (t.startsWith('431')) { onJoined(ws); return; }
    if (t.startsWith('42')) { const [ev, d] = JSON.parse(t.slice(2)); onEvent(ev, d, ws); }
  };
  return ws;
}

/** A log line with the seconds since the script started. */
const t0 = Date.now();
export const log = (s) => console.log(((Date.now() - t0) / 1000).toFixed(1).padStart(6) + 's ' + s);

/** What a silent member prints for an event (listener.mjs, fakeold.mjs). */
export function logEvent(ev, d) {
  if (ev === 'users-updated') { log('users-updated: ' + Object.values(d || {}).map(p => p.player_name).join(', ')); return; }
  if (ev === 'data-message') { log('BROADCAST ' + (d.type || '?') + ' from ' + d.from + ' to ' + JSON.stringify(d.to) + ' ' + JSON.stringify(d).slice(0, 220)); return; }
  log('EVENT ' + ev + ' ' + JSON.stringify(d).slice(0, 200));
}
