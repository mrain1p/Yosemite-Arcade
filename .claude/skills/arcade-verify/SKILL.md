---
name: arcade-verify
description: Install a Yosemite Arcade build on the TV, Fire TV or an emulator and actually exercise a change there — adb keys, screenshots, the app's event log, DevTools on the WebView — with the device traps that make this slow. Use after any change under app/, before any release, and whenever asked to check, test or look at something on a device.
---

# Verify a change on a device

A build that compiles is not verification. Install it, drive the flow, report what you **observed**: the
screen, the log line, the number. If you did not run it, say you did not run it.

Device addresses, adb serials and which account each device is signed in as are in
`.claude/OPERATOR.local.md`. `$TV`, `$FIRE`, `$EMU`, `$PHONE` below mean those serials.

## The loop

1. Build: `.\build.ps1` (output `YosemiteArcade.apk`). Compile-only: `tests\check.ps1`.
2. Install and start: `tests\device\loop.ps1 install` (env `ADB_SERIAL` picks the device), or
   `adb -s <serial> install -r YosemiteArcade.apk`, then start `.StartActivity` (the app opens in the library).
3. Drive with **keys**: `adb shell input keyevent KEYCODE_DPAD_DOWN|DPAD_CENTER|BACK`; hold:
   `input keyevent --longpress KEYCODE_BACK`. `tests\device\loop.ps1 keys ...` and `tests/device/d.sh` wrap this.
4. Look: `tests\device\loop.ps1 shot NAME` (never `exec-out ... >` in Windows PowerShell: it mangles the
   picture). For a dialog's text without a picture, `tests/device/ui.sh`.
5. Read the app's own event log (works on release builds; the file is there only while Debug mode is on, and
   switching it on writes the kept history):
   `adb shell cat /sdcard/Android/data/com.yosemite.arcade/files/debug-log.txt`; errors only:
   `grep -E '  (ERROR|CRASH|NETWORK)  '`. Live (Debug mode on only: off, the app writes no `ArcadeTV` lines to logcat): `adb logcat -s ArcadeTV chromium:* AndroidRuntime:*`.
   Each stream leaves one line: `Native stream ended (...)` with frames, sound delay and dropouts.
6. Compare a redesigned screen with its render in `design/redesign/renders/` (trust the boards for colour).

Which tool answers which question: `tests/device/README.md`.

## The UI tests (emulators, no server needed)

`python tests/ui/run.py emulator-<port>` runs the app against a pretend RomM with a made-up library
(`tests/ui/README.md`): first run and sign-in, the tabs, search, a game's page, settings that change behaviour, a
server that stops answering. Ten on a TV emulator, six on a phone one, about 15 minutes for a TV.

- Run them after a change to the first run, sign-in, the library, Search, a game's page or Settings, and add one
  when you fix a bug a player could hit there.
- **Emulators only, and only a throwaway one**: they wipe the app's data. `arcade_shots` (TV) and `arcade_ui_phone`
  are for this; never `arcade_gtv` or `pickwick_phone`, which hold the test accounts' sign-ins.
- They do not start a game or a party. For those, the device tools below still apply.

## Before pressing anything

- **Check what is in front.** `adb shell dumpsys window | grep mCurrentFocus | tail -1` (the TV prints two
  lines; the last is the real one). The TV's screensaver is not dismissed by `KEYCODE_WAKEUP`, and keys then
  land in its settings.
- **Wait a second between `am force-stop` and `am start`**, or the TV's launcher stays in front.
- **Never `adb shell input tap`.** It puts the device in touch mode: nothing is focused and OK "does nothing".
  One D-pad key leaves touch mode. (On the phone emulator taps do work: use them there only to test touch.)
- **Never assume `emulator-5554`.** Other sessions start emulators too, also of other projects (`pickwick_tv`), and
  the next one started gets the next free port. Start yours with `-port <n>` and check `adb -s <serial> emu avd name`
  before the first install or key. An install and taps meant for the phone emulator once landed on another
  project's TV emulator (2026-12-15).
- **One driver at a time.** A background script that is still running will fight the next one for the device.
  Wait for its completion notice before starting another.
- Someone may be using the TV. If another app is in front, don't take it over; say so.
- **Another session may be using the device or a seat.** Before an install, a force-stop or a game on a seat,
  ask the other sessions (`ListAgents`, then a message) whether they hold it and how they mark it (they have used
  a lock folder: `mkdir` takes it, `rmdir` frees it). An install over someone's test build closes their app
  mid-check. The app already in front on a TV you did not start is the sign to stop and ask.

## Traps already paid for

- **A long OK can join Michael's game.** The emulator sits in the same hangout as his TV. While he plays an open
  game, a "michael is playing · Hold OK to join" corner card comes up for 15 s on whatever screen is in front, and a
  `--longpress KEYCODE_DPAD_CENTER` meant for the screen joins his game as a guest (2026-12-12: it took player 1 for
  40 s). Open menus by moving to their button and a short OK; before any hold, look first (`tv.sh` or a screenshot)
  and wait out any card.

