// Run JavaScript inside Yosemite Arcade's WebView on a device/emulator, over the DevTools protocol.
// Needs: debug mode on in the app, and the WebView's DevTools socket forwarded to 9222
// (.\tests\device\loop.ps1 connect does that).
// From PowerShell 5.1, pass scripts containing double quotes with --file: it strips them from arguments.
// No npm packages: Node 22+ has WebSocket built in.
//
//   node tests/device/cdp.mjs "document.title"             evaluate, print the result
//   node tests/device/cdp.mjs --watch 5000 "expr"          ...then print console output for 5 s
//   node tests/device/cdp.mjs --watch 8000                 just listen to the console
//   node tests/device/cdp.mjs --file some.js               evaluate a file
import { readFileSync } from 'node:fs';

const args = process.argv.slice(2);
let watchMs = 0, expr = null, port = 9222;
for (let i = 0; i < args.length; i++) {
  if (args[i] === '--watch') watchMs = Number(args[++i]);
  else if (args[i] === '--file') expr = readFileSync(args[++i], 'utf8');
  else if (args[i] === '--port') port = Number(args[++i]);
  else expr = args[i];
}

const targets = await (await fetch(`http://localhost:${port}/json`)).json();
const page = targets.find(t => t.type === 'page' && !t.url.startsWith('about:')) || targets[0];
if (!page) { console.error('No page: is debug mode on and the socket forwarded?'); process.exit(1); }

const startedAt = Date.now() - 500;
const ws = new WebSocket(page.webSocketDebuggerUrl);
let id = 0;
const pending = new Map();
// Give up after 20 s: a command that navigates the page never gets its reply.
const send = (method, params = {}) => new Promise(res => {
  const n = ++id;
  pending.set(n, res);
  setTimeout(() => { if (pending.delete(n)) res({ result: { result: { value: '(no reply: page navigated?)' } } }); }, 20000);
  ws.send(JSON.stringify({ id: n, method, params }));
});
setTimeout(() => process.exit(0), 20000 + 2 * (watchMs || 0) + 5000).unref();
const fmt = a => a.value !== undefined ? (typeof a.value === 'string' ? a.value : JSON.stringify(a.value))
  : (a.description || a.type);

ws.onmessage = ev => {
  const m = JSON.parse(ev.data);
  if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); return; }
  if (!watchMs) return;
  if (m.method === 'Runtime.consoleAPICalled') {
    if (m.params.timestamp < startedAt) return; // Runtime.enable replays older messages

    console.log(`[console.${m.params.type}] ` + m.params.args.map(fmt).join(' '));
  } else if (m.method === 'Runtime.exceptionThrown') {
    const d = m.params.exceptionDetails;
    console.log('[exception] ' + (d.exception?.description || d.text) + (d.url ? `  (${d.url}:${d.lineNumber})` : ''));
  } else if (m.method === 'Page.frameNavigated' && !m.params.frame.parentId) {
    console.log('[navigated] ' + m.params.frame.url);
  } else if (m.method === 'Page.navigatedWithinDocument') {
    console.log('[route] ' + m.params.url);
  }
};
await new Promise(r => { ws.onopen = r; });
console.error(`(page: ${page.url})`);
if (watchMs) { await send('Runtime.enable'); await send('Page.enable'); }
if (expr) {
  const r = await send('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true });
  const res = r.result || {};
  if (res.exceptionDetails) console.log('ERROR: ' + (res.exceptionDetails.exception?.description || res.exceptionDetails.text));
  else console.log(fmt(res.result || {}));
}
if (watchMs) await new Promise(r => setTimeout(r, watchMs));
ws.close();
