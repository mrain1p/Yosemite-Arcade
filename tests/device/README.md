# The device tools

Everything here talks to a real TV, an emulator, a RomM server, or pretends to be a phone. None of it runs in a build or a test suite: these are instruments you pick up when you have a question. Most of them were written in the middle of some test session, thrown away, and written again a week later, which is why they now live here with a note on what each one answers.

Pick by what you are trying to find out.

## What they need

| Input | What it is |
| --- | --- |
| `ADB_SERIAL` | The device `loop.ps1` talks to when more than one is connected. The shell tools fall back to it. |
| `TV_SERIAL` | adb serial of the TV (for wireless adb that is `address:port`). Used when a tool is told `tv`. |
| `EMU_SERIAL` | adb serial of the emulator. Default `emulator-5554`. Used when a tool is told `emu`. |
| `ROMM_URL` | The RomM server's address, e.g. `http://romm.example.com`. No trailing slash. |
| `ARCADE_TOKEN_FILE` | Path to a text file holding a RomM client token of a **test** account. Keep the file outside the repo (or in a git-ignored folder). No tool prints the token. |
| `SHOT_DIR` | Where screenshots go. Default `tests/device/shots/`, which is git-ignored. |
| `CHROME` | Path to Chrome, for the tools that open a pretend phone in a headless browser. Only needed when Chrome is not in its usual place. |
| hub url | The address in the TV's phone QR code: `http://<tv address>:<port>/<secret>/`. Read it off a screenshot with `QrRead.java`. Passed on the command line. |

Software: `adb`; Node 22 or newer (the `.mjs` tools use its built-in WebSocket and fetch, **no npm packages**); bash for the `.sh` tools (Git Bash on Windows); Python 3, with Pillow for the screenshot steps; a JDK plus `libs/zxing-core-3.5.3.jar` (the build downloads it) for `QrRead.java`.

Three things that waste an afternoon if you don't know them:

- **Debug mode** (Settings, Updates & about) has to be on for anything that goes through DevTools (`cdp.mjs`, `profile.mjs`, `wscapture.mjs`, `lanphone.mjs`) and for the start hooks (`am start -n com.yosemite.arcade/.DebugStart --ei rom <id>` opens a game's page).
- **Injected gamepad presses** (`adb shell input gamepad keyevent KEYCODE_BUTTON_A`) only count as a controller while Debug mode is on. With it off the app ignores them, because they come from Android's virtual device and not from a real pad. Remote keys (`input keyevent KEYCODE_DPAD_CENTER`) always work.
- **Never start a second run while one is still going.** Two scripts pressing keys on the same TV, or two fake phones on the same Chrome port, produce results that mean nothing.

## Is the app on the device doing what I think?

Four of these press remote keys, and they differ in how careful they are and in what they hand back.

**[`loop.ps1`](loop.ps1)** is the build loop, in PowerShell: `install` builds, installs over the current copy, restarts the app and connects DevTools; `connect` forwards the WebView's DevTools socket to port 9222; `shot NAME`, `keys K1 K2 ...` and `log` do what they say. Start here after a code change. Its `keys` refuses to press when the app isn't in front. It talks to one device (`ADB_SERIAL`).

```
.\tests\device\loop.ps1 install
.\tests\device\loop.ps1 keys DPAD_DOWN DPAD_CENTER
```

**[`d.sh`](d.sh)** is the quick one for walking a screen by hand on either device: one-letter keys, a pause, a screenshot. It presses blind. It does not check that the app is in front, so after a restart, or when the TV's screensaver is up, the presses land somewhere else.

```
tests/device/d.sh tv D D R OK s2 =game f
```

**[`tv.sh`](tv.sh)** (with [`ui.py`](ui.py)) presses keys only while the app is in front, then prints the screen's texts with the focused item marked `>>`. Most of the time that tells you where you are faster than a screenshot does. It cannot read a running stream or anything inside a web view, and it prints whatever names are on screen, so don't paste its output anywhere public.

```
tests/device/tv.sh tv DPAD_DOWN DPAD_CENTER =w3
tests/device/tv.sh emu LONGOK =w4 =shot:invite
```

**[`startcheck.sh`](startcheck.sh)** is the game-start pass as one command: `tests/device/startcheck.sh emu <rom id>`
starts a real game and walks the ways in and out that cost a save or a console when they break (start, closed
mid-game and offered again, go back in, save and quit it, Back during a start, the console freed, quit), each "ok"
or "FAIL" from the app's event log, then `START CHECK OK`. Seven minutes. Use a device signed in as a test account.

**[`install-all.ps1`](install-all.ps1)** puts this folder's build on every device adb reaches (the addresses in
`ARCADE_DEVICES` are connected first), for trying work that is on `main` but not released. It skips a device with a
game on screen and says which commit went where. Run it from the main folder: a worktree has no signing key.

