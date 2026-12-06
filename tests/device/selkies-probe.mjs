// Selkies protocol probe: connect to a stream room like the native player will, log the handshake and frames.
// Claim a session first (RomM API), then:
//   node tests/device/selkies-probe.mjs <origin> <token> [seconds] [settingsJson]
//   node tests/device/selkies-probe.mjs https://romm.example.com <token> 10
// Prints every text message (first 300 chars), binary messages counted by type with first headers.
const [origin, token, secsArg, settingsArg] = process.argv.slice(2);
const secs = Number(secsArg || 10);
const b64url = s => Buffer.from(s).toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
// STATION=/streaming2 for the second seat (the session's host names it); default the first seat
const url = origin.replace(/^http/, 'ws') + (process.env.STATION || '/streaming') + '/stream/api/websockets';
// an Origin header like the app's: the stream server refuses a socket without one (CLOSE 1006 at once)
const ws = new WebSocket(url, { protocols: ['selkies', 'selkies.token.' + b64url(token)], headers: { Origin: origin } });
ws.binaryType = 'arraybuffer';
const t0 = Date.now(), ms = () => String(Date.now() - t0).padStart(6);
const bin = {}; let lastVideoId = -1, acks = 0;
ws.onopen = () => {
  console.log(ms(), 'OPEN protocol=' + ws.protocol);
  if (settingsArg) { ws.send('SETTINGS,' + settingsArg); console.log(ms(), '-> SETTINGS,' + settingsArg); }
  // EXTRA: messages to send after SETTINGS, split by |; "wait:MS" pauses (keys need about 80 ms down to be seen)
  (async () => {
    await new Promise(r => setTimeout(r, Number(process.env.EXTRA_DELAY || 0)));
    for (const line of (process.env.EXTRA || '').split('|').filter(Boolean)) {
      if (line.startsWith('wait:')) { await new Promise(r => setTimeout(r, Number(line.slice(5)))); continue; }
      if (ws.readyState !== 1) break;
      ws.send(line); console.log(ms(), '->', line);
    }
  })();
};
ws.onmessage = e => {
  if (typeof e.data === 'string') { console.log(ms(), '<-', (process.env.FULL ? e.data : e.data.slice(0, 300))); return; }
  const u = new Uint8Array(e.data), k = '0x' + u[0].toString(16).padStart(2, '0');
  const b = bin[k] || (bin[k] = { n: 0, bytes: 0, first: [] });
  b.n++; b.bytes += u.length;
  if (b.first.length < 4) { b.first.push(Array.from(u.slice(0, 14)).map(x => x.toString(16).padStart(2, '0')).join(' ')); console.log(ms(), '<- bin', k, u.length, b.first.at(-1)); }
  if (u[0] === 4 && u.length > 12) lastVideoId = (u[2] << 8) | u[3];
};
ws.onerror = e => console.log(ms(), 'ERROR', e.message || e.type);
ws.onclose = e => { console.log(ms(), 'CLOSE', e.code, e.reason); };
const ackTimer = setInterval(() => { if (ws.readyState === 1 && lastVideoId >= 0) { ws.send(`CLIENT_FRAME_ACK ${lastVideoId} 0`); acks++; } }, 50);
setTimeout(() => {
  clearInterval(ackTimer);
  console.log(ms(), 'SUMMARY acks sent', acks, JSON.stringify(Object.fromEntries(Object.entries(bin).map(([k, v]) => [k, { n: v.n, kbps: Math.round(v.bytes * 8 / secs / 1000) }]))));
  try { ws.close(1000); } catch (e) { }
  setTimeout(() => process.exit(0), 300);
}, secs * 1000);
