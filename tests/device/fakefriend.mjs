// A friend on another RomM server, played from a script: what Yosemite Arcade's Friends does (app/java/.../Friends.java),
// step by step against real servers, so one device can be tested against a scripted friend, and two scripts against
// each other. No npm packages (Node 22+). It never prints a token or a key.
//
//   ROMM_URL=<my server> ARCADE_TOKEN_FILE=<file with my test account's token> node tests/device/fakefriend.mjs <what>
//
//   host [--room <id> --password <pw> | --hangout]
//                    the link's maker: prints a friend link, does its side of adding when someone opens it, then
//                    stays as the owner of "its" room: checks a friend's key, says hello, hears messages and invites.
//   accept <link>    opens a friend link: the other side of adding, then stays in their room as a friend.
//   online           with the friend kept by an earlier accept or host: finds their room through their server (my
//                    key there), joins, shows the key, says hello. Then it takes the commands below.
//   say <text>       online, then one message (waits for its receipt), then leaves.
//   invite <link>    online, then a game's invite link as an invite, then leaves.
//   remove           tells them if they are on, deletes both keys, forgets the friend.
//   forget           no network talk with the friend: deletes both keys, my room's entry in RomM, and the state file.
//
// While host, accept and online run, they read commands from stdin, one a line:
//   say <text> · invite <link> · hello [game name] · remove · quit
//
// Kept between runs (the friend, the keys): FRIEND_STATE, a JSON file (default: fakefriend-<account>.json in the
// system's temp folder; it holds a key, so never inside the repo).
// FRIEND_DEVICE_ID: the device name RomM files my pairing under (default as the app makes it: one per friend for a
//                   link's maker, a new one each time for the one who opened a link).
// FRIEND_PUBLIC_URL: the address a friend is given for my server when it differs from ROMM_URL (the away address).
//
// What it can and cannot stand in for:
// - RomM opens a netplay room only for its website sign-in (a cookie), which a script has not. So "host" cannot open
//   a friends room of its own: it sits in a room someone else opened (--room/--password, or --hangout: the server's
//   hangout an app has open) and publishes that room with its own connection in its RomM settings, exactly as the
//   app publishes its own room. Everything said is private between two connections, so the room's other members
//   hear nothing. What this leaves unproved: the app opening its own room as an ordinary account, and that room's
//   password changing after Remove.
// - accept, online, say, invite and remove need no room of their own: against a real app with a website sign-in they
//   are a complete friend.
// - It is one device of one account: it keeps one friend.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import readline from 'node:readline';
import { ROOM as HANGOUT, findHangout, log } from './lib/hangout.mjs';

const MARK = 'arcadeFriend', SETTING = 'arcade_friends', PATH = '/arcade-tv/friend.html';
const base = (process.env.ROMM_URL || '').replace(/\/+$/, '');
const tokenFile = process.env.ARCADE_TOKEN_FILE;
const [what, ...rest] = process.argv.slice(2);
if (!base || !tokenFile || !what) {
  console.error('set ROMM_URL and ARCADE_TOKEN_FILE; then: host [--room id --password pw | --hangout] | accept <link> | online | say <text> | invite <link> | remove | forget');
  process.exit(2);
}
const mine = { Authorization: 'Bearer ' + fs.readFileSync(tokenFile, 'utf8').trim() };
const pub = (process.env.FRIEND_PUBLIC_URL || base).replace(/\/+$/, '');
const word = (n) => { const abc = 'abcdefghijkmnpqrstuvwxyz23456789'; let s = ''; for (const b of crypto.randomBytes(n)) s += abc[b % abc.length]; return s; };
const mac = (secret, words) => crypto.createHmac('sha256', secret).update(words, 'utf8').digest('hex');
const same = (a, b) => typeof a === 'string' && typeof b === 'string' && a.length > 0 && a.length === b.length && crypto.timingSafeEqual(Buffer.from(a), Buffer.from(b));
const host = (b) => new URL(b).host;
const sleep = (ms) => new Promise(r => setTimeout(r, ms));

