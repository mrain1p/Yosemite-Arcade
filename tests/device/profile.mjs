// Profile the page in Yosemite Arcade's WebView for N seconds: where JavaScript time goes (by script),
// plus the browser's own task/layout/style/paint totals. Drive the TV (adb keys) while it runs.
//   node tests/device/profile.mjs 15
const secs = Number(process.argv[2] || 15);
const targets = await (await fetch('http://localhost:9222/json')).json();
const page = targets.find(t => t.type === 'page' && !t.url.startsWith('about:')) || targets[0];
const ws = new WebSocket(page.webSocketDebuggerUrl);
let id = 0; const pending = new Map();
const send = (method, params = {}) => new Promise(res => { const n = ++id; pending.set(n, res); ws.send(JSON.stringify({ id: n, method, params })); });
ws.onmessage = ev => { const m = JSON.parse(ev.data); if (m.id && pending.has(m.id)) { pending.get(m.id)(m.result || m); pending.delete(m.id); } };
await new Promise(r => { ws.onopen = r; });
console.log('page:', page.url);
await send('Performance.enable');
const m0 = (await send('Performance.getMetrics')).metrics;
await send('Profiler.enable');
await send('Profiler.setSamplingInterval', { interval: 500 });
await send('Profiler.start');
await new Promise(r => setTimeout(r, secs * 1000));
const { profile } = await send('Profiler.stop');
const m1 = (await send('Performance.getMetrics')).metrics;
const get = (ms, n) => (ms.find(x => x.name === n) || {}).value || 0;
for (const n of ['TaskDuration', 'ScriptDuration', 'LayoutDuration', 'RecalcStyleDuration', 'LayoutCount', 'RecalcStyleCount', 'JSHeapUsedSize', 'Nodes']) {
  const d = n.endsWith('Size') || n === 'Nodes' ? get(m1, n) : get(m1, n) - get(m0, n);
  console.log(n.padEnd(20), n.endsWith('Duration') ? (d * 1000).toFixed(0) + ' ms' : Math.round(n.endsWith('Size') ? d / 1048576 : d) + (n.endsWith('Size') ? ' MB' : ''));
}
// self time by script and by function
const dt = {}; const byNode = new Map(profile.nodes.map(n => [n.id, n]));
const total = profile.timeDeltas.reduce((a, b) => a + b, 0);
const self = new Map();
profile.samples.forEach((s, i) => self.set(s, (self.get(s) || 0) + (profile.timeDeltas[i] || 0)));
const byUrl = {}, byFn = {};
for (const [nid, t] of self) {
  const n = byNode.get(nid); const cf = n.callFrame;
  const url = (cf.url || '(' + cf.functionName + ')').replace(/^https?:\/\/[^/]+/, '').slice(0, 70) || '(native)';
  byUrl[url] = (byUrl[url] || 0) + t;
  const fn = (cf.functionName || '(anon)') + ' ' + url.split('/').pop() + ':' + cf.lineNumber;
  byFn[fn] = (byFn[fn] || 0) + t;
}
const top = (o, k) => Object.entries(o).sort((a, b) => b[1] - a[1]).slice(0, k);
console.log('\nsampled', (total / 1000).toFixed(0), 'ms; self time by script:');
for (const [u, t] of top(byUrl, 14)) console.log(((t / 1000).toFixed(0) + ' ms').padStart(9), (100 * t / total).toFixed(1).padStart(5) + '%', u);
console.log('\ntop functions:');
for (const [f, t] of top(byFn, 14)) console.log(((t / 1000).toFixed(0) + ' ms').padStart(9), f);
process.exit(0);