**[`go.sh`](go.sh)** is the building block for scripts: keys (guarded the same way), a wait, a full-size screenshot, and one line saying which screen is up. `padrun.sh` is built on it. It only talks to `TV_SERIAL`.

```
tests/device/go.sh page 8 DPAD_DOWN DPAD_CENTER
```

**[`ui.sh`](ui.sh)** lists the rows of a pop-up with their ticks. It exists for the people pickers: a screenshot of those shows real user names, so it prints a ticked row as `TEST` (the test account, `TEST_USER`) or `other` instead. It is the only tool that shows what is ticked.

```
tests/device/ui.sh tv
```

**[`popups.sh`](popups.sh)** photographs one of every kind of pop-up (questions, menus, notes, corner cards, the codes
to scan), each over the library: the samples in `Popups.java`, shown by the start hook `--es popup <key>`. Run it
before and after a change to how pop-ups look, read or move, then **[`popups_sheet.py`](popups_sheet.py)** lays the two
folders side by side in one page. `--film` records each one arriving. By hand: Recent errors & events, "Every pop-up"
(Debug mode on). It restarts the app for each sample, so about five minutes for all of them.

```
tests/device/popups.sh emu before
tests/device/popups.sh emu after
python tests/device/popups_sheet.py before after
```

What it cannot tell you: whether the real pop-up at each of the 300 places says the right thing. For that,
`python tests/popups.py` lists every pop-up in the source with its words, and `--flags` the ones that break a rule.

**[`cdp.mjs`](cdp.mjs)** runs JavaScript inside the app's web view (the RomM website view and in-browser games) and prints its console. For page-level questions only; the native screens have no page. Needs Debug mode and `loop.ps1 connect`.

```
node tests/device/cdp.mjs "location.pathname"
node tests/device/cdp.mjs --watch 8000
```

**[`QrRead.java`](QrRead.java)** reads the QR code out of a screenshot: the phone sign-in link, a phone-controller hub url, an invite. `java -cp libs/zxing-core-3.5.3.jar tests/device/QrRead.java tests/device/shots/NAME.png`.

What none of these can tell you: how it feels with a real remote or controller in the hand, and anything about sound.

## Is it smooth?

**[`gfx.sh`](gfx.sh)** answers it for the app's own screens: it resets Android's frame counters, presses your keys, and prints frames drawn, janky frames and the frame-time percentiles. Run the same keys before and after a change. One slow first frame when a screen opens is normal.

```
tests/device/gfx.sh home-row DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_LEFT DPAD_LEFT
```