// ---- RomM calls ------------------------------------------------------------------------------------------------

/** One call with my own sign-in, to my own server only. */
async function own(method, p, body, form) {
  const h = { ...mine };
  let b;
  if (form) b = new URLSearchParams(form); else if (body !== undefined) { h['Content-Type'] = 'application/json'; b = JSON.stringify(body); }
  const r = await fetch(base + p, { method, headers: h, body: b, redirect: 'manual' });
  let j = null;
  try { j = await r.json(); } catch { }
  return { code: r.status, json: j };
}

/** One call to a friend's server: their origin, an /api/ path, the key as its only sign-in (none to collect a pairing). */
async function friend(origin, key, method, p, body) {
  if (new URL(origin).origin !== origin || !p.startsWith('/api/')) throw new Error('not a friend\'s address');
  const h = {};
  if (key) h.Authorization = 'Bearer ' + key;
  if (body !== undefined) h['Content-Type'] = 'application/json';
  const r = await fetch(origin + p, { method, headers: h, body: body === undefined ? undefined : JSON.stringify(body), redirect: 'manual' });
  let j = null;
  try { j = await r.json(); } catch { }
  return { code: r.status, json: j };
}

async function me() {
  const r = await own('GET', '/api/users/me');
  if (r.code !== 200) { console.error('my server refused my token (' + r.code + ')'); process.exit(1); }
  return r.json;
}

/** A profile-only key on my own account, approved by me with me.read alone: { code, dev }. */
async function pair(label, fresh) {
  const i = await own('POST', '/api/auth/device/init', { client_device_identifier: process.env.FRIEND_DEVICE_ID || 'arcade-friend-' + (fresh ? word(16) : crypto.createHash('sha256').update(label.toLowerCase()).digest('hex').slice(0, 16)), name: 'Yosemite Arcade friend: ' + label,
    client: 'yosemite-arcade-friend', platform: 'friend', client_version: 'fakefriend', requested_scopes: ['me.read'] });
  if (i.code < 200 || i.code > 299 || !i.json?.user_code) throw new Error('my server made no pairing (' + i.code + ')');
  const p = await own('GET', '/api/auth/device/pending/' + i.json.user_code);
  if (!(p.json?.allowed_scopes || []).includes('me.read')) throw new Error('my sign-in can\'t give the profile-only key (' + p.code + ')');
  const a = await own('POST', '/api/auth/device/approve', { user_code: i.json.user_code, approved_scopes: ['me.read'] });
  if (a.code < 200 || a.code > 299 || !a.json?.device_id) throw new Error('my server didn\'t approve the pairing (' + a.code + ')');
  return { code: i.json.device_code, dev: a.json.device_id };
}

/** Their key for me, collected at their server; the name is the one their RomM gives for it. */
async function collect(origin, code) {
  const t = await friend(origin, null, 'POST', '/api/auth/device/token', { device_code: code });
  if (t.code < 200 || t.code > 299 || !t.json?.access_token) throw new Error('their server gave no key (' + t.code + ')');
  const u = await friend(origin, t.json.access_token, 'GET', '/api/users/me');
  if (u.code !== 200 || !u.json?.username) throw new Error('their key doesn\'t read their profile (' + u.code + ')');
  log('their key: scopes ' + JSON.stringify(t.json.scopes) + ', reads the profile of "' + u.json.username + '"');
  return { key: t.json.access_token, id: t.json.id, name: u.json.username };
}

/** What the key I hold may and may not do on the friend's server (the proof that it is profile-only). */
async function probe(f) {
  const out = [];
  for (const p of ['/api/users/me', '/api/roms?limit=1', '/api/platforms', '/api/users', '/api/netplay/list?game_id=1', '/api/client-tokens'])
    out.push(p.replace('/api/', '') + ' ' + (await friend(f.base, f.key, 'GET', p)).code);
  log('my key on ' + host(f.base) + ': ' + out.join(' · '));
}

