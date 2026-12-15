---
name: arcade-two-device
description: Test anything that needs more than one player — joining a game, invites, messages, parties, voice and camera, phone controllers, two players on one TV — using the TV as host, an emulator as a second account, and fake phones. Use before releasing a change to streaming seats, Play together, the hangout, parties or phones, and whenever a report involves "the other person".
---

# Test with two devices and fake phones

RomM never lets an account join its own game, and most of Play together only shows with a second person.
One device cannot test it; this setup can. Accounts, serials and the test token's path are in
`.claude/OPERATOR.local.md`.

## The setup that works

- **Host:** the TV, signed in as the owner (admin, website sign-in, so it has the live socket and can open
  the hangout).
- **Guest:** the TV emulator or the phone emulator, signed in as the permanent test account (an ordinary
  user). Sign it in with the debug hook `--es token <token>` (debug mode on, fresh start), or with Sign in →
  Approve with a code and approve from the PC with the test token (`docs/romm-api.md`, device pairing).
  A token-only device has no live socket: it learns things from polling, a few seconds later. That is a real
  configuration worth testing, not a flaw in the setup.
- **Without the owner's TV:** there are two test accounts (names and token files in
  `.claude/OPERATOR.local.md`). One on an emulator and the other on a second emulator or a script is a full
  two-person setup; neither can open the hangout's admin-only parts.
- **A person switch on one device:** add the second test account under Who's playing (Add someone, Approve with
  a code; approve from the PC with that account's token, sending the `allowed_scopes` RomM lists for the code:
  the requested ones are refused with 403). Then Who's playing switches between them in the running app. The
  `--es token` hook can't do this: it only acts on a fresh start. RomM gives the new sign-in only what the
  approving sign-in has. The permanent test tokens have `assets.write` since 2026-12-11, so a person added from
  then on can delete a save state; one added before says "Sign in again to delete it" (403), which is the
  set-up, not the app. Afterwards delete the device's sign-in on RomM too (`GET /api/client-tokens`, then
  `DELETE /api/client-tokens/<id>` as that account): removing a person on the TV leaves it there. On a real TV
  remove the person again afterwards (Who's playing, Menu key on their tile on a Fire TV; read the dialog's
  name before OK: the focus starts on the person in use).
- **A game RomM ends while it starts** (the "Session ended" page before the game ran): start a slow-starting
  game (Switch, A Short Hike), then `DELETE /api/streaming/sessions/<slug>?save=false` with the player's token
  about 7 s after the log's "claimed". Sooner, or on a game that runs within 6 s, the app takes other paths
  ("Connection lost", or "RomM's status says your game is over").
