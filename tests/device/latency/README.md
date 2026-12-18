# Press-to-picture latency runs

Measures, on a real TV, the time from a button press to the picture changing: our app against Moonlight and Steam
Link, with the same game, the same TV and the same menu. No camera. First used 2026-12-18 (results in
`design/history.md` and the README's "How fast is it?").

## How it works

- **The TV times itself.** `screenrecord --bugreport` records the TV's own screen at 640x360 and stamps every frame
  with the TV's clock. `Presser` (run on the TV through adb) makes the presses and writes the same clock at each one.
  So press and picture are on one clock, and the TV's own decoding is included. What is **not** included: the
  controller's own radio hop, and the TV panel's own delay (the same for every app on that TV).
- **The test (since 2026-12-18):** Mario Kart 64 running, RetroArch's Quick Menu open over it, cursor on "Resume".
  Odd presses move it down, even ones up. A crop over the top row tells where the cursor is (darker when selected:
  `UPPER_BRIGHT=0`); a press's delay is the time to the first frame with the cursor on its new row. 40 presses, one
  a second. The game's own pause menu (the first scene, still used for game-side settings) reacts 25–30 ms slower.
- **Our app:** `Presser key` injects real key presses (D-pad Down 20 / Up 19, as the TV remote sends them) into the
  app, which sends them to the seat over its own stream socket. Play/Pause (85) is Start. The app's whole input path
  is in the number.
- **Moonlight, Steam Link:** their apps ignore injected presses (they take only real controllers). So `Presser udp`
  sends each press over the network to `presslisten.ps1` on the game PC, which presses the key there. Their own input
  path is replaced by a UDP hop of the same kind.
- **The game PC alone:** `localbase.py` presses on the PC and watches the PC's own screen, no streaming. Total minus
  this is what the streaming adds.

## A run

Needs: adb, a JDK, the Android SDK (`platforms;android-34`, build-tools 35), ffmpeg/ffprobe, Python 3 with numpy
and Pillow, bash (Git Bash on Windows).

1. Our app: start Mario Kart 64 from its page (Resume from the save state you use each time), Debug mode **off**,
   Picture & sound on Lowest delay. Pause with `adb shell input keyevent 85` (Play/Pause = Start), then
   `./lag.sh <tv> app-<tv> key "20 19" 40 24:22:212:186`
2. Moonlight / Steam Link: on the game PC, RetroArch with the same core, the seat's core options
   (`global_core_options`, `core_options_path`), the same state, and `presslisten.ps1` running in the signed-in
   session (a scheduled task with `/it`; UDP 47777 open on the home network). Start the stream, load the state, pause
   with `./lag.sh <tv> - send "<pc> 47777 S"`, then
   `./lag.sh <tv> moonlight-<tv> udp "<pc> 47777" 40 24:22:212:186`
3. A phone playing on its own screen: start the game the same way, pause with the on-screen Start, and tap the
   on-screen D-pad: `LAG_SIZE=272x640 ./lag.sh <phone> phone-wifi tap "<x down> <y down> <x up> <y up>" 40 <crop>`
   (screen pixels for the taps; the crop in the 272x640 recording). For mobile data, `adb shell svc wifi disable`
   with the phone on a USB cable, then `enable` after.
4. The PC alone: `python localbase.py 30 1.0 <x0> <y0> <x1> <y1> out.txt` in the signed-in session, with the box over
   the same menu row in that screen's pixels.

**Opening RetroArch's menu.** On the seat: add `network_cmd_enable = "true"`, `network_cmd_port = "55355"` and
`menu_pause_libretro = "false"` to its `retroarch.cfg` for the test (take them out after), restart the game, then
`docker exec -u abc <seat> sh -c 'echo -n MENU_TOGGLE | nc -u -w1 127.0.0.1 55355'`. On the game PC: the same three
lines in its RetroArch config; send `LOAD_STATE` then `MENU_TOGGLE` as UDP to `<pc>:55355`. Toggle twice to put the
cursor back on the top row. Then run as above with `UPPER_BRIGHT=0` and crop `40:8:190:40` (Steam Link's darker
picture: `40:8:190:36`).

The crop `24:22:212:186` is the upper menu row's cursor in a 640x360 picture of a 4:3 game filling the height. For
another game or layout, take a screenshot and pick a small box the cursor enters and leaves.

`lag.sh` prints the delays, median, p10 and p90, and adds a line to `results.txt` (not committed).

## Traps

- `input keyevent` takes a few hundred ms to start, at an uneven point: timing presses with it gave impossible
  values and a drift. `Presser` stays in one process and stamps the moment it injects.
- ffmpeg adds duplicate frames to a variable-rate recording unless told `-fps_mode passthrough`; the frame count
  then no longer matches `pts.txt` and the times slide. `lagread.py` passes it.
- `screenrecord` at full size manages ~5 fps on a TV; 640x360 keeps ~30.
- The clock stamp grows with the recording's longer side, and `digits.npz` knows it at 640: record an upright phone
  at 272x640, not 360x840.
- Steam Link on a Fire TV draws its picture where `screenrecord` sees only grey: it can't be timed this way.
- Keep the game running under RetroArch's menu (`menu_pause_libretro = "false"`): a still picture made Moonlight's
  cursor flicker for a frame at a time and made Steam Link look 30 ms slower.
- Test one TV at a time, the other asleep: a TV that had hung kept the other's Wi-Fi stalling for seconds.
- Moonlight with Apollo keeps the last session: choose Quit Session, then start the app again, so the state loads
  fresh.
- The clock stamp is read on 20 frames and the median kept; `lagread.py` stops if fewer than 12 agree within 10 ms
  (then add labelled stamps to `digits.npz`).
- On the PC, a console window or any other window in front takes the key presses; RetroArch must be in front.
  Moonlight on Apollo streams a virtual display, which the PC's own screen grab can't see.
- Runs vary between sessions by up to ~50 ms (the first Moonlight run gave 275 ms, the second 224 ms after the core
  options matched): compare apps within one sitting, and run each twice.

## RomM's web player (a phone's Chrome)

1. Start the game from RomM's page in Chrome on the phone (the paused-race save), upright, rotation locked.
2. `web/webrun.sh <serial> <label> 14:12:73:322` (crop for an upright Galaxy Z Fold at 272x640; check yours on a
   frame first). It forwards Chrome's debugger, adds a pretend gamepad inside the page (`web/webpad.js`), presses
   Down/Up 40 times and reads the recording as usual. The cursor must start on "Continue game".
3. Leave the page and end the game (from our app: Go back in, then Quit without saving), or the seat stays busy.

Trap: the page's own touch pad is hidden behind a toggle and its D-pad sits under A on a phone, so taps don't work.
Keyboard keys reach the page but the seat's RetroArch only takes gamepads.