async function dropMine(f) { // my key on their server deletes itself
  if (!f?.key) return;
  let id = f.mine;
  if (!id) id = (await friend(f.base, f.key, 'GET', '/api/client-tokens')).json?.[0]?.id;
  const r = id ? await friend(f.base, f.key, 'DELETE', '/api/client-tokens/' + id) : { code: 0 };
  const after = await friend(f.base, f.key, 'GET', '/api/users/me');
  log('my key on ' + host(f.base) + ': delete ' + r.code + ', then it reads ' + after.code);
}

async function dropTheirs(f) { // their key on my server, with my own sign-in
  if (!f?.dev) return;
  const list = (await own('GET', '/api/client-tokens')).json || [];
  for (const t of list) if (t.device_id === f.dev) log('their key on my server: delete ' + (await own('DELETE', '/api/client-tokens/' + t.id)).code);
  log('its device row on my server: delete ' + (await own('DELETE', '/api/devices/' + f.dev)).code + ' (RomM lets only some sign-ins)');
}

/** Writes (room) or takes out (null) my room in my own RomM settings: read, change our one key, write. */
async function publish(room) {
  const u = await me();
  const ui = u.ui_settings || {};
  if (!room && !(SETTING in ui)) return;
  if (room) ui[SETTING] = { v: 1, room: room.id, pw: room.password, sid: room.sid, at: Date.now() }; else delete ui[SETTING];
  const r = await own('PUT', '/api/users/' + u.id, undefined, { ui_settings: JSON.stringify(ui) });
  log((room ? 'my room is written into' : 'my room is taken out of') + ' my RomM settings (' + r.code + ')');
}

// ---- kept between runs -------------------------------------------------------------------------------------------

let stateFile = process.env.FRIEND_STATE;
const state = () => { try { return JSON.parse(fs.readFileSync(stateFile, 'utf8')); } catch { return {}; } };
const keep = (s) => fs.writeFileSync(stateFile, JSON.stringify(s), { mode: 0o600 });

// ---- a connection to a netplay room ------------------------------------------------------------------------------

/** Joins a room without any sign-in. Resolves once in, with { sid, players, say(to, type, body), close() }. */
function join(origin, room, onSignal, onPlayers = () => {}) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(origin.replace(/^http/, 'ws') + '/netplay/socket.io/?EIO=4&transport=websocket');
    const key = 'f#' + word(10);
    const c = { sid: '', players: {}, ws,
      say(to, type, body = {}) { ws.send('42' + JSON.stringify(['webrtc-signal', { target: to, offer: { ...body, [MARK]: 1, type, id: body.id || word(12) } }])); },
      has(sid) { return Object.values(c.players).some(p => p.socketId === sid); },
      close() { try { ws.close(); } catch { } } };
    ws.onerror = () => reject(new Error('no connection to ' + host(origin)));
    ws.onclose = () => { if (c.onClosed) c.onClosed(); };
    ws.onmessage = (e) => {
      const t = String(e.data);
      if (t === '2') { ws.send('3'); return; }
      if (t.startsWith('0')) { ws.send('40'); return; }
      if (t.startsWith('40')) {
        try { c.sid = JSON.parse(t.slice(2)).sid || ''; } catch { }
        ws.send('421' + JSON.stringify(['join-room', { extra: { sessionid: room.id, userid: key, player_name: 'friend-' + word(6) }, password: room.password }]));
        return;
      }
      if (t.startsWith('431')) {
        const a = JSON.parse(t.slice(3));
        if (typeof a[0] === 'string') { reject(new Error('the room didn\'t let me in: ' + a[0])); return; }
        c.players = a[1] || {};
        const listed = c.players[key]?.socketId;
        if (listed && c.sid && listed !== c.sid) log('NOTE: RomM lists my connection under another id than it told me');
        if (listed) c.sid = listed;
        resolve(c);
        return;
      }
      if (!t.startsWith('42')) return;
      const [ev, d] = JSON.parse(t.slice(2));
      if (ev === 'users-updated') { c.players = d || {}; onPlayers(c); return; }
      if (ev === 'data-message' && d && d[MARK]) { log('WRONG: a friend message came to the whole room: ' + d.type); return; }
      if (ev !== 'webrtc-signal' || !d?.offer || d.offer[MARK] !== 1 || !d.sender) return;
      if (!c.has(d.sender)) return; // only a connection RomM lists in this room
      onSignal(d.sender, d.offer, c);
    };
  });
}

