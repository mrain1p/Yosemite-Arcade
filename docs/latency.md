# Latency: numbers, method, what helps

Button press to picture: the full round trip, from the press on the device to the changed picture on its screen. 40 presses a run, two runs pooled. Medians in ms; middle 80% in brackets.
Measured 2026-12-18.

| App | Streamer, 5 GHz | Fire TV, 2.4 GHz | Phone, home Wi-Fi‡ | Phone, 5G‡ |
|---|---|---|---|---|
| **Yosemite Arcade** | **132** (119–151) | **126** (97–157) | **120** (103–141) | **150** (128–178) |
| Moonlight | 136 (121–157) | 139 (106–177) | 140 (111–156) | 175 (154–209)* |
| Artemis | – | – | 136 (123–145) | – |
| Steam Link | 155 (137–169) | not timeable† | 154 (133–182) | 169 (151–208) |
| RomM web player (Chrome) | – | – | 134 (115–153) | 164 (144–193) |

<sub>* Froze 15–20 s at the start of both runs; those presses left out. † The Fire TV records only grey where Steam
Link's picture is. ‡ Timed on Mario Kart's pause menu (the older scene, 25–30 ms slower); re-run pending.</sub>

### Conditions

- **All apps:** Mario Kart 64 running, RetroArch's Quick Menu open over it and timed (it reacts faster than the
  game's own pause menu); same emulator (RetroArch, Mupen64Plus-Next), core options and save; 1080p, 60 fps,
  each app on its lowest-delay setting; Streamer and phone on 5 GHz Wi-Fi, Fire TV on 2.4 GHz, 5G away from home;
  other stream seats idle, Debug mode off; phone a Galaxy Z Fold.
- **Yosemite Arcade:** streams from a server seat; Lowest delay; through the https address on 5G.
- **Moonlight:** gaming PC wired to the same router, host Apollo on default encoder settings; 20 Mbps, frame pacing
  "lowest latency" (defaults were 1440p/40 Mbps on the Streamer, 720p/10 Mbps on the Fire TV); through a VPN on 5G.
- **Artemis:** same PC and settings as Moonlight, plus Ultra Low Latency on (147 ms with it off).
- **RomM web player:** RomM's own stream page in Chrome on the phone, same seat as ours; presses from a pretend
  gamepad inside the page (its on-screen pad is too cramped to tap reliably).
- **Steam Link:** same PC, Steam on default host settings; client on Fast, 1080p (default was Enhanced 4K); through
  a VPN on 5G.

### Caveats

- The game is part of each number. On Mario Kart's own pause menu every app reads 25–30 ms higher (ours 155 on the
  Streamer, 167 on the Fire TV); a scene that stands still (game paused under the menu) makes Steam Link look slower.
- Recording runs at about 33 fps, so a reading can be a frame late, and runs vary by 10–15 ms. Compare within a column.
- On the phone, our presses are real taps on our pad; the others' skip their touch controls (sent to the PC, or a
  pretend gamepad in the web page). That favours them.
- Moonlight's row streams from a Windows gaming PC, not our server. From the same server, graphics card, emulator
  and scene (Sunshine in a test container beside the seats, presses sent the same way to both), the Streamer read
  Moonlight 132 / 127, ours 138 / 125 (remote presses through the app: 132 / 128). A tie: the app isn't the
  difference, the host is (2026-12-19).
- Sound isn't timed for any app: a screen recording can't hear the others.
- On the phone, the RomM web player's on-screen pad is cramped (the D-pad sits under A); a real controller is
  better there.

### Method

No camera: the device records its own screen with its clock stamped on each frame, and makes the presses
itself. Kit and how-to: [`tests/device/latency/`](../tests/device/latency/README.md).

## What the app does

- Its own player: the hardware decoder in low-latency mode (per chip maker), drawn straight to the screen.
- Lowest delay by default: each frame is shown as soon as it's decoded. Smooth holds 1–2 frames for bunchy Wi-Fi.
- The sound queue grows only after a dropout, then shrinks back.
- Asks the TV for game mode, matches its frame rate, and holds Wi-Fi in low-latency mode.
- Tells the seat how fast it really decodes, so a slow TV gets fewer frames instead of a queue.
- Run-ahead on 8- and 16-bit consoles; GameCube draws each frame at once (Dolphin's Immediate XFB: about 10 ms
  less on Mario Kart: Double Dash).
- Advises 5 GHz or a cable, Game mode, and stereo sound.

## Tried and dropped

- **H.265:** no faster on the Streamer, twice as slow to decode on the Fire TV.
- **Turbo encoding, a lower-quality encode, fewer swapchain images, smaller sound buffers or packets:** no gain.
- **UDP instead of the websocket:** every server owner would have to open ports.
- **N64 frame delay and one preemptive frame on the seat:** no change on Mario Kart (161/158 ms with, 161/155
  without).
