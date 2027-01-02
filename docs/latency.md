# Latency: raw numbers and method

The numbers, what the app does to cut delay and what was dropped are in the guide: [Latency](https://mrain1p.github.io/Yosemite-Arcade/guide/latency.html).
The conditions and caveats are there too. This page is the rest of how they were measured (2026-12-23).

### The comparison test, raw

Every app tested from outside the same way (conditions: the guide). Two runs of 40 presses pooled; median and the middle
80% of presses, in ms (Streamer / Fire TV / phone at home / phone on 5G). The guide and the README show each app's gap to ours; the website's front page shows our four numbers.

- Yosemite Arcade: 133 (116–147) / 121 (109–143) / 90 (83–99) / 126 (116–146)
- Moonlight: 132 (119–149) / 137 (107–170) / 97 (86–107) / not timed
- Artemis: phone at home 96 (86–110)
- Steam Link: 159 (142–176) / not timeable / 96 (86–109) / 140 (122–165)
- RomM web player: phone at home 95 (84–108), on 5G 140 (121–216)
- On the phone at home, Steam Link and the web player were timed a few hours before the other three.

### Measurement notes

- Phone at home: ours, Moonlight and Artemis were timed again in one sitting after our 120 Hz change (Artemis 96,
  Moonlight 97, ours 92, ours 90, Moonlight 97, Artemis 97; the screen at 120 Hz under all three). Before the
  change ours read 102 there. Our app alone, alternated: 104 / 104 at 60 Hz, 90 / 84 at 120.
- With each app making its own press on home Wi-Fi (before the 120 Hz change): ours 86 (pad taps), the web player
  95, Steam Link 104 (arrow keys). Moonlight's and Artemis's own touch pads are not timed, so this is no claim to be first there.
- The table compares apps; it is not what a player gets. Its test sends each press as a network command and records
  the screen, and both cost time for every app alike. Measured on the Streamer on the same seat and menu: the
  recording delays the picture by about 16 ms, the device shows a picture about 15 ms after the recording has it
  (these two cancel), and the command path with the menu's fading highlight reads about 35 to 50 ms longer than a
  controller press.
- Recording runs at about 33 fps, so a reading can be a frame late. Two days earlier the phone read ours 96 / 101 and
  Moonlight 99 / 99: treat gaps under 10 ms as a tie.
- Moonlight's and Artemis's streams carried no sound in the picture runs (a wrong setting in the test container).

### A controller press on each device

The app's own timer (Debug mode, F12: the first changed frame in the app) plus the device's own time from the app's
hand-over to the screen. Measured 2026-12-23, seats muted, no recording.

| Device | Emulator's menu: in the app | Mario Kart 64: in the app | Hand-over to screen | Network delay |
|---|---|---|---|---|
| Streamer, 5 GHz | 64 / 67 / 63 | 110 / 111 | 26 (menu), 30 (game) | 7 |
| Fire TV, 2.4 GHz | 92 | 121 / 137 | 30 | 12 |
| Phone, home Wi-Fi | 63 / 63 | 97 / 98 | 12 | – |
| Phone, mobile data | 105 / 102 | 134 / 130 | 12 (as on Wi-Fi) | 46 |

The Fire TV's timer needs 24 ms for its own look at the picture, so its true figure lies up to that much lower. The
phone's screen time is SurfaceFlinger's own statistics (740 frames, 9 to 15 ms); the TVs' is its frame log.

### Where the time goes

- **The game itself:** on the server alone, no streaming, this menu takes about 42 ms from press to picture and Mario
  Kart 64's own pause menu about 90 ms (it draws 30 pictures a second). No streaming app can remove that.
- **Our touch pad:** about 3 ms from the finger's event to the message leaving the phone.
- **Sound:** on the Streamer, ours is heard about 117 ms after the press, a little before the picture (134). One app
  only so far, by Android's own clock for the recording.

### Method

No camera: the device records its own screen with its clock stamped on each frame, and makes the presses
itself. Kit, and the full drill to repeat all of this: [`tests/device/latency/`](../tests/device/latency/README.md).
