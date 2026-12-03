// What changed in RomM since Yosemite Arcade last looked? Compares RomM's API (the parts the native player and
// screens use), the stream config's capability fields and RomM's version against a saved snapshot, and
// lists what's new, changed or gone. Run after each RomM update.
//
//   node tests/device/romm-drift.mjs http://<romm-address>            compare with tests/device/romm-drift.json
//   node tests/device/romm-drift.mjs http://<romm-address> --update   save the current state as the snapshot
//
// The stream config needs a RomM sign-in: it's read through the app's signed-in page when the app's
// DevTools socket is forwarded to localhost:9222 (loop.ps1 connect, debug mode on); otherwise skipped.
// The stream server's own settings are checked by the app on each native stream (event log:
// "Stream server settings changed").
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const args = process.argv.slice(2);
const base = (args.find(a => !a.startsWith('--')) || process.env.ROMM_URL || '').replace(/\/+$/, '');
const update = args.includes('--update');
if (!base) { console.error('usage: node tests/device/romm-drift.mjs <romm url> [--update]'); process.exit(2); }
const snapFile = fileURLToPath(new URL('./romm-drift.json', import.meta.url));

// API areas Yosemite Arcade uses or will use (native player + native screens)
const AREAS = /^\/api\/(streaming|roms|platforms|collections|states|saves|memory-cards|search|users\/me|auth\/device|heartbeat|recommendations|play-sessions)/;

const api = await (await fetch(base + '/openapi.json')).json();
const hb = await (await fetch(base + '/api/heartbeat')).json();
const schemas = api.components?.schemas || {};
const refName = r => r && r.$ref ? r.$ref.split('/').pop() : null;
const fields = name => Object.keys(schemas[name]?.properties || {}).sort();

const endpoints = {};
for (const [path, ops] of Object.entries(api.paths)) {
  if (!AREAS.test(path)) continue;
  for (const [method, op] of Object.entries(ops)) {
    const body = refName(op.requestBody?.content?.['application/json']?.schema);
    const okResp = Object.entries(op.responses || {}).find(([c]) => c.startsWith('2'))?.[1];
    const resp = refName(okResp?.content?.['application/json']?.schema);
    endpoints[method.toUpperCase() + ' ' + path] = {
      query: (op.parameters || []).filter(p => p.in === 'query').map(p => p.name).sort(),
      body: body ? fields(body) : [],
      response: resp ? fields(resp) : [],
      codes: Object.keys(op.responses || {}).sort(),
    };
  }
}

// stream config capabilities, through the app's page (field names only: no addresses saved)
let streamConfig = null;
try {
  const targets = await (await fetch('http://localhost:9222/json', { signal: AbortSignal.timeout(1500) })).json();
  const page = targets.find(t => t.type === 'page');
  if (page) {
    const ws = new WebSocket(page.webSocketDebuggerUrl);
    await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
    const expr = `(async()=>{const c=await (await fetch('/api/streaming/config')).json();const keys=new Set(),cap=new Set(),plat=[];
      for(const x of c.containers||[]){Object.keys(x).forEach(k=>keys.add(k));Object.keys(x.capabilities||{}).forEach(k=>cap.add(k));plat.push(x.platform)}
      return JSON.stringify({containerFields:[...keys].sort(),capabilities:[...cap].sort(),platforms:plat.sort(),top:Object.keys(c).sort()})})()`;
    const reply = await new Promise(res => {
      ws.onmessage = e => { const m = JSON.parse(e.data); if (m.id === 1) res(m.result?.result?.value); };
      ws.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression: expr, awaitPromise: true, returnByValue: true } }));
      setTimeout(() => res(null), 8000);
    });
    ws.close();
    if (reply) streamConfig = JSON.parse(reply);
  }
} catch { /* no app page: skipped */ }

const now = { rommVersion: hb.SYSTEM?.VERSION, endpoints, streamConfig };

if (update || !existsSync(snapFile)) {
  const old = existsSync(snapFile) ? JSON.parse(readFileSync(snapFile, 'utf8')) : null;
  if (!streamConfig && old?.streamConfig) now.streamConfig = old.streamConfig; // keep what we can't read now
  writeFileSync(snapFile, JSON.stringify({ savedAt: new Date().toISOString().slice(0, 10), ...now }, null, 1) + '\n');
  console.log(`Saved snapshot: RomM ${now.rommVersion}, ${Object.keys(endpoints).length} endpoints` +
    (now.streamConfig ? `, stream config (${now.streamConfig.platforms.length} systems)` : ', no stream config (app page not connected)'));
  process.exit(0);
}

const old = JSON.parse(readFileSync(snapFile, 'utf8'));
const out = [];
if (old.rommVersion !== now.rommVersion) out.push(`RomM version: ${old.rommVersion} -> ${now.rommVersion}`);
const diffList = (label, a = [], b = []) => {
  const add = b.filter(x => !a.includes(x)), gone = a.filter(x => !b.includes(x));
  if (add.length) out.push(`  ${label} new: ${add.join(', ')}`);
  if (gone.length) out.push(`  ${label} gone: ${gone.join(', ')}`);
};
for (const k of Object.keys(endpoints).filter(k => !old.endpoints[k]).sort()) out.push(`NEW endpoint ${k}`);
for (const k of Object.keys(old.endpoints).filter(k => !endpoints[k]).sort()) out.push(`GONE endpoint ${k}`);
for (const k of Object.keys(endpoints).filter(k => old.endpoints[k]).sort()) {
  const before = out.length;
  for (const part of ['query', 'body', 'response', 'codes']) diffList(part, old.endpoints[k][part], endpoints[k][part]);
  if (out.length > before) out.splice(before, 0, `CHANGED ${k}`);
}
if (streamConfig && old.streamConfig) {
  const before = out.length;
  for (const part of ['top', 'containerFields', 'capabilities', 'platforms']) diffList(part, old.streamConfig[part], streamConfig[part]);
  if (out.length > before) out.splice(before, 0, 'CHANGED stream config');
} else if (!streamConfig) out.push('(stream config not checked: app page not connected on localhost:9222)');

console.log(out.length ? out.join('\n') : `No changes since ${old.savedAt} (RomM ${now.rommVersion}).`);
console.log(out.some(l => !l.startsWith('(')) ? '\nCheck design/stream-parity.md; then save with --update.' : '');