**[`profile.mjs`](profile.mjs)** answers it for a web page inside the app (RomM's website, an in-browser game): where the JavaScript time goes by script, plus layout, style and paint totals, while you drive the TV. `node tests/device/profile.mjs 15`.

Numbers from the emulator say nothing about a TV. Measure on the TV.

## Does a phone controller work?

All of these pretend to be a phone on the page the TV serves on the local network. They differ in how much of a real phone they bring along.

The first three skip the page and speak the hub's little protocol straight over its websocket (`hello,<name>`, `b,<button>,<0|1>`, `a,<axis>,<value>`). They answer "does the TV seat a phone and act on its presses". They cannot tell you whether the page itself works. Their shared connection code is in [`lib/hub.mjs`](lib/hub.mjs).

**[`fakephone.mjs`](fakephone.mjs)** joins, prints everything the TV says, and taps A every 5 seconds until its time is up. The smoke test: does a phone get a seat, does it keep it between games, what does the TV tell it when a game starts or ends.

```
node tests/device/fakephone.mjs http://<tv address>:<port>/<secret>/ Tester 60
```

**[`ctlphone.mjs`](ctlphone.mjs)** plays a fixed list of steps from the command line. The one to put in a script.

```
node tests/device/ctlphone.mjs http://<tv address>:<port>/<secret>/ Tester 2s b13 b13 b0 h0:900 end
```

**[`livephone.mjs`](livephone.mjs)** is the same, driven by hand: it watches a file, and every line you append is one press. Use it when you want to press, look at the TV, and decide what to press next.

```
node tests/device/livephone.mjs http://<tv address>:<port>/<secret>/ Tester taps.txt
echo b0 >> taps.txt
```

The rest open the real page in a headless Chrome at phone size, so they test the page too. They need a local Chrome.

**[`padtest.mjs`](padtest.mjs)** joins and touches a pad's controls by their label, printing what the page sent for each one. This is how you check that a console's pad has the right buttons wired to the right numbers. It proves what left the phone, not that the game reacted. When a pad has the same label twice (two `Stick`s), `Stick#2` is the second one.

```
node tests/device/padtest.mjs http://<tv address>:<port>/<secret>/ A wait:1500 Start drag:Stick:40:0 drag:Stick#2:0:40
```

**[`padrun.sh`](padrun.sh)** wraps it into one console's pad end to end: start a game on the TV, open the phone QR, read it, run `padtest.mjs`, take before and after screenshots, quit without saving. Needs Debug mode for the start hook. Its key paths are for the game menu with Game and Party tabs: the QR through the Party tab's first free seat, Add player, A phone; the quit through the bottom of the Game tab and the "Quit without saving?" question. They assume the host alone, player 2 free and nobody asking to join (the header says each step; override with `QR_KEYS`, `QR_CLOSE_KEYS`, `QUIT_KEYS`). It stops without pressing more keys when the game isn't in front or the screenshot holds no QR ("NO QR"), and says "STILL IN THE GAME" when the quit keys didn't end it. You still have to look at the screenshots to know the game reacted.

```
tests/device/padrun.sh <rom id> n64 A wait:1500 Start wait:1500
```

**[`lanphone.mjs`](lanphone.mjs)** is for in-browser games: the fake phone holds a control while the script asks the game page on the TV which gamepads and pressed buttons it sees. The only tool that looks at both ends of that path. Needs Debug mode and `loop.ps1 connect`, and the game menu closed (controllers are suspended while a menu is open).

```
node tests/device/lanphone.mjs http://<tv address>:<port>/<secret>/
```

**[`dbg.mjs`](dbg.mjs)** is for when joining itself fails: it presses Play and then prints what the page knows about itself: its seat, whether it is waiting, counts of what it sent and received, its console output and errors. Made for the phone page of a guest's TV reached through `adb forward`.

```
node tests/device/dbg.mjs http://localhost:<port>/<secret>/
```

**[`phonepage.mjs`](phonepage.mjs)** needs no TV at all: a pretend hub on localhost serves `app/assets/phone.html` and the pads with made-up data, and you get screenshots of the join view, share view, pad, pad menu and chat. Run it after touching the phone page or regenerating the pads, before installing anything. It proves layout and that the scripts run. It proves nothing about seats or presses.

```
node tests/device/phonepage.mjs app/assets tests/device/shots full
```

**[`faces.mjs`](faces.mjs)** also needs no TV, and covers every controller face in both sets: the sideways faces through `phone.html` on a pretend hub, and the upright faces through `touchpad.html` the way the app loads them, at 390 and 820 wide. Each control is pressed (a D-pad on all four arms, a stick moved and clicked, a trackpad tapped and slid) and what the page sent is checked against the control's idx in the face's json. One line per family, a summary, exit 0 when all match. Run it after regenerating the faces or touching `pad_touch.js`, `phone.html` or `touchpad.html`. It proves a touch on each drawing sends the right number; it proves nothing about a real phone's screen, the seat or the game. Home sends `b,16` on both pages here: the app, not the page, turns it into the game menu. In the app held sideways it also names, as a note, any control (not a shoulder) drawn in the cameras' corner, where friends' camera tiles cover the top right. Three more views are measured without pressing ("fits" in each line and in the summary): the phone page and the controller-only screen on a 16:9 phone (667x375), where nothing drawn may end past the left or right edge, and the app over a 4:3 game on an 800x360 phone, where no control may lie on one of another hand.

```
node tests/device/faces.mjs app/assets tests/device/shots
node tests/device/faces.mjs app/assets tests/device/shots --family GameCube --set tall --shots
```

**[`touchmode.mjs`](touchmode.mjs)** checks Touch (the bar's button for DS, 3DS, Switch and Vita) on the phone page, with the same kind of pretend hub, and on the app's controller screen (`touchpad.html` with `{solid, surface}`, sideways and upright, a stand-in `ArcadePad`): Touch shows (and not on SNES), turns the controller area into one surface, a drag sends `m,dx,dy`, a tap `mb,1` then `mb,0`, a finger kept still then dragged holds `mb,1` through the drag, and Touch off brings the face back. The DS sends its own pointer instead: the right stick (`a,2` / `a,3`, back to 0 when the finger stops) and button 7 (R2). `node tests/device/touchmode.mjs app/assets [--shots <dir>]`; ports 8768 and 9340. It does not exercise RomM's copy (room frame `0x56`), `PadActivity`, the TV's ring or the seat.

**[`padcams.mjs`](padcams.mjs)** checks the phone page's camera strip (the pictures shown while playing, on the https copy) against every sideways face, with no TV and no stream server: the same kind of pretend hub, made-up tiles (a friend; you and a friend; you and three friends) at six sideways phone sizes and two upright ones. Every tile must stay inside the face and below the bar, cover no drawing, hold no face px that `pad_touch.js`'s own rules give to a control, and real touches on it must send nothing; the waiting note must not overlap it. Per size it prints how many tiles showed and their height in face px (`4@60`, or `3/4@36` when one gave way). Run it after changing a face, `pad_touch.js` or the strip in `phone.html`. It says nothing about real pictures coming and going or a real phone's notch.

```
node tests/device/padcams.mjs app/assets
node tests/device/padcams.mjs app/assets <scratch>/padcams --family N64 --shots
```

**[`check_faces.py`](../pads/check_faces.py)** is the quick one with no browser at all: it reads both sets of faces and checks that the sideways and upright face of a family have the same controls, that every drawing stays on the stage and is big enough for a thumb, that nothing overlaps, that every point of a drawing presses its own control under the touch rules, and that `pad_index.json`, the idx values and the key names agree with the app. `-v` adds the numbers per face; `--map F` only prints what each control of family F sends and checks nothing. It cannot tell how a face feels or what a game does with a button.

```
python tests/pads/check_faces.py
python tests/pads/check_faces.py -v --family N64 --set tall
python tests/pads/check_faces.py --map GameCube
```

**[`servercopy.mjs`](servercopy.mjs)** needs no Chrome and no TV, and answers "is the phone page on the server up to date?". RomM serves its own copy of `phone.html`, `friend.html`, `pad_touch.js`, `pad_index.json` and the sideways faces (the https page a game's phone code points to), and that copy goes stale whenever they change here. It fetches each of those files from the server with a plain GET and compares it with `app/assets` (SHA-256, line endings aside; `release.ps1` runs it and refuses a stale copy): one line per file, `same`, `DIFFERENT` or `missing (HTTP 404)` (or `missing (got a web page, HTTP 200)` when the server answers a missing file with a page), then a summary; it exits 1 when anything is not the same. It never uploads: uploading is a change to the server and needs the owner's yes first (the command is in `.claude/OPERATOR.local.md`).

```
node tests/device/servercopy.mjs https://<romm address>/arcade-tv/ app/assets
```

**[`sdl_pads.py`](../server/sdl_pads.py)** and **[`sdl_watch.py`](../server/sdl_watch.py)** run on the server, not this PC (no Chrome), and look at the other end of the path: inside a stream seat, as SDL (what most emulators read pads with) sees it. `sdl_pads.py` lists the seat's virtual pads (four, Xbox 360 pads); `sdl_watch.py` prints, for a number of seconds (default 14), which pad moved and which SDL button, hat or axis: `opened 4`, then lines like `4.7 pad0 buttons=[1] hat=0 axes=(...)`, then `end`. Axes are in tenths of full travel, -10..10: up and left are negative, and a trigger rests at -10 (it reads 0 until the phone first sends it). Seen so far: A is button 0, B 1, X 2, D-pad down hat 4. Use them when a game ignores a press that `padtest.mjs` shows leaving the phone. They only read (a short python process in the seat, nothing written). The four pads are always there, idle seat included; presses only arrive while someone streams from that seat, so run `sdl_watch.py` during a stream. Fewer than four pads means SDL found none: the input hook did not load (check the `LD_PRELOAD` part) or the seat is broken. Run from the PC as one ssh call to the server host; the ssh alias and the seat container names are in `.claude/OPERATOR.local.md`:

```
ssh <server host> "docker exec -i -u abc -e LD_PRELOAD=/usr/lib/selkies_input_interposer.so:/opt/lib/libudev.so.1.0.0-fake -e HOME=/config -e XDG_RUNTIME_DIR=/config/.XDG <seat container> /lsiopy/bin/python3 - 20" < tests/server/sdl_watch.py
```

They prove what reached the seat, not what the emulator has mapped those numbers to.

**[`fingers.mjs`](fingers.mjs)** puts the two ends together: with a game running in the app on a phone emulator (Debug mode on, controller shown), it presses every control of the face with real touches (`adb input swipe`; stick drags as `input motionevent` steps, held at full travel, on Android 11+), upright and then sideways, while `sdl_watch.py` runs in that game's seat, and prints per control what reached which pad: `ok`, `BAD` with what came instead, or `--` for keys, mouse and trackpad (the watch sees only pads). Home is pressed last on each side: it passes when the event log gains `Game menu: Home on a touch controller` and nothing reached the seat; Back (`adb keyevent 4`) then closes the menu (upright, the screen turns sideways for the menu and back). It reads the face, the player and the seat from the event log, takes a picture of each side, writes `<name>.json` with the raw seat record, and exits 1 on any `BAD`. About a minute per side. Run it with `MSYS_NO_PATHCONV=1` from Git Bash, or Bash turns `/streaming` into a Windows path; give the out dir as `C:/...` then (a `/c/...` one lands in `C:\c\...`). The seat container names and the ssh alias are in `.claude/OPERATOR.local.md`.

```
node tests/device/fingers.mjs <adb serial> <out dir> --ssh <server host> --seats /streaming=<seat 1>,/streaming2=<seat 2> [--sides tall,wide] [--name label]
```

Start the emulator with `-feature -HardwareDecoder` (the app then decodes in software inside the phone): with the
emulator's own decoder, which runs on the PC's graphics chip, long runs crashed it and lost touches; without it every
control on every console landed (Switch is the exception: test it with the feature on, see the `arcade-pads` skill).
Before reading a `BAD` as the app's fault, re-run that family: on a busy PC the emulator's `adb input swipe` can take seconds instead of its 900 ms, and the emulator's graphics can stall (an "isn't responding" with the app's drawing thread waiting on the emulator's GPU pipe). A `BAD` that moves to another control on the next run is the emulator; one that stays put is real. A stick drag that "got nothing" while the seat's record shows its axis at 1 or 2 (tenths) was a swipe that stalled and lifted early: the page never saw the far end (2026-12-10); the motionevent steps fixed that.

What none of these can tell you: how a pad feels under a thumb, touch on a real phone's browser, or voice and camera (those are in the app on the friend's own phone now, not on this page).

## Do messages and parties behave?

Messages, invites and parties travel through one shared room on the server (a RomM netplay room, the "hangout"). These two join that room without being an app. Both need `ROMM_URL` and `ARCADE_TOKEN_FILE`, and at least one real device with the website sign-in that has opened the room. Finding and joining the room is in [`lib/hangout.mjs`](lib/hangout.mjs) (`twodevices.mjs` uses it too), with the room's name as a constant that must match `Hangout.NAME` in the app.

**[`listener.mjs`](listener.mjs)** sits in the room silently and prints everything that reaches it. Messages are addressed to named people, so while two devices write to each other it should see nothing but the notes meant for everyone: in the room only a newcomer's first `here`, and privately (sent to each connection, the listener's too) `here` beacons, `party-open`, `party-closed` and `game-over`. Anything else is a leak. It proves what a third member receives, not what the two devices show.

```
ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<token file> node tests/device/listener.mjs 180
```

**[`fakeold.mjs`](fakeold.mjs)** joins under a name you choose, and with `old` announces itself the way a version before 0.24.0 did. A real device should then refuse to message or invite that name and say it needs a newer app. It proves the sender's check, not what a real old version would do.

```
ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<token file> node tests/device/fakeold.mjs 180 Oldie old
```

**[`fakefriend.mjs`](fakefriend.mjs)** is a friend on another RomM server, played from a script (what `Friends` does in the app): `accept <link>` opens a friend link from a device's Add friend, `online`, `say <text>`, `invite <link>` and `remove` then act as that friend. `host` plays the link's maker; a script can't open a netplay room (RomM wants its website sign-in), so it sits in a room an app opened and publishes that. Two of them on two servers run a whole add, hello, message, invite and remove. It never prints a token or a key; what it keeps between runs is in the temp folder (`FRIEND_STATE`). The file's head has the commands.

```
ROMM_URL=http://<the friend's romm> ARCADE_TOKEN_FILE=<token file> node tests/device/fakefriend.mjs accept "<the link the device shared>"
```

**[`partydoor.mjs`](partydoor.mjs)** is a made-up person who was never invited. Start a party on a device and set it to Open; the script learns its id, then asks you to make it invite-only, knocks, and writes in its chat. It ends with `PARTYDOOR OK` when the host said no (`party-refused`) and never listed it.

```
ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<token file> node tests/device/partydoor.mjs Mallory
```

**[`twodevices.mjs`](twodevices.mjs)** is one made-up person on two devices against a real party: one joins, the other stays out and answers the way an idle device does. It ends with `TWODEVICES OK` or says what dropped the person. Start a party and set it to Open on a device first.

```
ROMM_URL=http://<romm address> ARCADE_TOKEN_FILE=<token file> node tests/device/twodevices.mjs Zed
```

For the rest (a party from invite to game to quit) there is no shortcut: two devices on two accounts, driven with `tv.sh tv ...` and `tv.sh emu ...`, with `ui.sh` to tick the right person in a picker.

## Does the stream protocol work?

**[`selkies-probe.mjs`](selkies-probe.mjs)** connects to a stream room from the PC the way the native player does and logs the handshake and the frames by type. Use it when the question is about the server's side of the conversation, with no TV in the way. You have to claim a session first and pass its token.

```
node tests/device/selkies-probe.mjs <origin> <token> 10
```

**[`seatplay.py`](../server/seatplay.py)** does the whole round on its own: claims a game as the test account, connects with the probe, presses keyboard keys or moves the mouse in rounds, and takes the seat's own picture after each round, then saves and quits into the test account's slot. Use it for "does this keyboard game take the keys" or "does this seat fix show", with no device in the way. The server address, the https origin, the ssh alias and the token file come from the environment (`ROMM_URL`, `ROMM_ORIGIN`, `SEAT_SSH`, `TOKEN_FILE`; values in `.claude/OPERATOR.local.md`). Key names work in a round (`tap:Return`, `tap:F1`, `tap:space`).

```
python tests/server/seatplay.py "manic miner" zxs shots/mm --keys "tap:space;tap:Return|wait:500|tap:Right"
```

**[`wscapture.mjs`](wscapture.mjs)** (reference only) looks at RomM's own **web** stream player inside the app's web view and records what it sends and receives: the reference for how the web player behaves, kept from when the native player was built against it. It says nothing about the native player, which reports its own numbers in the app's event log ("Native stream ended ...") and stats overlay.

**[`slowguest.mjs`](slowguest.mjs)** answers "does a guest that can't keep up spoil the host's picture?": one test account hosts a real game, a second joins and in turn keeps up, asks for keyframes, sits on a slow line or stops reading, and the host's frames are timed in each phase. About three minutes, no device; it ends the game without a save state. It sees what reaches the host's network, not what a TV's decoder makes of it.

```
ROMM_URL=http://<romm address> ROMM_ORIGIN=https://<away address> TOKEN_FILE=<host's token> TOKEN_FILE2=<guest's token> node tests/device/slowguest.mjs <rom id> 10 alone,key1.5,slow1500,frozen,alone
```

## What does the app show when the server misbehaves?

**[`faultproxy.mjs`](faultproxy.mjs)** sits between a device and the server and, on a typed command, slows the traffic, holds it, cuts every connection, refuses them all, or (`fail` with `only <path>`) drops just the matching calls while the rest answer. It is how you get to see "no picture", "connection lost", slow game rows and "server unreachable" without breaking the real server. Point the **emulator** (signed in as the **test account**) at `http://10.0.2.2:8899`; the app treats that as a new server and asks to sign in again. Plain http only: it cannot stand in front of an https address.

```
node tests/device/faultproxy.mjs romm.example.com 80
slow 1500
only /api/roms
cut
```

**The game's stream through it** (the emulator only): the stream goes to the server's https address, so the proxy also
listens on 443 and passes those bytes on untouched (`--also 443=<server>:443`), and **[`fakedns.mjs`](fakedns.mjs)**
answers the https name with this PC (`10.0.2.2`) for an emulator cold-started with `-dns-server 127.0.0.1`. Then edit the
emulator's server: home address `10.0.2.2:8899`, away address the https one ("A different RomM?" may come up: Save and
sign out, then sign the test account in again with the `--es token` start hook). Every route, the stream's home route
and its reconnects by name, then passes the proxy. `only raw` picks the https side alone, so `mute 12000` there gives a
stream that connects but never shows a picture ("No picture" at 10 s) while RomM's calls still answer; `cut` with
`only raw` drops the stream and rooms only. Put the home address back after (and sign in again if asked).

