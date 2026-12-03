// Stream test kit: sample the Selkies player frame inside Yosemite Arcade's WebView once a second for N seconds
// while a stream runs, then print a summary (fps, frames not shown, video bitrate, audio queue/drops/
// underruns, AudioContext latency). Same setup as cdp.mjs (debug mode on, DevTools socket on 9222).
//   node tests/device/streamstats.mjs 60 > run.json
// Pair with, on the PC at the same time:
//   adb logcat -c; ...; adb logcat -d | findstr /c:"PushPullFIFO"      (audio underflows in Chromium)
//   adb shell dumpsys meminfo com.yosemite.arcade                      (app memory)
// Prints one JSON line per second to stdout, the summary to stderr.
const secs = Number(process.argv[2] || 30), port = Number(process.argv[3] || 9222);
const targets = await (await fetch(`http://localhost:${port}/json`)).json();
const page = targets.find(t => t.type === 'page' && !t.url.startsWith('about:')) || targets[0];
// With site isolation the player frame is its own target; without it, it is a context in the page.
const frameTarget = targets.find(t => /\/streaming\/stream\//.test(t.url));
const ws = new WebSocket((frameTarget || page).webSocketDebuggerUrl);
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
// Find the player frame among same-process frames by asking each default context.
let playerCtx = null;
for (const c of contexts.filter(c => c.auxData?.isDefault)) {
  const r = await send('Runtime.evaluate', { expression: "location.pathname.indexOf('/streaming/stream/')>=0 && typeof window.fps!=='undefined'", contextId: c.id, returnByValue: true });
  if (r.result?.value === true) { playerCtx = c.id; break; }
}
if (!playerCtx) { console.error('No Selkies player frame found: is a stream running?'); process.exit(1); }

const probe = `(() => {
  const a = window.__arcadeAudio || {}, ac = window.__arcadeAudioCtx, s = window.stream_stats || {};
  return { t: Date.now(), fps: window.fps, chunks: window.videoChunksReceived,
    aBufMs: window.currentAudioBufferDuration, aBuf: window.currentAudioBufferSize,
    aUnder: window.currentAudioUnderrunSamples, aDrop: window.currentAudioDropped, aWDrop: window.currentAudioWorkletDropped,
    arcIn: a.arcIn, arcOut: a.arcOut, arcTarget: a.arcTarget,
    baseLat: ac && ac.baseLatency, outLat: ac && ac.outputLatency, ctxRate: ac && ac.sampleRate,
    client: window.stream_client, latest: s.latest, heapMB: performance.memory ? Math.round(performance.memory.usedJSHeapSize / 1048576) : null };
})()`;
const rows = [];
for (let i = 0; i <= secs; i++) {
  const r = await send('Runtime.evaluate', { expression: probe, contextId: playerCtx, returnByValue: true });
  const v = r.result?.value; if (v) { rows.push(v); console.log(JSON.stringify(v)); }
  await new Promise(r => setTimeout(r, 1000));
}
const first = rows[0], last = rows[rows.length - 1], dur = (last.t - first.t) / 1000;
const nums = k => rows.map(r => r[k]).filter(x => typeof x === 'number');
const stat = a => a.length ? { min: Math.min(...a), avg: +(a.reduce((x, y) => x + y, 0) / a.length).toFixed(1), max: Math.max(...a) } : null;
const d = k => (typeof last[k] === 'number' && typeof first[k] === 'number') ? last[k] - first[k] : null;
console.error(JSON.stringify({
  seconds: dur, fps: stat(nums('fps')), videoChunksPerSec: d('chunks') !== null ? +(d('chunks') / dur).toFixed(1) : null,
  audioQueueMs: stat(nums('aBufMs')), audioQueuePackets: stat(nums('aBuf')),
  audioDroppedPackets: d('aDrop'), audioWorkletDropped: d('aWDrop'), audioUnderrunSamples: d('aUnder'),
  audioInRate: d('arcIn') !== null ? Math.round(d('arcIn') / dur) : null, audioOutRate: d('arcOut') !== null ? Math.round(d('arcOut') / dur) : null,
  ctxBaseLatencyMs: last.baseLat != null ? Math.round(last.baseLat * 1000) : null,
  ctxOutputLatencyMs: stat(nums('outLat').map(x => Math.round(x * 1000))),
  client: last.client, lastServerSample: last.latest,
}, null, 1));
process.exit(0);