- **Injected controller presses** (`adb shell input gamepad keyevent KEYCODE_BUTTON_A`) come from a virtual
  device and are rejected as "not a controller" unless the app's **Debug mode** is on (Settings → Updates &
  about). With debug off, only a real controller exercises `PadBridge`.
  On the Fire TV (Fire OS 6) `input` drops the last argument when a source is named and knows no key names:
  `input gamepad keyevent 96 0` sends A (96); `input gamepad keyevent KEYCODE_BUTTON_A` fails.
- **An injected press lasts a few milliseconds.** Emulators that read the pad once per frame (Eden, seen with
  Switch) miss it most of the time, which looks like "input is dead". Hold it instead:
  `adb shell input gamepad keycombination -t 400 KEYCODE_BUTTON_B KEYCODE_BUTTON_B` (the same key twice).
  `--duration` is not known to the TV's `input`. To see what reaches a seat, poll its virtual pads with SDL
  under the seat's `LD_PRELOAD` (interposer + fake udev) on that seat.
- **RomM's website in another language** (to test the page layer): with an in-browser game open and DevTools on the
  WebView, set `localStorage["user:<id>:settings.locale"]` to `de_DE` and fire a `storage` event for that key (without
  the event RomM writes the old value back when the page leaves). The next game start is in German. Set it back to
  `""` after. Nothing on the server changes.
- **Git Bash rewrites an argument that starts with `/`** (`--seats /streaming=...` reaches node as a Windows path):
  run with `MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL="*"`.
- **`YosemiteArcade.apk` in the main folder can be weeks old** (releases are built in worktrees). After every
  install read the version back (`dumpsys package com.yosemite.arcade | grep versionName`); for a released version
  take the file from the release (`gh release download v<version> -p "*.apk"`). A stale build made `fingers.mjs` report
  presses on the wrong buttons: it compares with today's face files (2026-12-11).
- **Debug-mode start hooks** (fresh start through `.DebugStart` only, so force-stop first: `adb shell am start -n
  com.yosemite.arcade/.DebugStart --es ...`; sent straight to `.StartActivity` they are ignored, so no other app on
  the device can use them):
  `--ei rom <id>` opens that game's page; `--es token <token>` signs in with a bearer token;
  `--es playing 'Name|Game|romId|platform|container'` fakes a "playing now" entry.
  `--ez party true` opens a party of the device's own about 8 s in (the app itself only starts one by
  inviting someone who is online).
  `--es codec h265enc|av1enc` makes this device's next games ask the seat for that picture format (until the
  app is stopped); `--es codec auto` lets them choose H.265 by the device's own trial (`CodecChoice`, off for
  players). `--es sound slowfirst` opens a game's sound on the TV's slow output first, so the move
  to the quick one can be watched (`Stream sound: the fast sound output is free: moved to it`);
  `--es sound slow` keeps it there, which brings up the "Sound delayed" notice.
  `--es settings '{"video_streaming_mode":true}'` sends those SETTINGS keys to the seat over the app's own (Turbo,
  crf, paint-over trials; '' clears; a `video_crf` trial needs a seat restart after). `--es probe
  "n=20,keys=down/up,region=x0:y0:x1:y1"` sets what the press-to-picture probe does: in a running game
  `adb shell input keyevent KEYCODE_F12` starts it (about 1 s a press), F12 again stops it; read the result from the
  event log (`press to picture over N presses`). Put the game on a screen whose cursor moves with the keys (a
  pause menu) first; the region keeps an animated corner out.
- **Reading the press-to-picture probe.** About 1.7 s a press. It learns the picture for 600 ms before each press,
  so a cursor that spins or blinks in its place is fine; "N left out (the picture moved by itself)" are presses whose
  picture changed before an answer could have come. Compare medians of 40 presses or more: two runs of the same
  game agree within a few ms (Fire TV, Mario Kart 64's pause menu, 2026-12-14: 143 and 142 ms). A game's own
  answer time is in the number (that menu runs at 30 fps and answers in about 80 to 110 ms on the seat alone), so
  compare only the same game on the same screen, and never read the number as "the app's delay".
  **Look at the screen first** (`screencap`): the probe times whatever changes. A run on a screen whose keys do
  nothing reads the screen's own blinking (Mario Kart's Game Select: 70 ms on two presses of three, 600 to 900 on
  the third, mean 300), and a "Resume" that lands somewhere else than last time puts the game on another screen
  without a word. Start from a named save state, check the log's `from state N`, and check paused against running
  by two screenshots of something that counts (a race timer).
  With no controller the probe presses as the remote does: on a TV `input keyevent 85` (⏯) is Start, and the first
  remote press of a game only makes the pad, so it may take two. An injected `input gamepad` press before that
  takes player 1 as a controller and the remote's keys then go nowhere.