```
node tests/device/fakedns.mjs romm.example.com 10.0.2.2
node tests/device/faultproxy.mjs <server address> 80 8899 --also 443=<server address>:443
emulator -avd <tv avd> -dns-server 127.0.0.1 -no-snapshot-load
```

## How do I take pictures that show nobody's real games?

**[`demolib.py`](demolib.py)** is a stand-in RomM server with a made-up library, for screenshots that go on GitHub or a store page. It sits in front of a real RomM server, only reads from it, and rewrites the answers: invented game names, descriptions and studios, drawn covers and screenshots, neutral console names ("16-Bit", "Pocket"), a user called "sam", a library a sixtieth the size, nobody playing, no messages. Anything the app tries to change is answered by the stand-in and never reaches the real server. The app signs in with "Approve with a code", which is accepted at once.

```
set ROMM_URL=http://<server>:<port>
set ROMM_TOKEN_FILE=<file with a bearer token of an ordinary account>
python tests/device/demolib.py            # port 8099; on an emulator the address to type is http://10.0.2.2:8099
```

Use a device that is not signed in to the real server (a fresh emulator), and install the published version first, or the top bar shows "Update ready". Look at every picture before publishing it: a field the stand-in does not know to rewrite shows as it is.

## Does the bundle for Google Play give a working app?