// ---- between friends -----------------------------------------------------------------------------------------------

const waiting = new Map(); // wid -> resolve
let see = { on: true };
let leave = async () => {}; // what is tidied before the script ends by itself (host: its room's entry in RomM)

/** A message from the connection that is proved to be my friend. */
function fromFriend(f, m, reply) {
  switch (m.type) {
    case 'hello': log('HELLO from ' + f.name + '@' + host(f.base) + ': ' + (m.on ? 'online' + (m.game ? ', playing ' + m.game : '') : 'appears offline')); break;
    case 'msg': log('MESSAGE from ' + f.name + ': "' + m.text + '"'); if (m.ack && m.wid) reply('got', { wid: m.wid }); break;
    case 'got': log('RECEIPT from ' + f.name + ' for ' + m.wid); waiting.get(m.wid)?.(); break;
    case 'invite': log('INVITE from ' + f.name + ': ' + (m.game || 'a game') + ' · ' + String(m.link).slice(0, 60) + '…'); break;
    case 'removed': log('REMOVED by ' + f.name + ': forgetting them'); forgetFriend(false).then(leave).then(() => process.exit(0)); break;
  }
}

async function forgetFriend(tell) {
  const s = state();
  if (!s.friend) { log('no friend kept'); return; }
  if (tell) await dropMine(s.friend);
  await dropTheirs(s.friend);
  delete s.friend;
  keep(s);
  log('the friend is off my list');
}

/** The commands typed while it runs. send(type, body): to the friend, through the connection there is. */
function commands(send, f, end) {
  const rl = readline.createInterface({ input: process.stdin });
  rl.on('line', async (line) => {
    const [c, ...r] = line.trim().split(' ');
    const arg = r.join(' ');
    if (c === 'say') {
      const wid = 'w-' + word(10);
      const got = new Promise(res => waiting.set(wid, res));
      if (!send('msg', { text: arg, wid, ack: true, wrote: Date.now() })) { log('not sent: no connection to the friend yet'); return; }
      log('said "' + arg + '"');
      await Promise.race([got.then(() => log('it arrived')), sleep(8000).then(() => { if (waiting.has(wid)) log('NO RECEIPT in 8 s'); })]);
      waiting.delete(wid);
    } else if (c === 'invite') { log(send('invite', { link: arg, game: 'Test game', console: 'gb' }) ? 'invited' : 'not sent: no connection to the friend yet'); }
    else if (c === 'hello') { see = arg === 'off' ? { on: false } : arg ? { on: true, game: arg } : { on: true }; send('hello', see); log('said hello: ' + JSON.stringify(see)); }
    else if (c === 'remove') { send('removed', {}); await sleep(500); await forgetFriend(true); await end(); }
    else if (c === 'quit') await end();
  });
  rl.on('close', () => { });
}

// ---- host: the link's maker, then the owner of "its" room ---------------------------------------------------------

