// The party call's page (app/assets/call.html) when one side's hangout connection is replaced and its key changes,
// tried without a device: two pages, a pretend browser call between them, and every order the old and the new key can
// have against the other side's. After each change both sides must be in one call with each other again.
//   node tests/call/rekey.mjs [path to another call.html]
// The pretend call (Pc) stands for one thing a real one does: a call that was set up with one far end can't be
// taken over by a new one (its security keys differ), so an offer from a new call answered by an old one never
// connects. Seen on two emulators 2026-12-25: "connecting" every 30 s on the host, nothing on the member.
import fs from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const file = process.argv[2] || fileURLToPath(new URL('../../app/assets/call.html', import.meta.url));
const html = fs.readFileSync(file, 'utf8');
const script = html.slice(html.lastIndexOf('<script>') + 8, html.lastIndexOf('</script>'));
const relay = fs.readFileSync(fileURLToPath(new URL('../../app/assets/call_relay.js', import.meta.url)), 'utf8');

// ---- one clock for every page's timers -------------------------------------------------------------------
let now = 0, timerId = 0;
const timers = new Map();
// (signals hop between the pages on setImmediate: let them all land before the clock moves on)
const flush = async () => { for (let i = 0; i < 20; i++) await new Promise(r => setImmediate(r)); };
async function advance(ms) {
  const end = now + ms;
  for (;;) {
    await flush(); await flush();
    let next = null;
    for (const t of timers.values()) if (t.at <= end && (!next || t.at < next.at)) next = t;
    if (!next) break;
    timers.delete(next.id); now = next.at; next.fn();
  }
  now = end; await flush(); await flush();
}

// ---- the pretend browser call ----------------------------------------------------------------------------
const pcs = new Map();
let pcId = 0;
class Pc {
  constructor() { this.id = String(++pcId); this.connectionState = 'new'; this.far = null; this.local = null; this.remote = null; this.open = true; pcs.set(this.id, this); }
  get localDescription() { return this.local && { toJSON: () => this.local }; }
  get remoteDescription() { return this.remote; }
  addTransceiver() { }
  getTransceivers() { return []; }
  getReceivers() { return []; }
  async createOffer() { return { type: 'offer', sdp: this.id }; }
  async createAnswer() { return { type: 'answer', sdp: this.id }; }
  async setLocalDescription(d) { this.local = d; this.meet(); }
  async setRemoteDescription(d) { this.remote = d; if (this.far === null) this.far = d.sdp; this.meet(); }
  async addIceCandidate() { }
  state(s) { if (this.connectionState === s) return; this.connectionState = s; if (this.onconnectionstatechange) this.onconnectionstatechange(); }
  meet() {
    const o = pcs.get(this.far);
    if (!this.local || !this.remote || !o || !o.local || !o.remote) return;
    if (this.open && o.open && o.far === this.id && this.remote.sdp === o.id && o.remote.sdp === this.id) { this.state('connected'); o.state('connected'); }
  }
  close() {
    this.open = false; this.connectionState = 'closed';
    const o = pcs.get(this.far);
    // the far end notices about 20 s later
    if (o && o.open && o.far === this.id) { const id = ++timerId; timers.set(id, { id, at: now + 20000, fn: () => { if (o.open) o.state('failed'); } }); }
  }
}

// ---- a device: the page, and the little the app does around it ---------------------------------------------
const devices = [];
function device(name, key) {
  const d = { name, key, log: [], known: new Set(), early: [] };
  const win = {
    ArcadeCall: {
      log: s => d.log.push(s), tiles() { }, people() { },
      send(to, json) {
        const from = d.key, m = JSON.parse(json);
        if (process.env.REKEY_LOG) d.log.push('-> ' + to + ' ' + m.kind + (m.d ? ' ' + m.d.type : ''));
        setImmediate(() => { const t = devices.find(x => x.key === to); if (t) t.signal(from, d.name, m); });
      },
    },
    RTCPeerConnection: Pc,
    document: { querySelectorAll: () => [], getElementById: () => null, documentElement: { style: {} }, body: { classList: { toggle() { } } } },
    setTimeout: (fn, ms) => { const id = ++timerId; timers.set(id, { id, at: now + (ms || 0), fn }); return id; },
    clearTimeout: id => timers.delete(id),
    setInterval: () => 0, clearInterval() { },
    MutationObserver: class { observe() { } },
    Date, JSON, Object, String, Math, Promise, console,
  };
  win.window = win;
  vm.createContext(win);
  vm.runInContext(relay, win);
  vm.runInContext(script, win);
  d.win = win;
  // the app: a signal from a key whose "my call is on" hasn't come yet waits for it (PartyCall's early)
  d.signal = (from, fromName, m) => { if (d.known.has(from)) win.callSignal(from, fromName, m); else d.early.push([from, fromName, m]); };
  d.peers = () => {
    const others = devices.filter(x => x !== d);
    d.known = new Set(others.map(x => x.key));
    win.callConfig({ me: d.key, ice: [] });
    win.callPeers(others.map(x => ({ key: x.key, name: x.name })));
    const w = d.early; d.early = [];
    w.forEach(([f, n, m]) => d.signal(f, n, m));
  };
  d.state = other => vm.runInContext('(function (k) { var o = peers[k]; return o ? o.pc.connectionState + (o.offerer ? " (offers)" : " (answers)") : "no call"; })', win)(other.key);
  d.pc = other => vm.runInContext('(function (k) { var o = peers[k]; return o ? o.pc : null; })', win)(other.key);
  devices.push(d);
  return d;
}

// ---- every order of the keys -------------------------------------------------------------------------------
const cases = [['a', 'b'], ['a', 'z'], ['z', 'a'], ['y', 'z']]; // the member's old and new key; the host's is 'm'
const out = [];
let bad = 0;
for (const [k0, k1] of cases) {
  devices.length = 0; pcs.clear(); timers.clear();
  const host = device('Host', 'm'), member = device('Member', k0);
  host.peers(); member.peers();
  await advance(1000);
  const first = host.state(member) + ' / ' + member.state(host);
  // the member's hangout connection is replaced: it has a new key, says so, and the host hears it a moment later
  member.key = k1;
  member.peers();
  await advance(300);
  host.peers();
  await advance(45000);
  const h = host.pc(member), m = member.pc(host);
  const ok = !!h && !!m && h.connectionState === 'connected' && m.connectionState === 'connected' && h.far === m.id && m.far === h.id;
  if (!ok || !first.startsWith('connected')) bad++;
  if (process.env.REKEY_LOG) console.error(k0, k1, 'host:', host.log, 'member:', member.log);
  out.push({ keys: k0 + ' -> ' + k1, before: first, after: host.state(member) + ' / ' + member.state(host), together: ok });
}
console.log(JSON.stringify(out, null, 1));
if (bad) { console.error(bad + ' of ' + cases.length + ' key orders did not end in one call'); process.exit(1); }