**[`bundle-check.ps1`](bundle-check.ps1)** takes `YosemiteArcade.aab` (`.\build.ps1 -Bundle`), makes the app Google Play would make from it, installs it on the device in `ADB_SERIAL`, starts it and reads the crash log. It also checks that the installed app has no permission to install downloads. Run it before every upload: a bundle is packed by other rules than the APK and can be broken on its own. It leaves the store copy installed, so use an emulator, not the TV.

## Is the installed build healthy?

**[`after-release.ps1`](after-release.ps1)** only reads: crashes Android still remembers, the error lines from the app's own event log, memory (with how many screens and web views are alive, which is where a leak shows), and the slow-frame share since the app started. `-Record <file.csv>` appends the numbers so the next pass has something to compare with. Run it after a release and after a long play session. The log holds times without dates, so old errors stay listed until the log rolls over.

```
.\tests\device\after-release.ps1 -Serial <adb serial> -Record design\numbers.csv
```

## Did RomM change under us?

**[`romm-drift.mjs`](romm-drift.mjs)** compares the server's version, the parts of its API the app uses, and the stream config's capability fields with the snapshot in [`romm-drift.json`](romm-drift.json), and lists what is new, changed or gone. Run it after every RomM update; `--update` saves the current state as the new snapshot. The stream config part is skipped unless a signed-in page of the app is reachable on port 9222. It tells you a field moved, not whether the app copes.

```
node tests/device/romm-drift.mjs http://<romm address>
```

## Did a mechanical code move lose anything?

**[`cmpstr.py`](cmpstr.py)** compares every string literal in the old version of some Java files (from git) with the ones in the files as they are now. Use it before committing a class split or any scripted move. It exists because a split once rewrote text inside strings, compiled cleanly, and left a feature dead. It sees string literals only: not names, numbers, or the order things run in.

```
python tests/device/cmpstr.py --old app/java/com/yosemite/arcade/StreamActivity.java \
       --new app/java/com/yosemite/arcade/StreamActivity.java app/java/com/yosemite/arcade/StreamParty.java
```
