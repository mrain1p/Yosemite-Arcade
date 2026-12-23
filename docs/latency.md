# Latency: numbers, method, what helps

Button press to picture: the full round trip, from the press on the device to the changed picture on its screen.
Measured 2026-12-23, everything from the same server. Two runs of 40 presses pooled; medians in ms, middle 80% in
brackets.

| App | Streamer, 5 GHz | Fire TV, 2.4 GHz | Phone, home Wi-Fi | Phone, 5G |
|---|---|---|---|---|
| **Yosemite Arcade** | **133** (116–147) | **121** (109–143) | **90** (83–99) | **126** (116–146) |
| Moonlight | 132 (119–149) | 137 (107–170) | 97 (86–107) | needs a VPN |
| Artemis | – | – | 96 (86–110) | needs a VPN |
| Steam Link | 159 (142–176) | not timeable* | 96 (86–109)† | 140 (122–165) |
| RomM web player (Chrome) | – | – | 95 (84–108)† | 140 (121–216) |

<sub>* The Fire TV records only grey where Steam Link's picture is. † Timed a few hours before the
three rows above it in that column.</sub>

In short: ahead on the Fire TV, on 5G and, by about 6 ms, on a phone at home; level with Moonlight on the Streamer.

### Conditions

- **All apps:** same server, graphics card and emulator (RetroArch, Mupen64Plus-Next); Mario Kart 64 running with
  RetroArch's Quick Menu open over it; 1080p, 60 fps, H.264; nothing else streaming. Our runs, Moonlight's and Artemis's alternated; the rest
  followed the same night.
- **The press:** on home Wi-Fi the device sends every app's press to the server the same way. On 5G that can't reach
  the server, so each app makes its own: taps on our pad, arrow keys in Steam Link, a pretend gamepad inside the web
  page (that page is timed this way on Wi-Fi too).
- **Yosemite Arcade:** Lowest delay, stats line and Debug mode off; the https address.
- **Moonlight, Artemis:** Sunshine in a test container beside the seats; frame pacing "lowest latency"; Artemis with
  Ultra Low Latency on.
- **Steam Link:** Steam in the same container; client on Fast, 1080p, H.264 (with H.265, its default on the
  Streamer, 162); on 5G through Steam's own relay.
- **RomM web player:** RomM's own stream page in Chrome, same seat as ours.

### Caveats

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
- **A controller press, leg by leg** (our app's own timer plus the device's own frame times, no recording, RetroArch's
  menu over Mario Kart 64): the emulator answers in 46 ms; network and decoding take about 9; the device shows the
  picture 26 ms after the app hands it over. Streamer: about 80 ms from press to the screen output (measured
  bracket 76 to 93). Fire TV on 2.4 GHz Wi-Fi: about 100 (98 to 122). The TV set's own processing comes on top.
- Recording runs at about 33 fps, so a reading can be a frame late. Two days earlier the phone read ours 96 / 101 and
  Moonlight 99 / 99: treat gaps under 10 ms as a tie.
- Moonlight's and Artemis's streams carried no sound in the picture runs (a wrong setting in the test container).
- Not included: a controller's own radio delay and the TV panel's.

### Where the time goes

- **The game itself:** on the server alone, no streaming, this menu takes about 42 ms from press to picture and Mario
  Kart 64's own pause menu about 90 ms (it draws 30 pictures a second). No streaming app can remove that.
- **Our touch pad:** about 3 ms from the finger's event to the message leaving the phone.
- **Sound:** on the Streamer, ours is heard about 117 ms after the press, a little before the picture (134). One app
  only so far, by Android's own clock for the recording.

### Method

No camera: the device records its own screen with its clock stamped on each frame, and makes the presses
itself. Kit, and the full drill to repeat all of this: [`tests/device/latency/`](../tests/device/latency/README.md).

## What the app does

- Its own player: the hardware decoder in low-latency mode (per chip maker), drawn straight to the screen.
- Lowest delay by default: each frame is shown as soon as it's decoded. Smooth holds 1–2 frames for bunchy Wi-Fi.
- The sound queue grows only after a dropout, then shrinks back.
- Asks the TV for game mode, matches its frame rate, and holds Wi-Fi in low-latency mode.
- On a phone or tablet with a 120 Hz screen, Lowest delay runs the screen at 120: a frame waits less for the next
  refresh (about 15 ms sooner on a Galaxy Z Fold).
- Tells the seat how fast it really decodes, so a slow TV gets fewer frames instead of a queue.
- Run-ahead on 8- and 16-bit consoles; GameCube draws each frame at once (Dolphin's Immediate XFB: about 10 ms
  less on Mario Kart: Double Dash).
- Advises 5 GHz or a cable, Game mode, and stereo sound.

## Tried and dropped

- **H.265:** no faster on the Streamer, twice as slow to decode on the Fire TV.
- **Turbo encoding, a lower-quality encode, fewer swapchain images, smaller sound buffers or packets:** no gain.
- **UDP instead of the websocket:** every server owner would have to open ports.
- **N64 run-ahead, frame delay, fewer swapchain images:** no change (86–91 ms on the server alone, 90 without).
  Run-ahead can't work there: RetroArch turns it off because the N64 core's save states aren't exact enough.
- **Switch (Eden) vsync Immediate instead of Mailbox, 3DS (Azahar) vsync off:** no change.
