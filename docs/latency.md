# Latency: numbers, method, what helps

Button press to picture, Mario Kart 64's pause menu, 40 presses a run. Medians in ms; middle 80% in brackets.
Measured 2026-12-18.

| App | Streamer, 5 GHz | Fire TV, 2.4 GHz | Phone, home Wi-Fi | Phone, 5G |
|---|---|---|---|---|
| **Yosemite Arcade** | **155** (129–191) | **167** (134–204) | **120** (103–141) | **150** (128–178) |
| Moonlight | 160 (144–184) | 174 (157–193) | 140 (111–156) | 175 (154–209)* |
| Artemis | – | – | 136 (123–145) | – |
| Steam Link | 182 (162–206) | not timeable† | 154 (133–182) | 169 (151–208) |

<sub>* Froze 15–20 s at the start of both runs; those presses left out. † The Fire TV records only grey where Steam
Link's picture is.</sub>

**Conditions**

All apps:
- Mario Kart 64, same emulator (RetroArch, Mupen64Plus-Next), same core options and save.
- 1080p, 60 fps, each app on its lowest-delay setting.
- Streamer and phone on 5 GHz Wi-Fi, Fire TV on 2.4 GHz; 5G runs away from home Wi-Fi.
- Other stream seats idle; Debug mode off.

Per app:
- **Yosemite Arcade:** streams from a server seat; Lowest delay; through the https address on 5G.
- **Moonlight:** from a gaming PC wired to the same router, host Apollo (default encoder settings); 20 Mbps, frame
  pacing "lowest latency". Defaults were 1440p/40 Mbps (Streamer) and 720p/10 Mbps (Fire TV). Through a VPN on 5G.
- **Artemis:** same PC and settings as Moonlight, plus Ultra Low Latency on (147 ms with it off).
- **Steam Link:** same PC, Steam with default host settings; client on Fast, 1080p (default was Enhanced 4K).
  Through a VPN on 5G.
- **Phone:** Galaxy Z Fold.

**Caveats**
- Most of each number is the game: on the seat alone the menu answers in 80–110 ms.
- Recording runs at about 33 fps, so a reading can be a frame late, and runs vary by 10–15 ms. Compare within a column.
- On the phone, our presses are real taps on our pad; the others' go straight to the PC, skipping their touch
  controls. That favours them.
- Sound isn't timed for any app: a screen recording can't hear the others.
- RomM's own web player wasn't timed: on a phone its on-screen pad is cramped (the D-pad sits under A), so it
needs a real controller.

**Method.** No camera: the device records its own screen with its clock stamped on each frame, and makes the presses
itself. Kit and how-to: [`tests/device/latency/`](../tests/device/latency/README.md).

## What the app does

- Its own player: the hardware decoder in low-latency mode (per chip maker), drawn straight to the screen.
- Lowest delay by default: each frame is shown as soon as it's decoded. Smooth holds 1–2 frames for bunchy Wi-Fi.
- The sound queue grows only after a dropout, then shrinks back.
- Asks the TV for game mode, matches its frame rate, and holds Wi-Fi in low-latency mode.
- Tells the seat how fast it really decodes, so a slow TV gets fewer frames instead of a queue.
- Run-ahead on 8- and 16-bit consoles.
- Advises 5 GHz or a cable, Game mode, and stereo sound.

## Tried and dropped

- **H.265:** no faster on the Streamer, twice as slow to decode on the Fire TV.
- **Turbo encoding, a lower-quality encode, fewer swapchain images, smaller sound buffers or packets:** no gain.
- **UDP instead of the websocket:** every server owner would have to open ports.
