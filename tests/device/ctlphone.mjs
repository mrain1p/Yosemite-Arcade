// A pretend phone that plays a fixed list of steps: joins the TV's phone-controller page (PhoneHub), logs what
// the TV sends, runs the steps given on the command line, then stays connected until "end" or Ctrl+C.
// The one to use inside a script (livephone.mjs is the same thing driven by hand). No npm packages (Node 22+).
//
//   node tests/device/ctlphone.mjs <hub url> <name> <steps...>
//   node tests/device/ctlphone.mjs http://<tv address>:<port>/<secret>/ Tester 2s b13 b13 b0 h0:900 3s end
//
// Steps: "2s" = wait 2 seconds, "b13" = tap button 13 for 100 ms, "h0:900" = hold button 0 for 900 ms,
// "say:hi_there" = a chat line (_ is a space),
// "end" = leave. Buttons are W3C standard gamepad numbers (0 A, 1 B, 12-15 D-pad up/down/left/right).
//
// A healthy run prints "open", "TV: slot,N", one "tap ..." / "hold ..." line per step, and "closed".
const [,, urlArg, name = 'Tester', ...steps] = process.argv;
if (!urlArg) { console.error('usage: node tests/device/ctlphone.mjs <hub url http://host:port/secret/> <name> <steps...>'); process.exit(2); }
const url = urlArg.endsWith('/') ? urlArg : urlArg + '/';
const ws = new WebSocket(url.replace(/^http/, 'ws') + 'ws');
const t0 = Date.now(); const ts = () => ((Date.now() - t0) / 1000).toFixed(1) + 's';
const sleep = ms => new Promise(r => setTimeout(r, ms));
ws.onmessage = e => console.log(ts(), 'TV:', String(e.data));
ws.onclose = () => { console.log(ts(), 'closed'); process.exit(0); };
setInterval(() => { if (ws.readyState === 1) ws.send('ping'); }, 10000);
ws.onopen = async () => {
  console.log(ts(), 'open'); ws.send('hello,' + name);
  for (const s of steps) {
    if (s.endsWith('s') && !isNaN(parseFloat(s))) await sleep(parseFloat(s) * 1000);
    else if (s[0] === 'b') { ws.send('b,' + s.slice(1) + ',1'); await sleep(100); ws.send('b,' + s.slice(1) + ',0'); await sleep(350); console.log(ts(), 'tap', s); }
    else if (s[0] === 'h') { const [i, ms] = s.slice(1).split(':'); ws.send('b,' + i + ',1'); await sleep(+ms); ws.send('b,' + i + ',0'); await sleep(350); console.log(ts(), 'hold', s); }
    else if (s.startsWith('say:')) { ws.send('chat,' + s.slice(4).replace(/_/g, ' ')); console.log(ts(), 'said', s.slice(4)); }
    else if (s === 'end') { ws.close(); return; }
  }
};
