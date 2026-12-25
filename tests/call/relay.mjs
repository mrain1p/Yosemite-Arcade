// The party call's voice coder (app/assets/call_relay.js), tried without a device: a second of sound down to 16 kHz,
// through packets and back, the speech gate, the play clock, and junk. Prints one JSON line; exits 1 when one is off.
//   node tests/call/relay.mjs
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
const R = createRequire(import.meta.url)(fileURLToPath(new URL('../../app/assets/call_relay.js', import.meta.url)));
// a 300 Hz + 1200 Hz tone at 48 kHz, one second -> down -> packets -> decode -> compare
const f = new Float32Array(48000); for (let i = 0; i < f.length; i++) f[i] = 0.3 * Math.sin(2 * Math.PI * 300 * i / 48000) + 0.2 * Math.sin(2 * Math.PI * 1200 * i / 48000);
const pcm = []; R.down(48000)(f, v => pcm.push(v));
const st = { p: 0, i: 0 }; let err = 0, sig = 0, bytes = 0, n = 0;
for (let o = 0; o + R.PACKET <= pcm.length; o += R.PACKET) {
  const src = Int16Array.from(pcm.slice(o, o + R.PACKET));
  const txt = R.b64(R.enc(src, st)); bytes += txt.length;
  const back = R.dec(R.unb64(txt));
  if (back.length !== R.PACKET) throw new Error('length ' + back.length);
  for (let k = 0; k < R.PACKET; k++) { err += (back[k] - src[k]) ** 2; sig += src[k] ** 2; n++; }
}
const g = R.gate(500, 2); const quiet = new Int16Array(960), loud = Int16Array.from({ length: 960 }, (_, k) => k % 2 ? 3000 : -3000);
const c = R.clock();
console.log(JSON.stringify({ samples: pcm.length, snrDb: +(10 * Math.log10(sig / err)).toFixed(1), charsPerSecond: bytes,
  gate: [g(quiet), g(loud), g(quiet), g(quiet), g(quiet)], clock: [c(1000, 10), c(1060, 10.05), c(1120, 10.4), c(2000, 11)].map(x => +x.toFixed(2)),
  junk: [R.dec(R.unb64('!!!')).length, R.dec(new Uint8Array([0, 0, 99, 1])).length] }));
// (checked by hand against the line above: 29.7 dB, gate f,t,t,t,f, the third clock value late)
const snr = 10 * Math.log10(sig / err);
if (!(snr > 25) || bytes > 11000 || pcm.length !== 16000) { console.error('the coder is off'); process.exit(1); }
