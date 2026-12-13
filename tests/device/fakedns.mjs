#!/usr/bin/env node
// fakedns.mjs : a name server for the Android EMULATOR only, so a test can put this PC in front of an https
// address. It answers one name with an address you choose and passes every other question to a real name server.
//
//   node tests/device/fakedns.mjs <name> <address> [real name server, default 192.168.1.1] [listen port, default 53]
//
// Then start the emulator with `-dns-server 127.0.0.1` (a cold start; the setting is read once). Inside the
// emulator 10.0.2.2 is this PC, so `fakedns.mjs my.server.example 10.0.2.2` sends that name's https to this PC,
// where `faultproxy.mjs ... --also 443=<server address>:443` carries it on untouched (TLS still checks the real
// name: the bytes are the server's own). That is how a stream's socket goes through the fault proxy: the app
// streams over the https address, and on a reconnect it goes by name, not by the home route.
//
// The name's IPv6 question is answered with no address, so nothing goes around the PC that way.
// It prints one line per question it answers itself. Changes nothing on the PC or the server; stops with Ctrl+C.
// Node 18+, no npm packages.
import dgram from 'node:dgram';

const [name, address, upstream = '192.168.1.1', listenArg] = process.argv.slice(2);
if (!name || !/^\d+\.\d+\.\d+\.\d+$/.test(address || '')) {
  console.error('usage: fakedns.mjs <name> <IPv4 address> [real name server] [listen port]');
  process.exit(2);
}
const want = name.toLowerCase().replace(/\.$/, '');
const listen = Number(listenArg || 53);

/** The question's name, type and where the question ends, or null. */
function question(msg) {
  let i = 12;
  const labels = [];
  while (i < msg.length) {
    const n = msg[i];
    if (n === 0) { i++; break; }
    if (n > 63) return null; // no compression in a question
    labels.push(msg.subarray(i + 1, i + 1 + n).toString('latin1'));
    i += 1 + n;
  }
  if (i + 4 > msg.length) return null;
  return { qname: labels.join('.').toLowerCase(), qtype: msg.readUInt16BE(i), end: i + 4 };
}

/** Our own answer: the question copied back, and one A record when it asked for one. */
function answer(msg, q) {
  const head = Buffer.from(msg.subarray(0, 12));
  const isA = q.qtype === 1;
  head.writeUInt16BE(0x8180 | (msg.readUInt16BE(2) & 0x0100), 2); // response, recursion available, RD copied
  head.writeUInt16BE(1, 4);                // one question
  head.writeUInt16BE(isA ? 1 : 0, 6);      // answers
  head.writeUInt16BE(0, 8); head.writeUInt16BE(0, 10);
  const parts = [head, msg.subarray(12, q.end)];
  if (isA) {
    const rr = Buffer.alloc(16);
    rr.writeUInt16BE(0xc00c, 0);           // the question's name
    rr.writeUInt16BE(1, 2); rr.writeUInt16BE(1, 4); // A, IN
    rr.writeUInt32BE(5, 6);                // a short life, so a test can stop and the real address comes back
    rr.writeUInt16BE(4, 10);
    address.split('.').forEach((b, k) => rr.writeUInt8(Number(b), 12 + k));
    parts.push(rr);
  }
  return Buffer.concat(parts);
}

const sock = dgram.createSocket('udp4');
sock.on('message', (msg, from) => {
  const q = msg.length > 12 ? question(msg) : null;
  if (q && q.qname === want && (q.qtype === 1 || q.qtype === 28)) {
    console.log(`  ${q.qtype === 1 ? 'A' : 'AAAA'} ${q.qname} -> ${q.qtype === 1 ? address : '(none)'}`);
    sock.send(answer(msg, q), from.port, from.address);
    return;
  }
  const out = dgram.createSocket('udp4');
  const done = () => { try { out.close(); } catch {} };
  const timer = setTimeout(done, 4000);
  out.on('message', reply => { clearTimeout(timer); sock.send(reply, from.port, from.address); done(); });
  out.on('error', done);
  out.send(msg, 53, upstream);
});
sock.on('error', e => { console.error('fakedns: ' + e.message); process.exit(1); });
sock.bind(listen, '127.0.0.1', () => console.log(`fakedns: ${want} -> ${address}, the rest via ${upstream}, on 127.0.0.1:${listen}`));
