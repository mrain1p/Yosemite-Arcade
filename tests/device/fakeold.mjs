// A made-up person in the hangout (the RomM netplay room Yosemite Arcade uses for messages and parties).
// Joins under a name you choose and prints what it receives, like listener.mjs. With "old" as the last
// argument it also says "here" the way a version before 0.24.0 did (no version, no hidden flag), so the
// real devices list it as someone whose app is too old for private messages.
//
//   ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<file with a test token> node tests/device/fakeold.mjs <seconds> <name> [old]
//   ... node tests/device/fakeold.mjs 180 Oldie old
//
// ROMM_URL = the server's address (no trailing slash). ARCADE_TOKEN_FILE = path to a text file holding a RomM
// client token of a test account (only used to look the room up; the token is never printed).
// No npm packages (Node 22+). Finding and joining the room: lib/hangout.mjs.
//
// A healthy run prints "joined the hangout" and the same lines as listener.mjs. On a real device <name> then
// shows up among the people online; with "old", sending <name> a message or a party invite should be refused
// with "<name> needs a newer Yosemite Arcade (0.24.0 or later) to get messages", and this script should
// receive nothing addressed to it. It proves the sender's check, not what a real old version would show.
import { server, findHangout, joinHangout, log, logEvent } from './lib/hangout.mjs';
const secs = +(process.argv[2] || 120);
const NAME = process.argv[3] || 'listener';
const OLD = process.argv[4] === 'old';
const srv = server();
const room = await findHangout(srv);
if (!room) { console.log('no hangout open'); process.exit(1); }
const ws = joinHangout(srv.base, room, NAME, NAME + '#' + Math.random().toString(36).slice(2, 8), {
  onJoined: (ws) => {
    log('joined the hangout');
    if (OLD) {
      // the "here" note of a version before 0.24.0: no "v", no "hidden"
      const here = () => ws.send('42' + JSON.stringify(['data-message', { arcade: 1, id: Math.random().toString(36).slice(2, 12), type: 'here', from: NAME, fromKey: NAME + '#old', at: Date.now(), to: '*', ask: true }]));
      here(); setInterval(here, 50000);
    }
  },
  onEvent: logEvent,
});
setTimeout(() => { ws.close(); process.exit(0); }, secs * 1000);
