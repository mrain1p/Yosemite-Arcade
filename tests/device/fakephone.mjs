// A pretend phone on the TV's phone-controller page (PhoneHub), without a browser: joins as a player, prints
// every message the TV sends, and taps A (button 0) every 5 s so there is something to see in a game.
// No npm packages: Node 22+ has WebSocket and fetch built in.
//
//   node tests/device/fakephone.mjs <hub url> [name] [seconds]
//   node tests/device/fakephone.mjs http://<tv address>:<port>/<secret>/ Tester 60
//
// <hub url> is what the TV's phone QR code holds (read it with QrRead.java from a screenshot). From the PC the
// TV's port may need `adb forward tcp:<port> tcp:<port>`, then use http://localhost:<port>/<secret>/.
//
// A healthy run prints "open", then "TV: slot,N" (the seat it got; "TV: full" = no seat left), "info: {...}"
// (the game and console the TV reports), and "closed" after <seconds>. Between games the TV answers with a
// waiting message instead of a game.
const [,, urlArg, name = 'Tester', secs = '60'] = process.argv;
if (!urlArg) { console.error('usage: node tests/device/fakephone.mjs <hub url http://host:port/secret/> [name] [seconds]'); process.exit(2); }
const url = urlArg.endsWith('/') ? urlArg : urlArg + '/';
const ws = new WebSocket(url.replace(/^http/, 'ws') + 'ws');
const t0 = Date.now(); const ts = () => ((Date.now() - t0) / 1000).toFixed(1) + 's';
ws.onopen = () => { console.log(ts(), 'open'); ws.send('hello,' + name); };
ws.onmessage = e => console.log(ts(), 'TV:', String(e.data));
ws.onclose = () => { console.log(ts(), 'closed'); process.exit(0); };
setInterval(() => { if (ws.readyState === 1) ws.send('ping'); }, 10000);
setInterval(() => { if (ws.readyState === 1) { ws.send('b,0,1'); setTimeout(() => ws.send('b,0,0'), 100); } }, 5000);
setTimeout(async () => {
  try { const r = await fetch(url + 'info'); console.log(ts(), 'info:', await r.text()); } catch (e) { console.log('info failed', e.message); }
}, 1500);
setTimeout(() => { ws.close(); }, +secs * 1000);
