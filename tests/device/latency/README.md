# Press-to-picture latency runs

Measures, on a real TV, the time from a button press to the picture changing: our app against Moonlight and Steam
Link, with the same game, the same TV and the same menu. No camera. First used 2026-12-18 (results in
`design/history.md` and the guide's Latency page).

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

## What the number is (measured 2026-12-23)

`cal/calrun.sh <serial> <label>` puts a calibration screen on the device (one frame per press) and compares the
kit's reading, press by press, with the time the device itself says that frame was shown.

| Device | Injected press reaches the app | Recording shows a frame before the screen does |
|---|---|---|
| Google TV Streamer | 2-3 ms | 15 ms (14-15 on 40 presses; the same under a moving picture) |
| Fire TV Stick 4K Max | 3-4 ms | 9 to 14 ms (9 recording at 480x270, 13 with a moving picture, 14 at 640x360) |
| Galaxy Z Fold, 60 and 120 Hz | 2-3 ms | 9 ms (6-10 at 60 Hz, 5-15 at 120) |

So a kit number is the time to the device's composed frame; add the right-hand column (`SCREEN_LEAD=15`) for the
time to the device's screen output. On the Fire TV it moves a few ms with the recording size and the picture, so
measure it in the sitting it is used for. It is the same for every app on a device, so comparisons need no correction.
The TV set's own processing comes after that and only a camera sees it.

- `screenrecord --bugreport` at 640x360 slows a TV down while an app draws every frame itself: on the calibration
  screen with a moving strip a press took 42 ms (Streamer) and 35 ms (Fire TV) to arrive instead of 3, and the frame
  about 90 ms longer. At 480x270 or smaller: none (5 ms). A video stream is not touched (our app, same scene,
  alternated: 146 / 160 ms at 640x360, 152 / 153 at 480x270), nor is a phone. Time an app that draws its own picture
  at 480x270 (crops times 0.75, even numbers).
- Recording costs the stream a frame on the Streamer: the app's timer on RetroArch's menu read 67 / 63 ms with no
  recording and 83 / 83 with one (clock stamp or not, 480x270). That cancels the 15 ms lead above. On the Fire TV no
  cost showed (92 without, 81 with; its 2.4 GHz Wi-Fi moves more than that).
- `udp` presses (RetroArch's network command) read longer than a controller press: 119 / 118 ms on a real seat where
  the app's timer, recording on, puts a controller press's first changed frame at 66 to 83. RetroArch's menu also
  fades its highlight over about 80 ms, and the kit counts the cursor as moved up to 22 ms after the first change.
  So `udp` numbers compare apps; a player's own number is the app's timer plus the screen's share
  (`dumpsys SurfaceFlinger --latency` on the stream's layer: 26 ms on the Streamer, 30 on the Fire TV).
- The app's timer won't start while the emulator's menu was opened through the app. Open it from the server
  instead (`printf MENU_TOGGLE | nc -u -w1 <seat address> 55355`, with `network_cmd_enable` on for the run).
- The app's own timer (Debug mode, F12) stops at the first changed frame in the app; the kit waits for the cursor
  to count as moved. On a cursor that pulses or slides (Mario Kart 64's pause menu) the two differ by tens of ms and
  neither is wrong: compare them only on a menu whose cursor jumps (RetroArch's).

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
  (then add labelled stamps to `digits.npz`; `AGREE=10` accepts fewer over a bright, busy scene).
- `udp` presses leave from the device itself, so they need the server's home address: on mobile data without a VPN
  they reach nothing. There, time each app with its own presses (`tap` on our pad, `key` in Steam Link).
- A crop needs an even width and height. If every press is "skipped", the cursor is one step out of phase.
- A phone's screen rate is part of the number: read it during a run (`dumpsys display`, `renderFrameRate` of the
  screen in use; a Fold has two). `settings put system min_refresh_rate` does not move it while an app asks for a rate.
- Remote-style `key` presses don't move a game on a phone (the touch pad is the player): use `udp` or `tap` there.
- Before timing: our stats line and Debug mode off, the other RetroArch frozen (`pkill -STOP -x retroarch`, later
  `-CONT`), and at night mute at the source (`audio_mute_enable = "true"`): adb can't turn a TV's volume down.
- Phone sideways (`LAG_SIZE=640x272`): crop `30:6:222:30` for ours and Moonlight, `30:6:236:30` Artemis,
  `30:6:160:30` Steam Link, `30:6:222:38` the web player.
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

## Moonlight from the same server (`samehost/`)

The fair match: Moonlight streams from a test container on the stream server, beside the seats, with the seats' own
image, RetroArch, core and config, so only the streaming software differs. First run 2026-12-19 (a tie).

- **Why not the seat itself:** Sunshine captures Wayland only through `zwlr_screencopy`; the seat's own display offers
  `ext_image_copy_capture` only, and the seat has no `/dev/uinput`. So: a headless sway in a test container.
- **The container:** `samehost/latsetup.sh <idle seat> [carry]`, run on the server host with the kit and the bench
  state (`mk64.state`) in `/tmp/lattest-kit` (send the scripts with `tr -d '\r'`). It builds `arcade-lat-test` from
  the seat's **current** image, its mounts (read-only) and its RetroArch folders, including the broker's `broker.cfg`
  pacing keys (vsync off since image v0.18.0), so a seat update never leaves the test behind. `carry` keeps
  Sunshine's pairings, its unpacked AppImage, NVIDIA's Xorg files and Steam's home from the old container.
- **Order:** `latsway.sh` (display, 1080p60), `latrun.sh` (sound + RetroArch + state), `latsun.sh` (Sunshine), then
  `latlisten.py` (port 47777). Add the server in Moonlight by address; `latpin.sh <PIN>` pairs it. Open the Quick
  Menu with `MENU_TOGGLE` to port 55355, stream "Desktop", run `lag.sh <tv> <label> udp "<server> 47777" 40 40:8:190:40`
  with `UPPER_BRIGHT=0`.
- **Ours, same presses:** the network-command lines in seat 1's `retroarch.cfg` (back it up), the same bench state
  over the seat's `Mario Kart 64 (USA).state` (keep the original), `latlisten.py 47778 <seat 1's container address>`
  on the server, then `lag.sh ... udp "<server> 47778"`. Stop the test container's RetroArch meanwhile.
- **Traps:** the GPU's render node in the container is `renderD129` (Sunshine looks for 128; `adapter_name` and
  `WLR_RENDER_DRM_DEVICE` point both at 129, or Sunshine falls back to CPU copies). Sunshine aborts on its tray icon
  without `system_tray = disabled`. Its PIN API wants the pairing id from `GET /api/pin` and an `X-CSRF-Token`.
  `pkill -f <pattern>` over ssh can match its own shell and end the command: use `pgrep -f "[p]attern"`.
- **Cleanup:** `docker rm -f arcade-lat-test`, stop the listener, restore seat 1's `retroarch.cfg` and state, delete
  the test PC in Moonlight.

## Steam Link from the same server

Same container. Steam Remote Play captures X, so RetroArch draws on a headless Xorg there instead of sway.
- Once per container: `latsteam.sh` (NVIDIA's Xorg and 32-bit files for the host's driver version, Steam, its
  libraries), then `latxorg.sh` (display `:5`, 1080p, `UseDisplayDevice None`: on image v0.18.0 the seats hold the
  card's modesetting). Steam needs user namespaces: the container runs unconfined (`latsetup.sh` does it).
- `latsteamrun.sh` starts Steam as `abc`. The owner signs in by scanning the login window's QR with the Steam app
  (`DISPLAY=:5 import -window root /tmp/x5.png`, crop the QR, send it); never type a password.
- `LAT_X11=1 sh latrun.sh`, open the Quick Menu, stream the desktop from Steam Link, time as above.

- Steam Link asks for a 4-digit pairing code the first time: type it into Steam's "Authorize Device" window
  (`xdotool`; move RetroArch's window aside first). Set the client to H.264 (Video, HEVC off): the Streamer defaults
  to H.265. On mobile data it finds the server by itself through Steam's relay.
- Afterwards set each device's Steam Link back to the computer and settings it had.

## The server alone, and trying emulator settings

`samehost/seatprobe.py` times a key press to the changed pixels on the test container's own X display: no streaming,
no TV, silent, good to a few ms. `samehost/seattry.sh '<setting line>' ...` restarts Mario Kart 64 with extra
RetroArch settings and opens the game's pause menu; then `SEE=15 seatprobe.py 650 565 56 52 30`. Try settings here
first, and only confirm a winner on a seat.

## Press to sound

`sound.sh <device> <label> <mode> "<args>" <presses> <crop>` is `lag.sh` plus the device's own sound output, recorded
by `Ear` (Android 11+). The speakers are silent meanwhile, and it works on any app. The scene must make a sound per
press: RetroArch's menu blips (`audio_enable_menu`, `audio_enable_menu_scroll` = "true", the game itself muted).
It blips on every second press only. A 40-press run takes about two minutes.

## The full drill (repeat after any change to the app, the seats or the emulators)

One pass, same day, same scene (Mario Kart 64, RetroArch's Quick Menu), two runs of 40 presses per cell, the apps
alternated (A, B, B, A):

| | Streamer (5 GHz) | Fire TV (2.4 GHz) | Phone, home Wi-Fi | Phone, 5G |
|---|---|---|---|---|
| Ours, sent presses (seat 1, listener 47778) | x | x | x | x |
| Ours, the device's own presses (remote `key`, phone taps) | x | x | x | |
| Moonlight, Artemis (test container, Sunshine) | x | x | x | x (VPN) |
| Steam Link (test container, Steam) | x | (picture can't be recorded) | x | x |
| RomM web player (phone Chrome, seat) | | | x | x |

1. Check what is in front on each TV (never during someone's show) and that the seats are free (RomM activity).
2. `latsetup.sh <idle seat> carry`; Moonlight pass (`latsway`, `latrun`, `latsun`, `latlisten`); Steam pass.
3. Ours: seat 1 set up as in "Ours, same presses"; restore its `retroarch.cfg` and state after.
4. Phone: sideways, Wi-Fi first, then `svc wifi disable` with the VPN on for the others' 5G runs (ours goes through
   the https address).
5. Write every result line from `results.txt` into `docs/latency.md`, and the table into `tools/guide/guide.md` (then
   `python tools/guide/build.py`), `README.md` and `docs/index.html`, with the date.
6. Cleanup: `docker rm -f arcade-lat-test`, stop the listener, delete the test PC in Moonlight / Artemis / Steam Link,
   restore the phone (screen timeout, stay-awake, rotation).
