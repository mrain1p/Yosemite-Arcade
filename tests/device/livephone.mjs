// A pretend phone you drive by hand: joins the TV's phone-controller page (PhoneHub) and then watches a
// command file. Every new line you append to that file is one press, so you can "play" the phone from a
// second terminal while you look at the TV. No npm packages (Node 22+).
//
//   node tests/device/livephone.mjs <hub url> <name> <command file>
//   node tests/device/livephone.mjs http://<tv address>:<port>/<secret>/ Tester taps.txt
//   echo b0     >> taps.txt      tap button 0 (A) for 100 ms
//   echo h13:900 >> taps.txt     hold button 13 (D-pad down) for 900 ms
//   echo kspace:300 >> taps.txt  hold a keyboard key (its name as the faces write it after "key:") for 300 ms
//   echo end    >> taps.txt      leave
//
// Buttons are W3C standard gamepad numbers: 0 A, 1 B, 2 X, 3 Y, 4 LB, 5 RB, 8 Select, 9 Start,
// 12 up, 13 down, 14 left, 15 right. The command file is emptied when the script starts.
//
// A healthy run prints "open", "TV: slot,N", then "tap b0" / "hold h13:900" as lines arrive and whatever the
// TV sends back ("TV: ..."), and "closed" after "end".
import fs from 'fs';
import { openHub, ts } from './lib/hub.mjs';
const [,, urlArg, name = 'Tester', cmd] = process.argv;
if (!urlArg || !cmd) { console.error('usage: node tests/device/livephone.mjs <hub url http://host:port/secret/> <name> <command file>'); process.exit(2); }
fs.writeFileSync(cmd, '');
const { ws } = openHub(urlArg, name);
let done = 0;
setInterval(() => {
  const lines = fs.readFileSync(cmd, 'utf8').split('\n').filter(Boolean);
  while (done < lines.length) {
    const s = lines[done++].trim();
    if (s === 'end') { ws.close(); return; }
    if (s[0] === 'k') { const [k, ms] = s.slice(1).split(':'); ws.send('k,' + k + ',1'); setTimeout(() => ws.send('k,' + k + ',0'), +ms || 100); console.log(ts(), 'key', s); continue; }
    if (s[0] === 'h') { const [i, ms] = s.slice(1).split(':'); ws.send('b,' + i + ',1'); setTimeout(() => ws.send('b,' + i + ',0'), +ms); console.log(ts(), 'hold', s); continue; }
    if (s[0] === 'b') { const i = s.slice(1); ws.send('b,' + i + ',1'); setTimeout(() => ws.send('b,' + i + ',0'), 100); console.log(ts(), 'tap', s); }
  }
}, 200);
