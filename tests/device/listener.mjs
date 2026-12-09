// Are messages private? Sits in the hangout (the RomM netplay room Yosemite Arcade uses for messages and
// parties) as a silent extra member and prints everything that reaches it. Messages, replies, party invites
// and party chat are addressed to named people, so none of them should show up here; only the things meant
// for everyone should: through the room (to "*") only a newcomer's first "here", and sent privately to each
// connection (to the listener) "here" beacons, party-open, party-closed and game-over (docs/architecture.md,
// rule 11). Any of those to "*" other than a first "here" is a leak too.
//
//   ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<file with a test token> node tests/device/listener.mjs [seconds]
//
// ROMM_URL = the server's address (no trailing slash). ARCADE_TOKEN_FILE = path to a text file holding a RomM
// client token of a test account (only used to look the room up; the token is never printed). Default 120 s.
// No npm packages (Node 22+). The room name below must match Hangout.NAME in the app.
//
// A healthy run prints "joined the hangout", "users-updated: <names>" as devices come and go, a device's
// "here" to the listener about once a minute (its beacon, private), and one to "*" when it first comes. Anything like
// "BROADCAST msg ..." or "EVENT webrtc-signal ..." while two other devices message each other = a leak.
// "no hangout open" = no signed-in device has opened the room yet (it needs one with the website sign-in).
// It proves what a third member receives, not what the two devices show on screen.
import { server, findHangout, joinHangout, log, logEvent } from './lib/hangout.mjs';
const secs = +(process.argv[2] || 120);
const srv = server();
const room = await findHangout(srv);
if (!room) { console.log('no hangout open'); process.exit(1); }
const ws = joinHangout(srv.base, room, 'listener', 'listener#' + Math.random().toString(36).slice(2, 8), {
  onJoined: () => log('joined the hangout'),
  onEvent: logEvent,
});
setTimeout(() => { ws.close(); process.exit(0); }, secs * 1000);
