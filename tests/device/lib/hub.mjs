// A pretend phone's connection to the TV's phone-controller page (PhoneHub), without a browser. Shared by
// fakephone.mjs, ctlphone.mjs and livephone.mjs. No npm packages (Node 22+).

const t0 = Date.now();
/** Seconds since the script started, for log lines. */
export const ts = () => ((Date.now() - t0) / 1000).toFixed(1) + 's';

/**
 * Opens <hub url>ws (the address the TV's phone QR code holds), says "hello,<name>" once open and then calls
 * onOpen(ws). Pings every 10 s, prints every message the TV sends ("TV: ...") and "closed", then exits.
 * Returns { ws, url } (url with its trailing slash).
 */
export function openHub(urlArg, name, onOpen = () => {}) {
  const url = urlArg.endsWith('/') ? urlArg : urlArg + '/';
  const ws = new WebSocket(url.replace(/^http/, 'ws') + 'ws');
  ws.onopen = () => { console.log(ts(), 'open'); ws.send('hello,' + name); onOpen(ws); };
  ws.onmessage = e => console.log(ts(), 'TV:', String(e.data));
  ws.onclose = () => { console.log(ts(), 'closed'); process.exit(0); };
  setInterval(() => { if (ws.readyState === 1) ws.send('ping'); }, 10000);
  return { ws, url };
}
