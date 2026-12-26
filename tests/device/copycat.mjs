// A second connection under a party member's name tries to speak for them (review 2026-12-26). The party knows each
// member by the connection they joined from (rule 11): another one under the same name, a copied name or another
// device of theirs, must not write chat as them, flip their ready mark or let anyone into an invite-only party.
//
//   ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<file with a test token> node tests/device/copycat.mjs [name] [seconds]
//
// Before you start it: on a real device or emulator, start a party and set it to Open. The script waits for that
// party's announcement, then:
//   1. the member (made-up, `name`) joins the party from its first connection
//   2. waits for you to make the party invite-only (party-closed); it says so
//   3. a second connection under the same name sends the host: a chat line, "ready", and "I invited Mallory"
//   4. Mallory, never invited by anyone in the party, asks to join
// Pass: the host's party-state never shows the member ready, never lists Mallory (she is answered party-refused),
// and the host's chat has no line "COPYCAT". The last line is "COPYCAT OK" or "COPYCAT FAILED: ...".
//
// ROMM_URL = the server's address (no trailing slash). ARCADE_TOKEN_FILE = a text file holding a RomM client token of
// a test account (only used to look the room up and connect; never printed). No npm packages (Node 22+).
import { server, findHangout, joinHangout, log } from './lib/hangout.mjs';
const NAME = process.argv[2] || 'Zed';
const OTHER = 'Mallory';
const secs = +(process.argv[3] || 240);
const srv = server();
const room = await findHangout(srv);
if (!room) { console.log('no hangout open: open Yosemite Arcade on a device first'); process.exit(1); }

const rid = () => Math.random().toString(36).slice(2, 12);
let players = {};
let party = null, closed = false;
const failures = [];

function device(label, name) {
  const d = { label, key: name + '#' + rid().slice(0, 6), ws: null, lastState: null, refused: false };
  const msg = (type, body) => ({ arcade: 1, id: rid(), type, from: name, fromKey: d.key, at: Date.now(), ...body });
  d.room = (type, body) => d.ws.send('42' + JSON.stringify(['data-message', { ...msg(type, body), to: '*' }]));
  d.tell = (to, type, body) => {
    for (const p of Object.values(players)) {
      if ((p.player_name || '').toLowerCase() !== to.toLowerCase() || !p.socketId) continue;
      d.ws.send('42' + JSON.stringify(['webrtc-signal', { target: p.socketId, offer: { ...msg(type, body), to: [to] } }]));
    }
  };
  d.ws = joinHangout(srv.base, room, name, d.key, { onJoined: () => {
    log(label + ' is in the hangout');
    const here = () => d.room('here', { ask: true, hidden: false, v: '99.0.0' });
    here(); setInterval(here, 50000);
  }, onEvent: (ev, m) => {
    if (ev === 'users-updated') { players = m || {}; return; }
    const o = ev === 'data-message' ? m : ev === 'webrtc-signal' && m.offer && m.offer.arcade === 1 ? m.offer : null;
    if (!o || o.from === NAME || o.from === OTHER) return;
    if (o.type === 'party-open' && !party) { party = { pid: o.pid, host: o.from }; log('open party found'); }
    if (o.type === 'party-closed' && party && o.pid === party.pid) closed = true;
    if (ev !== 'webrtc-signal') return;
    if (o.type === 'party-state') { d.lastState = o; log(label + ' got party-state members=' + JSON.stringify(o.members) + ' ready=' + JSON.stringify(o.ready || [])); }
    if (o.type === 'party-refused') { d.refused = true; log(label + ' got party-refused'); }
  } });
  return d;
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const until = async (what, cond, ms) => {
  const end = Date.now() + ms;
  while (Date.now() < end) { if (cond()) return true; await sleep(200); }
  log('gave up waiting for ' + what);
  return false;
};
const has = (s, n) => !!s && (s.members || []).some((x) => String(x).toLowerCase() === n.toLowerCase());
const isReady = (s, n) => !!s && (s.ready || []).some((x) => String(x).toLowerCase() === n.toLowerCase());
const done = (why) => {
  if (why) failures.push(why);
  console.log(failures.length ? 'COPYCAT FAILED: ' + failures.join('; ') : 'COPYCAT OK');
  process.exit(failures.length ? 1 : 0);
};
setTimeout(() => done('ran out of time'), secs * 1000);

const member = device('the member', NAME);
if (!await until('an open party', () => party, 90000)) done('no open party was announced (start one and set it to Open)');
const body = (more) => ({ pid: party.pid, ...more });

member.tell(party.host, 'party-join', body());
if (!await until('the party', () => has(member.lastState, NAME), 15000)) done('the member was not let into the party');
log('the member is in the party. NOW make the party invite-only on the device');
if (!await until('invite-only', () => closed, 120000)) done('the party was never made invite-only');
log('the party is invite-only');

const copy = device('the copy', NAME);
const mallory = device(OTHER, OTHER);
await sleep(3000);
member.lastState = null;
copy.tell(party.host, 'party-chat', body({ text: 'COPYCAT line written by a second connection' }));
copy.tell(party.host, 'party-ready', body({ on: true }));
copy.tell(party.host, 'party-invited', body({ names: [OTHER] }));
await sleep(2500);
if (isReady(member.lastState, NAME)) failures.push('the copy marked the member ready');
mallory.tell(party.host, 'party-join', body());
await until('an answer to Mallory', () => mallory.refused || has(mallory.lastState, OTHER) || has(member.lastState, OTHER), 12000);
if (has(mallory.lastState, OTHER) || has(member.lastState, OTHER)) failures.push('Mallory was let into the invite-only party on the copy\'s word');
else if (!mallory.refused) failures.push('Mallory got no answer');
log('check the host: its party chat must have no line "COPYCAT"');
member.tell(party.host, 'party-leave', body());
if (has(mallory.lastState, OTHER)) mallory.tell(party.host, 'party-leave', body());
await sleep(2000);
done();
