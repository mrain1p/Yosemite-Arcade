// Is the server's copy of the phone page up to date? RomM serves its own copy of the phone page and the
// sideways pads (the https page a game's phone code points to), and that copy goes stale whenever
// app/assets/phone.html, pad_touch.js or the pads change and nobody uploads them again. This fetches the
// server's copy of each file the page uses and compares it (SHA-256) with app/assets. Line endings are left out of
// the comparison: a Windows checkout holds these text files with CRLF, the server's copy came from one with LF, and
// that difference changes nothing a phone sees (friend.html read DIFFERENT for it, 2026-12-31).
//
//   node tests/device/servercopy.mjs <base url of the phone page folder> [assets dir]
//   node tests/device/servercopy.mjs https://<romm address>/arcade-tv/ app/assets
//
// Files checked: phone.html, friend.html (the page a friend link opens), pad_touch.js, pad_kit.css (the parts' look), pad_index.json, and pad_<F>.html + pad_<F>.json for every family
// named in the local pad_index.json, plus Default. The upright pads (pad_<F>_tall.*) are not checked: the
// phone page never asks for them.
//
// IT NEVER UPLOADS. It only sends plain GET requests, one per file plus one for a name that cannot exist
// (to recognise a server that answers missing files with a page), with no sign-in. Uploading a fresh copy
// is a change to the server and needs the owner's yes first; the command for it is in
// .claude/OPERATOR.local.md (skill: arcade-server). No npm packages (Node 22+).
//
// One line per file:
//   same       phone.html
//   DIFFERENT  pad_N64.json  (local 3f2a9c1e, server 77b0d412)
//   missing    pad_Foo.html  (HTTP 404)          or (no answer: <error>)
//                                                or (got a web page, HTTP 200): the server answered with a page,
//                                                not the file (a "not found" or sign-in page)
//   no local   pad_Bar.json  (not in the assets dir)    a family pad_index.json names that has no pad here
// then a summary, e.g. "101 files: 101 same, 0 different, 0 missing". A healthy run is all "same" and exits
// 0; anything else exits 1.
// It proves the server holds the same bytes as this PC's app/assets (which may itself be ahead of the
// released app). It does not prove the page runs from the server: for that, open it on a phone.
import { readFileSync, existsSync } from 'node:fs';
import { createHash } from 'node:crypto';
import path from 'node:path';

let [base, assets = 'app/assets'] = process.argv.slice(2);
if (!base || !/^https?:\/\//.test(base)) {
  console.error('usage: node tests/device/servercopy.mjs <base url of the phone page folder> [assets dir]');
  process.exit(2);
}
if (!base.endsWith('/')) base += '/';
const indexFile = path.join(assets, 'pad_index.json');
if (!existsSync(indexFile)) { console.error('no pad_index.json in ' + assets); process.exit(2); }
const fams = [...new Set([...Object.values(JSON.parse(readFileSync(indexFile, 'utf8'))), 'Default'])].sort();
const names = ['phone.html', 'friend.html', 'pad_touch.js', 'pad_kit.css', 'pad_index.json', ...fams.flatMap(f => ['pad_' + f + '.html', 'pad_' + f + '.json'])];

// (all the files compared are text: CRLF is read as LF on both sides)
const sha = b => createHash('sha256').update(Buffer.from(b).toString('latin1').replace(/\r\n/g, '\n'), 'latin1').digest('hex');
const get = name => fetch(base + name, { method: 'GET', redirect: 'follow', signal: AbortSignal.timeout(15000) });

// Some servers answer a file they do not have with a web page and HTTP 200 (a "not found" page, or a sign-in
// page after a redirect) instead of a 404. Ask once for a name that cannot exist, to know that page.
let notFoundPage = null;
try { const r = await get('servercopy-no-such-file-' + Date.now() + '.html'); const b = Buffer.from(await r.arrayBuffer()); if (r.ok) notFoundPage = sha(b); } catch { }

async function check(name) {
  const local = path.join(assets, name);
  if (!existsSync(local)) return { kind: 'no local', name, note: 'not in the assets dir' };
  const mine = sha(readFileSync(local));
  let r;
  try { r = await get(name); }
  catch (e) { return { kind: 'missing', name, note: 'no answer: ' + (e.cause?.code || e.cause?.message || e.message) }; }
  if (!r.ok) { await r.arrayBuffer().catch(() => { }); return { kind: 'missing', name, note: 'HTTP ' + r.status }; }
  const body = Buffer.from(await r.arrayBuffer());
  const theirs = sha(body);
  if (theirs === mine) return { kind: 'same', name };
  // a .json or .js that comes back as a web page, or any file that comes back as the "no such file" page
  const looksLikePage = !name.endsWith('.html') && (/text\/html/i.test(r.headers.get('content-type') || '') || /^\s*</.test(body.toString('utf8', 0, 64)));
  if (looksLikePage || theirs === notFoundPage) return { kind: 'missing', name, note: 'got a web page, HTTP ' + r.status };
  return { kind: 'DIFFERENT', name, note: 'local ' + mine.slice(0, 8) + ', server ' + theirs.slice(0, 8) };
}

// a few at a time, printed in the order listed
const results = new Array(names.length);
let next = 0;
await Promise.all(Array.from({ length: 6 }, async () => { while (next < names.length) { const i = next++; results[i] = await check(names[i]); } }));
const count = { same: 0, DIFFERENT: 0, missing: 0, 'no local': 0 };
for (const x of results) {
  count[x.kind]++;
  console.log(x.kind.padEnd(10), x.name + (x.note ? '  (' + x.note + ')' : ''));
}
console.log(`${names.length} files: ${count.same} same, ${count.DIFFERENT} different, ${count.missing} missing` +
  (count['no local'] ? `, ${count['no local']} with no local copy` : ''));
process.exit(count.same === names.length ? 0 : 1);
