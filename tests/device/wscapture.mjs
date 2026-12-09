// Protocol capture: record what the Selkies web player sends and receives on its websocket for N seconds
// (text messages in full, binary messages counted by type with sizes). Reference for the native player.
// REFERENCE ONLY: the app no longer hands games to RomM's web player, so this describes a path the app doesn't take.
// It says nothing about the native player (that reports its own numbers in the event log and the stats overlay).
// Same setup as cdp.mjs (debug mode on, DevTools socket on 9222), while a stream runs.
//   node tests/device/wscapture.mjs 20 > capture.json
const secs = Number(process.argv[2] || 20), port = Number(process.argv[3] || 9222);
const targets = await (await fetch(`http://localhost:${port}/json`)).json();
const frameTarget = targets.find(t => /\/streaming\/stream\//.test(t.url));
const page = frameTarget || targets.find(t => t.type === 'page' && !t.url.startsWith('about:')) || targets[0];
const ws = new WebSocket(page.webSocketDebuggerUrl);
let id = 0; const pending = new Map(); const contexts = [];
const send = (method, params = {}) => new Promise(res => { const n = ++id; pending.set(n, res); ws.send(JSON.stringify({ id: n, method, params })); });
ws.onmessage = ev => {
  const m = JSON.parse(ev.data);
  if (m.id && pending.has(m.id)) { pending.get(m.id)(m.result || m); pending.delete(m.id); return; }
  if (m.method === 'Runtime.executionContextCreated') contexts.push(m.params.context);
};
await new Promise(r => { ws.onopen = r; });
await send('Runtime.enable');
await new Promise(r => setTimeout(r, 500));
let ctx = null;
for (const c of contexts.filter(c => c.auxData?.isDefault)) {
  const r = await send('Runtime.evaluate', { expression: "location.pathname.indexOf('/streaming/stream/')>=0 && !!window.selkiesTransport", contextId: c.id, returnByValue: true });
  if (r.result?.value === true) { ctx = c.id; break; }
}
if (!ctx) { console.error('No Selkies player frame with a transport: is a stream running?'); process.exit(1); }
const install = `(() => {
  const t = window.selkiesTransport, cap = window.__arcadeCap = { t0: performance.now(), sent: [], recv: [], bin: {} };
  const origSend = t.send.bind(t);
  t.send = d => { cap.sent.push([Math.round(performance.now() - cap.t0), typeof d === 'string' ? d.slice(0, 400) : '(binary ' + (d.byteLength || d.size) + ')']); return origSend(d); };
  t.addEventListener('message', e => {
    const d = e.data;
    if (typeof d === 'string') cap.recv.push([Math.round(performance.now() - cap.t0), d.slice(0, 600)]);
    else if (d && d.byteLength) {
      const u = new Uint8Array(d, 0, Math.min(12, d.byteLength)), k = '0x' + u[0].toString(16).padStart(2, '0');
      const b = cap.bin[k] || (cap.bin[k] = { n: 0, bytes: 0, max: 0, firstHeaders: [] });
      b.n++; b.bytes += d.byteLength; b.max = Math.max(b.max, d.byteLength);
      if (b.firstHeaders.length < 6) b.firstHeaders.push(Array.from(u).map(x => x.toString(16).padStart(2, '0')).join(' '));
    }
  });
  return 'installed';
})()`;
console.error((await send('Runtime.evaluate', { expression: install, contextId: ctx, returnByValue: true })).result?.value);
await new Promise(r => setTimeout(r, secs * 1000));
const r = await send('Runtime.evaluate', { expression: 'JSON.stringify(window.__arcadeCap)', contextId: ctx, returnByValue: true });
console.log(r.result?.value);
process.exit(0);