- **The PC may be on Wi-Fi** (`netsh wlan show interfaces`). Then the emulators stream over that Wi-Fi (stalls,
  "no picture", seconds of delay), adb to the TVs drops mid-run, and nothing measured through the PC is a wired
  comparison. Take numbers on the TVs themselves, with the PC only pressing the start key.
- **One account, one game per console.** The Fire TV and the Streamer are signed in as the same person: a second
  start of the same console answers "Your game is running on another device". Back out of it; don't run both.
- **A test game left running is saved.** When the device sleeps, adb drops or a script dies, the server ends the
  game by itself about 2.5 minutes after the stream drops, WITH a save state, which then leads that person's
  Resume. End every test game yourself (Quit without saving), and check each focus by its whole text before OK:
  "Save and quit" is also the start of "Save and quit it" on the running-elsewhere card.
  The Fire TV sleeps when its TV is switched off and drops off Wi-Fi with the game still up; adb can't reach it
  then, so that game can't be quit from here (twice on 2026-12-13/14, each left a save state on the owner's
  account). On a device signed in as the owner: keep a game to the minutes a run needs, never queue a series late
  in the evening, and after any dropped run read that game's save states and tell him what was added.
- **`--longpress`** sends down, one repeat flagged long-press, then up at once. Code that waits on a timer
  never sees it; honour `FLAG_LONG_PRESS` too.
- **The emulator quick-boots from a snapshot.** An install made on top is lost on the next boot unless the
  snapshot is saved. Start once with `-no-snapshot-load`, install, let it save on exit. Its pictures decode
  with glitches (software decoder) and its WebView is old; neither is a TV problem. Airplane mode and
  `adb emu network delay` do not cut its network.
- **The phone emulator**: start with `-no-snapshot-save`; `adb emu avd hostmicon` gives it the PC's mic.
  For streams, add `-feature -HardwareDecoder`: its own H.264 decoder works on the PC's graphics chip, and hours of
  video with it crash the emulator ("bad color buffer handle", or an access violation in `qemu-system-x86_64` in
  Windows' Application log) and slow it until touches go missing. Off, the app uses the phone's software decoder
  and runs clean. Switch's loading screen then ends in "No picture"; test Switch without the flag.
  After a crash the next start waits forever on a crash-report question that adb never sees: press
  "Don't send" through Windows UI Automation (its window belongs to `qemu-system-x86_64`), and start it with
  `-no-snapshot`. The app and its sign-in survive.
- `uiautomator` reports the party-call web view as focused when it is not. Use a screenshot.
- `dumpsys audio | grep CONTENT_TYPE_SPEECH` lists history lines too: count only `state:started`.
- Android freezes cached apps after about 10 s in the background (the Home button). Anything that must stay
  connected there needs the foreground service.
- A frozen app leaves a record: `adb shell dumpsys dropbox --print data_app_anr`. Fire OS 6 has no crash
  buffer: use `logcat -s AndroidRuntime:E ArcadeTV:*`.
- **The Fire TV's app tile is not the app's picture of the moment.** Fire OS 6 shows a sideloaded app's icon,
  never its banner. In "Your Apps & Channels" the tile is blank after every update until the Fire TV restarts,
  then shows the icon it saved at first install. Home's "Recently used apps" shows the current icon; judge by
  that. Its screenshots are 3840 wide.

## The WebView (in-browser games and RomM's website)

Debug mode on, then:
`adb shell cat /proc/net/unix | findstr webview_devtools_remote` →
`adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>` →
`node tests/device/cdp.mjs [--watch MS] [--file F.js] "expr"` runs JS in the page and prints its console and
route changes. `tests/device/profile.mjs N` takes a CPU profile while you drive.
`java -cp libs\zxing-core-3.5.3.jar tests\device\QrRead.java shot.png` decodes an on-screen code.

## Streams

- End a test stream without saving: `DELETE /api/streaming/sessions/<platform>?save=false` as that user.
- Hold a seat busy for a test: `POST /api/streaming/sessions {rom_id, multiplayer: false}` with the test
  account's token, and release it after. RomM takes the first free seat.
- The seat's own log shows launches, emulator exits and refused input (`DENIED`): see `arcade-diagnose`.
- No long soak runs: a short session plus the log line says more than thirty minutes of watching.

## What only a person can check

Real controller feel, a real phone's touch, how sound actually sounds, echo with real microphones. These go
on `design/untested.md` with what a pass looks like; don't mark them done from a simulation.

## What counts as done

Name what you saw: the screen that showed, the log line, the measured number, and the device it was on.
Then list what you could not check and add it to `design/untested.md`.