async function hostIt() {
  const u = await me();
  let room;
  const flag = (n) => { const i = rest.indexOf(n); return i >= 0 ? rest[i + 1] : null; };
  if (flag('--room')) room = { id: flag('--room'), password: flag('--password') || '' };
  else {
    room = await findHangout({ base, headers: mine });
    if (!room) { console.error('no room to sit in: an app must have the hangout open (or give --room and --password)'); process.exit(1); }
    log('sitting in the server\'s hangout (an app opened it): a script can\'t open a room');
  }
  const secret = word(32), offer = mac(secret, 'id').slice(0, 12), madeAt = Date.now();
  let used = false, friendSid = '', gaveUp = false;
  const c = await join(base, room, async (from, m, c) => {
    const s = state();
    try {
      if (m.type === 'ask') {
        if (m.offer !== offer) return;
        const why = used ? 'used' : Date.now() - madeAt >= 600_000 ? 'expired' : '';
        log('asked "did you make this link?" by ' + from.slice(0, 6) + '…: ' + (why || 'yes, with proof'));
        c.say(from, 'owner', why ? { offer, why, proof: mac(secret, 'no|' + m.n + '|' + why + '|' + from + '|' + c.sid) } : { offer, proof: mac(secret, 'owner|' + m.n + '|' + from + '|' + c.sid) });
      } else if (m.type === 'add') {
        if (m.offer !== offer) return;
        if (used || Date.now() - madeAt >= 600_000) { c.say(from, 'refused', { offer, why: used ? 'used' : 'expired' }); log('refused: the link is ' + (used ? 'used' : 'expired')); return; }
        if (!same(m.mac, mac(secret, 'add|' + m.name + '|' + m.base + '|' + m.code + '|' + from + '|' + c.sid))) { log('IGNORED an add that isn\'t signed with the link\'s secret for this connection and mine'); return; }
        used = true;
        log('ADD from "' + m.name + '" of ' + host(m.base) + ', signed with the link\'s secret');
        const slow = Number(process.env.FRIEND_SLOW_MS || 0); // (a slow maker: the opener's patience, and its "left")
        if (slow) { log('waiting ' + slow / 1000 + ' s before answering (FRIEND_SLOW_MS)'); await new Promise(r => setTimeout(r, slow)); }
        if (gaveUp) { log('they gave up meanwhile: nothing is made'); return; }
        const got = await collect(m.base, m.code);
        const p = await pair(got.name + '@' + host(m.base));
        s.friend = { name: got.name, base: m.base, key: got.key, mine: got.id, dev: p.dev };
        keep(s);
        c.say(from, 'added', { offer, name: u.username, code: p.code, mac: mac(secret, 'added|' + u.username + '|' + p.code + '|' + from + '|' + c.sid) });
        log('ADDED: ' + got.name + '@' + host(m.base) + ' is my friend; answered with my own pairing code');
        await probe(s.friend);
        await publish({ ...room, sid: c.sid });
      } else if (m.type === 'left') {
        if (m.offer !== offer || !used || !same(m.mac, mac(secret, 'left|' + offer + '|' + from + '|' + c.sid))) { log('ignored a "left" that is not from the one who used my link'); return; }
        gaveUp = true;
        log('LEFT: the one who used my link gave up' + (s.friend ? ': ' + s.friend.name + ' is off my list again' : ''));
        if (s.friend) { delete s.friend; keep(s); }
      } else if (m.type === 'key') {
        const f = s.friend;
        const r = await fetch(base + '/api/users/me', { headers: { Authorization: 'Bearer ' + m.key }, redirect: 'manual' });
        const j = r.status === 200 ? await r.json() : null;
        if (!f || !j || j.id !== u.id || j.current_device_id !== f.dev) { c.say(from, 'nokey', {}); log('a key that is none of my friend\'s was shown (' + r.status + '): told so'); return; }
        friendSid = from;
        log('KEY checked with my own server: connection ' + from.slice(0, 6) + '… is ' + f.name + '@' + host(f.base));
        c.say(from, 'hello', see);
      } else if (from === friendSid && s.friend) fromFriend(s.friend, m, (t, b) => c.say(from, t, b));
      else log('ignored "' + m.type + '" from a connection that proved nothing');
    } catch (e) { log('FAILED: ' + e.message); if (m.type === 'add') c.say(from, 'refused', { offer, why: 'failed' }); }
  }, (c) => { if (friendSid && !c.has(friendSid)) { log('my friend\'s connection left'); friendSid = ''; } });
  const link = pub + PATH + '#n=' + encodeURIComponent(u.username) + '&r=' + room.id + '&p=' + room.password + '&k=' + secret + '&x=' + Math.floor((madeAt + 600_000) / 1000);
  log('I am ' + u.username + ' on ' + host(pub) + ', connection ' + c.sid.slice(0, 6) + '…');
  console.log('LINK ' + link);
  if (state().friend) await publish({ ...room, sid: c.sid }); // (a friend from an earlier run finds me at once)
  leave = () => publish(null);
  const end = async () => { await publish(null); c.close(); process.exit(0); };
  commands((t, b) => { if (!friendSid) return false; c.say(friendSid, t, b); return true; }, null, end);
  process.on('SIGINT', end);
}