- **Phones:** `tests/device/fakephone.mjs` (a LAN phone controller), `livephone.mjs` (taps from a file),
  `dbg.mjs` (through an adb-forwarded port, for a guest device's own phone page).
- **The app as a controller** (the phone emulator, no picture: `PadActivity`): screencap the TV's Players &
  invites, read the code with `java -cp libs/zxing-core-3.5.3.jar tests/device/QrRead.java <shot>`, then
  `adb -s <phone> shell "am start -n com.yosemite.arcade/.StartActivity --es padlink '<code>'"` (Debug mode on;
  `--ei padaway 10` makes the wait after Home 10 s instead of 2 minutes). Its event log says
  `Controller only: ...` and `Touch controller: player N (<face>)`, so `fingers.mjs` works on it too.
- **A silent witness:** `tests/device/listener.mjs` sits in the hangout and logs what it receives. Use it to
  prove a message reached only the people it was for.
- Never touch the server's real users or their games. Use only the owner's account and the test accounts.

Drive both devices with keys (`tests/device/d.sh tv|emu ...`). Read a dialog's rows as text with `ui.sh` so
real user names don't land in screenshots.

## What to walk, and what a pass looks like

Pick the rows the change could reach.

| Flow | Pass |
|---|---|
| Host starts a game open to others | Guest's Play together shows the person card within ~10 s; corner card "PLAYING NOW" on other screens |
| Guest joins | Seated as the lowest player nobody plays on. A host with a controller or phone playing keeps its seats (guest: player 2). A host with only its remote plays on none, so the guest is player 1 (the TV's log: `Stream room: <name> joined as player 1`, its Party tab says You: watching); a controller picked up at the TV then gets the next seat, and when the guest leaves the TV asks for player 1 back (`asked for player 1 on our own connection`). Guest's game menu has Resume and Leave only; the seat's log has no `DENIED` |
| Ask to join a closed game | Host sees "Let X in"; after it, the guest joins by itself (about 11 s when the game must reopen) |
| Invite from the game menu | INVITE card on the guest; hold OK joins |
| Message both ways | MESSAGE card; hold OK replies; the listener saw only `here` notes |
| Party: create, invite, join, ready, chat, suggest, pick, start | Members follow into the game by themselves; host quits → everyone back on the party screen with the pick up next |
| Party in the background | Member presses Home for 60 s and is still in; host starts meanwhile → card on return |
| Host ends the game from the server | Guest gets "Session ended", not a hang |
| Identity change in a party | Switching profile, signing out, reset: asks first; "Stay" is focused |
| Phone joins between games, then a game starts | Phone keeps its number, pad changes to the console's, label shows the game seat |
| Two local players on the host | Second pad or phone takes one more slot on the TV's own connection (seat log `slot change: 1 -> [1,2]`, one `connected (token, role controller` line from the TV); both reach the game (`sdl_watch.py`: pad0 and pad1); no `DENIED`; 30 s after the second player leaves, `[1,2] -> 1` |
| Two local players on a guest | The guest (test account, phone emulator: its finger pad plus a fake phone on its own LAN page through `adb forward`) holds a seat, then its second player asks the host: host's log `Room: gave <name> one more player seat, player N`, seat log `slot change: 2 -> [2,3]` for the guest's token, one `connected (token` per device; presses on both of the guest's pads and the host's reach the game (`sdl_watch.py`), no `DENIED`; 30 s after the guest's second player leaves the guest's log says `gave player N back to the host` and the seat `[2,3] -> 2`; the guest leaves: its slots all go (`unassigned from`); both screens number everyone the same. Against a host on an older app: the guest's log says the host `didn't answer 3 asks` and the extra player waits |
| Voice and camera | Speech track started on the other device; camera tile appears within ~2 s |
| The app as a controller (code from the TV's screen) | "Player N · on X's TV" upright; the TV says "<name> joined as player N"; presses reach pad N-1 (`fingers.mjs`); the TV's menu open: the pad moves its focus and nothing reaches the seat; Home on the phone: releases at the seat, back within the wait and presses work; host quits: "The game ended" within ~2 s |
| A DS / 3DS's lower screen on the controller phone (the app, code from the host TV's screen, the bar's Touch) | Phone's log `the TV touches for this phone`, then `the touch screen shows here (nds)` and `the touch screen's picture WxH`; a note says where the two screens are; the TV's log `Picture: the upper screen alone`; a tap on the phone's picture lands there in the game (`Controller only: touch at x%, y%` in Debug mode); Touch off: the TV's log has both screens again and the phone its plain controller; sideways the screen is in the middle of the console's body; the stop line counts the frames shown |

## Grade it

1. **Did it reach the other device?** The card, the seat, the line in its event log.
2. **Did it reach only who it should?** The listener's log.
3. **Does each side say the truth?** Seat numbers, "N here", host/member labels match on both.
4. **Does it end cleanly?** After the host quits or the party ends: no seat held on the server, no party
   service left running, mic released.

## Traps already paid for

- Only one test run at a time: fake phones share ports and output files.
- The test account's device ends up with test pairings, states and notifications. Say what you left behind.
- Leave the TV as you found it: debug mode, "Others can join", Visibility. Note any you changed.
- The first join after "Open to others" follows a save and restart of the host's game (about 10 s).
- RomM recycles a worker now and then; every socket drops and reconnects in about 3 s. One such blip in a run
  is not a finding.
- Three or more devices have never been tested together. Don't claim it works.
- The app as a controller, on the phone emulator: `padlink` acts only on a fresh start (`am force-stop` first). To
  turn it sideways: `settings put system accelerometer_rotation 0`, `user_rotation 0`, wait a second, `user_rotation 1`
  (put both back after). Back from Home goes through recents (`KEYCODE_APP_SWITCH` and a tap), not `am start`.
  A DevTools forward to its page (`adb forward tcp:9222 ...`) blocks the browser checks until removed.
- Two emulators and Chrome at once run a 16 GB PC out of memory: the TV emulator then decodes at 10 to 15 fps and
  everything takes minutes. Stop the one not needed before a browser check.
- The Fire TV (Android 7) takes no `input gamepad keyevent` and no hold-OK from adb (`--longpress` is a plain
  OK: on a person's tile it switches to them). A guest there proves its presses with a pretend phone on its own
  page; a second person is removed with Settings, Sign out, then Who's playing to go back.
- Two more people for a pairing without an emulator: add the test account on the Fire TV (Who's playing, Add
  someone, Approve with a code), and remove it after.
- The fault proxy (`tests/device/faultproxy.mjs`) works in front of a real Fire TV too: Add a server with this PC's
  address and the proxy's port, sign the test account in with a code, remove the server after. It holds RomM's
  calls only there: the picture's socket goes to the seat, so "no picture" can't be forced on a Fire TV (on the
  emulator it can: `tests/device/README.md`, "The game's stream through it"). When it goes down the app moves to the
  away address it learned, and the game goes on.
- The test token can't remove a device sign-in (403), so "sign-in expired" can't be forced with it. A device signed
  in with a code has no web sign-in: RomM's own player asks it to sign in, so in-browser games need a real one.

## What counts as done

A table of the flows you walked with pass or fail and the evidence for each, what you left on the test
account and the TV, and what still needs real people (real phones, real voices) added to `design/untested.md`.