// ---- accept: the one who opened a link ---------------------------------------------------------------------------

function readLink(text) {
  const m = /https?:\/\/[^\s<>"']+/.exec(text || '');
  if (!m) return null;
  const url = new URL(m[0]);
  if (url.pathname !== PATH) return null;
  const q = new URLSearchParams(url.hash.slice(1));
  return { base: url.origin, name: q.get('n'), room: { id: q.get('r'), password: q.get('p') }, secret: q.get('k'), expires: Number(q.get('x') || 0) * 1000 };
}

async function acceptIt() {
  const link = readLink(rest.join(' '));
  if (!link) { console.error('no friend link in that'); process.exit(2); }
  const u = await me();
  const offer = mac(link.secret, 'id').slice(0, 12), nonce = word(16);
  let owner = '', mineP = null, asked = new Set(), done = false;
  log('"Add ' + link.name + ' as a friend?" (' + host(link.base) + '): yes');
  const s = state();
  const c = await join(link.base, link.room, async (from, m, c) => {
    try {
      if (m.type === 'owner' && !owner && m.offer === offer) {
        if (m.why) { if (same(m.proof, mac(link.secret, 'no|' + nonce + '|' + m.why + '|' + c.sid + '|' + from))) { log('NOT ADDED: the link is ' + m.why); process.exit(1); } return; }
        if (!same(m.proof, mac(link.secret, 'owner|' + nonce + '|' + c.sid + '|' + from))) { log('ignored an "I made it" that isn\'t signed for this connection and mine'); return; }
        owner = from;
        log('the maker proved itself: connection ' + from.slice(0, 6) + '…');
        mineP = await pair(link.name + '@' + host(link.base), true); // (a device of its own: the link's name is only its sender's word)
        c.say(owner, 'add', { offer, name: u.username, base: pub, code: mineP.code, mac: mac(link.secret, 'add|' + u.username + '|' + pub + '|' + mineP.code + '|' + c.sid + '|' + owner) });
        log('sent my name, my server and a pairing code, signed');
      } else if (m.type === 'added' && from === owner && !done) {
        if (!same(m.mac, mac(link.secret, 'added|' + m.name + '|' + m.code + '|' + c.sid + '|' + from))) { log('ignored an "added" that isn\'t signed for this connection'); return; }
        const got = await collect(link.base, m.code);
        s.friend = { name: got.name, base: link.base, key: got.key, mine: got.id, dev: mineP.dev };
        keep(s);
        done = true;
        log('ADDED: ' + got.name + '@' + host(link.base) + ' is my friend');
        await probe(s.friend);
        c.say(owner, 'key', { key: got.key }); // the same connection stays, as a visit: show the key like any visitor
      } else if (m.type === 'refused' && from === owner) { log('NOT ADDED: ' + m.why); if (mineP) await dropTheirs({ dev: mineP.dev }); process.exit(1); }
      else if (m.type === 'nokey' && from === owner) log('the owner doesn\'t know my key');
      else if (done && from === owner) fromFriend(s.friend, m, (t, b) => c.say(owner, t, b));
    } catch (e) { log('FAILED: ' + e.message); if (mineP && !done) await dropTheirs({ dev: mineP.dev }); process.exit(1); }
  }, ask);
  function ask(c) {
    if (owner) return;
    let any = false;
    for (const p of Object.values(c.players)) {
      if (p.socketId === c.sid || asked.has(p.socketId)) continue;
      asked.add(p.socketId);
      any = true;
      c.say(p.socketId, 'ask', { offer, n: nonce });
    }
    if (any) log('asked ' + asked.size + ' connection(s) "did you make this link?"');
    else if (!asked.size) log('waiting: ' + link.name + '\'s Yosemite Arcade isn\'t there');
  }
  ask(c);
  const end = async () => { c.close(); process.exit(0); };
  commands((t, b) => { if (!done) return false; c.say(owner, t, b); return true; }, null, end);
  process.on('SIGINT', end);
}

// ---- online: a visit to the friend's room ------------------------------------------------------------------------

async function visit() {
  const f = state().friend;
  if (!f) { console.error('no friend kept: run accept or host first'); process.exit(1); }
  const p = await friend(f.base, f.key, 'GET', '/api/users/me');
  if (p.code === 401 || p.code === 403) { log('my key on their server no longer works (' + p.code + '): they removed me'); await forgetFriend(false); process.exit(0); }
  const at = p.json?.ui_settings?.[SETTING];
  if (p.code !== 200 || !at?.room) { log(f.name + ' is not on (their server ' + p.code + ', no room written)'); if (what === 'remove') return null; process.exit(3); }
  let greeted;
  const hello = new Promise(r => greeted = r);
  const c = await join(f.base, { id: at.room, password: at.pw }, (from, m, c) => {
    if (from !== at.sid) return; // only the room's owner is heard
    if (m.type === 'nokey') { log('the owner doesn\'t know my key: removed, or another device of theirs'); process.exit(4); }
    if (m.type === 'hello' && greeted) { c.say(at.sid, 'hello', see); greeted(); greeted = null; }
    fromFriend(f, m, (t, b) => c.say(at.sid, t, b));
  });
  if (!c.has(at.sid)) { log(f.name + '\'s room is there but its owner left'); c.close(); if (what === 'remove') return null; process.exit(3); }
  c.say(at.sid, 'key', { key: f.key });
  await Promise.race([hello, sleep(10_000).then(() => { if (greeted) { log('NO HELLO in 10 s'); process.exit(5); } })]);
  return { c, f, send: (t, b) => { c.say(at.sid, t, b); return true; } };
}

// ---- which -----------------------------------------------------------------------------------------------------------

const account = (await me()).username;
if (!stateFile) stateFile = path.join(os.tmpdir(), 'fakefriend-' + account.replace(/[^A-Za-z0-9_-]/g, '_') + '-' + host(base).replace(/[^A-Za-z0-9]/g, '_') + '.json');

if (what === 'host') await hostIt();
else if (what === 'accept') await acceptIt();
else if (what === 'online') { const v = await visit(); commands(v.send, v.f, async () => { v.c.close(); process.exit(0); }); }
else if (what === 'say') {
  const v = await visit(), wid = 'w-' + word(10);
  const got = new Promise(res => waiting.set(wid, res));
  v.send('msg', { text: rest.join(' '), wid, ack: true, wrote: Date.now() });
  log('said "' + rest.join(' ') + '"');
  await Promise.race([got.then(() => log('it arrived')), sleep(8000).then(() => log('NO RECEIPT in 8 s'))]);
  v.c.close(); process.exit(0);
} else if (what === 'invite') {
  const v = await visit();
  v.send('invite', { link: rest[0], game: rest.slice(1).join(' ') || 'Test game', console: 'gb' });
  log('invited');
  await sleep(500); v.c.close(); process.exit(0);
} else if (what === 'remove') {
  try { const v = await Promise.race([visit(), sleep(6000).then(() => null)]); if (v) { v.send('removed', {}); log('told them'); await sleep(500); v.c.close(); } } catch { }
  await forgetFriend(true);
  process.exit(0);
} else if (what === 'forget') {
  const s = state();
  if (s.friend) { await dropMine(s.friend); await dropTheirs(s.friend); }
  await publish(null);
  try { fs.unlinkSync(stateFile); } catch { }
  log('forgotten');
  await sleep(100);
  process.exit(0);
} else { console.error('unknown: ' + what); process.exit(2); }
